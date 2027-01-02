from __future__ import annotations

import html as html_lib
import logging
import re
from dataclasses import replace
from datetime import UTC
from email.utils import parsedate_to_datetime
from urllib.parse import unquote, urlsplit

import httpx
from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkhed import (
    _pad2,
    enrich_generic_title_from_url,
    extract_jkhed_iso_date,
    infer_edu_category,
)
from suneha_scraper.adapters.jkssb import _to_valid_iso
from suneha_scraper.http_client import fetch_page, head_pdf_metadata, make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

logger = logging.getLogger(__name__)

JKSED_HOST = "schooleducation.jk.gov.in"
JKSED_BASE_URL = "https://schooleducation.jk.gov.in/"
JKSED_HEADER_URL = "https://schooleducation.jk.gov.in/header.html"
JKSED_HOME_URL = "https://schooleducation.jk.gov.in/home.html"
JKSED_ORDERS_2026_URL = "https://schooleducation.jk.gov.in/gOrder2026.html"
JKSED_ORDERS_2025_URL = "https://schooleducation.jk.gov.in/gOrder2025.html"
JKSED_NOTIFICATIONS_URL = "https://schooleducation.jk.gov.in/notification.html"
JKSED_CIRCULARS_URL = "https://schooleducation.jk.gov.in/circular.html"

_GORDER_PAGE_RE = re.compile(r"gOrder(20\d{2})\.html", re.IGNORECASE)
_SHORT_YEAR_FILENAME_DATE_RE = re.compile(
    r"(?<!\d)(\d{1,2})[._-](0?[1-9]|1[0-2])[._-](\d{2})\.pdf$",
    re.IGNORECASE,
)
_TRAILING_STARS_RE = re.compile(r"[\s*]+$")
_FOLDER_GORDER_RE = re.compile(r"^gorders?(20\d{2}|\d{2})$", re.IGNORECASE)
_FOLDER_NOTICE_RE = re.compile(r"^(?:notifications?|circulars?)(20\d{2}|\d{2})$", re.IGNORECASE)
_FLASH_GORDER_STEM_RE = re.compile(r"^gorder\s*\d+\b", re.IGNORECASE)

# Static non-notice brochures and pre-2025 legacy subdirectories to skip automatically.
_EXCLUDED_PATH_TOKENS: tuple[str, ...] = (
    "/faq.pdf",
    "/charter/",
    "/rti/",
    "/schems/",
    "/schemes/",
    "/women-education.pdf",
    "/framework%20for%20adult%20literacy.pdf",
    "/framework for adult literacy.pdf",
    "/mid%20day%20meals.pdf",
    "/mid day meals.pdf",
    "/centrally%20sponsored%20scheme.pdf",
    "/centrally sponsored scheme.pdf",
    "/2023/",
    "/2022/",
    "/2021/",
    "/2020/",
    "/2019/",
    "/circular24/",
    "/notifications24/",
    "/gorders2024/",
    "/gorder2024/",
)


def _expand_year(yy_or_yyyy: str) -> str:
    return f"20{yy_or_yyyy}" if len(yy_or_yyyy) == 2 else yy_or_yyyy


def normalize_jksed_href(base_url: str, href: str) -> str | None:
    """Normalize School Education PDF URLs, collapsing duplicate slashes and excluding static brochures."""
    cleaned = href.strip()
    if not cleaned or cleaned.startswith(("#", "javascript:")):
        return None
    if not cleaned.lower().startswith(("http://", "https://")):
        cleaned = re.sub(r"/{2,}", "/", cleaned)

    path_only = cleaned.lower().split("?", 1)[0].split("#", 1)[0]
    if not path_only.endswith(".pdf") or path_only.rstrip("/").endswith("/.pdf"):
        return None

    normalized = normalize_url(base_url, cleaned)
    if normalized.startswith(f"http://{JKSED_HOST}/"):
        normalized = "https://" + normalized[len("http://") :]

    parsed = urlsplit(normalized)
    if parsed.netloc.lower() != JKSED_HOST:
        return None

    unquoted_low = unquote(parsed.path).lower()
    if any(tok in unquoted_low or tok in parsed.path.lower() for tok in _EXCLUDED_PATH_TOKENS):
        return None
    return normalized


def extract_jksed_iso_date(title: str, canonical_url: str) -> str | None:
    """Extract YYYY-MM-DD from JKSED titles or filenames (including `DD-MM-YY.pdf` suffixes)."""
    iso = extract_jkhed_iso_date(title, canonical_url)
    if iso:
        return iso

    if canonical_url:
        filename = unquote(urlsplit(canonical_url).path.rsplit("/", 1)[-1])
        m_short = _SHORT_YEAR_FILENAME_DATE_RE.search(filename)
        if m_short:
            year_full = f"20{m_short.group(3)}"
            iso_short = _to_valid_iso(_pad2(m_short.group(1)), _pad2(m_short.group(2)), year_full)
            if iso_short:
                return iso_short
    return None


def make_jksed_notice_id(canonical_url: str, year_hint: str | None = None) -> str:
    """Build a cross-folder deduplicated ID for JKSED PDFs.

    JKSED routinely uploads the exact same PDF binary simultaneously to `pdf/Notifications26/X.pdf`,
    `pdf/Circular26/X.pdf`, and `pdf/flash/X.pdf` (or mirrors `pdf/Gorder26/Gorder500.pdf` at
    `pdf/flash/Gorder500.pdf`). Normalizing `(kind, year, stem)` prevents duplicate cards & pushes
    while keeping `official_url` pointed at a live downloadable PDF.
    """
    unquoted_path = unquote(urlsplit(canonical_url).path)
    parts = [p for p in unquoted_path.split("/") if p]
    if len(parts) < 2:
        return make_notice_id(canonical_url)

    filename = parts[-1]
    folder = parts[-2]
    if not filename.lower().endswith(".pdf"):
        return make_notice_id(canonical_url)

    stem = re.sub(r"\s+", " ", filename[:-4]).strip().lower()
    if not stem:
        return make_notice_id(canonical_url)

    m_go = _FOLDER_GORDER_RE.match(folder)
    if m_go:
        return make_notice_id(f"jksed:gorder:{_expand_year(m_go.group(1))}:{stem}")

    m_no = _FOLDER_NOTICE_RE.match(folder)
    if m_no:
        return make_notice_id(f"jksed:notice:{_expand_year(m_no.group(1))}:{stem}")

    if folder.lower() == "flash":
        kind = "gorder" if _FLASH_GORDER_STEM_RE.match(stem) else "notice"
        file_date = extract_jksed_iso_date("", canonical_url)
        year = (
            (file_date[:4] if file_date else None)
            or (year_hint[:4] if year_hint and len(year_hint) >= 4 else None)
            or "2026"
        )
        return make_notice_id(f"jksed:{kind}:{year}:{stem}")

    return make_notice_id(canonical_url)


def clean_jksed_title(raw_text: str, canonical_url: str) -> str:
    unescaped = html_lib.unescape(raw_text)
    stripped = _TRAILING_STARS_RE.sub("", unescaped)
    collapsed = re.sub(r"\s+", " ", stripped).strip()
    if collapsed.lower().endswith(".pdf"):
        collapsed = collapsed[:-4].rstrip()
    # Fix common JKSED portal typos while keeping factual wording intact
    collapsed = re.sub(r"\btameline\b", "timeline", collapsed, flags=re.IGNORECASE)
    collapsed = re.sub(r"\bnotificatioin\b", "Notification", collapsed, flags=re.IGNORECASE)
    collapsed = re.sub(r"\btransfe\s+policy\b", "Transfer Policy", collapsed, flags=re.IGNORECASE)
    collapsed = re.sub(r"\s+\.$", ".", collapsed)

    if collapsed.strip(" .:-_*").lower() in {
        "notice- extension of timeline",
        "notice - extension of timeline",
    }:
        base = "Notice — Extension of timeline"
        filename = unquote(urlsplit(canonical_url).path.rsplit("/", 1)[-1])
        stem = filename[:-4] if filename.lower().endswith(".pdf") else filename
        stem_clean = re.sub(r"\s+", " ", stem.replace("_", " ")).strip(" .:-_")
        base_tokens = set(re.findall(r"[a-z0-9]+", base.lower()))
        stem_tokens = set(re.findall(r"[a-z0-9]+", stem_clean.lower()))
        if stem_clean and (stem_tokens - base_tokens):
            return f"{base} — {stem_clean}"
        return base

    return enrich_generic_title_from_url(collapsed, canonical_url)


def _last_modified_to_iso(last_modified: str | None) -> str | None:
    if not last_modified:
        return None
    try:
        dt = parsedate_to_datetime(last_modified).astimezone(UTC)
        if 2010 <= dt.year <= 2035:
            return dt.strftime("%Y-%m-%d")
    except (TypeError, ValueError):
        return None
    return None


class JksedOrdersAdapter(SourceAdapter):
    """Scraper for JKSED Government Orders (`gOrder2026.html`, auto-rolling over to `gOrder2027.html`
    via `header.html` and backfilling `gOrder2025.html` when `--since` includes December 2025).
    """

    source_id = "jksed_orders"
    site_key = "jksed"
    url = JKSED_ORDERS_2026_URL
    max_scan_items = 60
    requires_indian_ip = False

    def resolve_live_url(self, http: httpx.Client) -> str:
        """Inspect `header.html` so a new year's `gOrder2027.html` link is picked up automatically."""
        try:
            resp = http.get(JKSED_HEADER_URL)
            if resp.status_code == 200:
                years = [int(y) for y in _GORDER_PAGE_RE.findall(resp.text)]
                if years:
                    newest_year = max(years)
                    if newest_year >= 2026:
                        return f"{JKSED_BASE_URL}gOrder{newest_year}.html"
        except httpx.HTTPError:
            pass
        return self.url

    def _parse_order_table(
        self,
        html: str,
        page_url: str,
        *,
        max_items: int,
        min_date: str | None = None,
    ) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        items: list[ScrapedNotice] = []
        seen_ids: set[str] = set()
        older_streak = 0

        for tr in soup.find_all("tr"):
            tds = tr.find_all("td")
            anchor = tr.find("a", href=True)
            if len(tds) < 3 or anchor is None:
                continue

            canonical_url = normalize_jksed_href(page_url, anchor.get("href") or "")
            if not canonical_url:
                continue

            date_raw = re.sub(r"\s+", " ", tds[0].get_text(" ", strip=True)).strip()
            order_no = re.sub(r"\s+", " ", tds[1].get_text(" ", strip=True)).strip(" .:-")
            subject = clean_jksed_title(anchor.get_text(" ", strip=True) or tds[2].get_text(" ", strip=True), canonical_url)

            hint_date = extract_jksed_iso_date(f"Dated {date_raw}", canonical_url)
            if min_date and hint_date and hint_date < min_date:
                older_streak += 1
                if older_streak >= 12:
                    break
                continue
            if hint_date:
                older_streak = 0

            if order_no and subject and order_no.lower() not in subject.lower():
                combined_title = f"{order_no}: {subject}"
            else:
                combined_title = subject or order_no
            if not combined_title:
                continue

            notice_id = make_jksed_notice_id(canonical_url, hint_date)
            if notice_id in seen_ids:
                continue
            seen_ids.add(notice_id)

            items.append(
                ScrapedNotice(
                    id=notice_id,
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=combined_title,
                    hint_category=infer_edu_category(combined_title, default="general"),
                    hint_date=hint_date,
                )
            )
            if len(items) >= max_items:
                break

        return items

    def parse(self, html: str) -> list[ScrapedNotice]:
        return self._parse_order_table(html, self.url, max_items=self.max_scan_items)

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        by_id: dict[str, ScrapedNotice] = {it.id: it for it in parsed_items}
        ordered: list[ScrapedNotice] = list(parsed_items)

        # If `header.html` already rolled over to 2027+, ensure recent late-2026 orders are also covered
        live_url = self.resolve_live_url(http)
        extra_archive_urls: list[str] = []
        if live_url != JKSED_ORDERS_2026_URL and (
            backfill_sequential or not since_date or since_date <= "2026-12-31"
        ):
            extra_archive_urls.append(JKSED_ORDERS_2026_URL)
        if backfill_sequential and (not since_date or since_date <= "2025-12-31"):
            extra_archive_urls.append(JKSED_ORDERS_2025_URL)

        for archive_url in extra_archive_urls:
            try:
                archive_page = fetch_page(http, archive_url)
                if archive_page.html:
                    older_items = self._parse_order_table(
                        archive_page.html,
                        archive_url,
                        max_items=max(self.max_scan_items, 200),
                        min_date=since_date,
                    )
                    for item in older_items:
                        if item.id not in by_id:
                            by_id[item.id] = item
                            ordered.append(item)
            except Exception as exc:
                logger.warning("Could not fetch JKSED archive page %s: %s", archive_url, exc)

        return ordered


class _JksedListAdapter(SourceAdapter):
    """Shared parser & HTTP HEAD date enricher for JKSED notification, circular, and home flash feeds."""

    site_key = "jksed"
    requires_indian_ip = False
    default_category: NoticeCategory = "general"

    def parse(self, html: str) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        items: list[ScrapedNotice] = []
        seen_ids: set[str] = set()

        for anchor in soup.find_all("a", href=True):
            canonical_url = normalize_jksed_href(self.url, anchor.get("href") or "")
            if not canonical_url:
                continue

            raw_text = anchor.get_text(" ", strip=True)
            if not raw_text.strip(" *"):
                continue

            title = clean_jksed_title(raw_text, canonical_url)
            if not title:
                continue

            hint_date = extract_jksed_iso_date(title, canonical_url)
            notice_id = make_jksed_notice_id(canonical_url, hint_date)
            if notice_id in seen_ids:
                continue
            seen_ids.add(notice_id)

            items.append(
                ScrapedNotice(
                    id=notice_id,
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=title,
                    hint_category=infer_edu_category(title, default=self.default_category),
                    hint_date=hint_date,
                )
            )
            if len(items) >= self.max_scan_items:
                break

        return items

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        enriched: list[ScrapedNotice] = []
        seen_ids: set[str] = set()
        older_streak = 0
        stop_probing = False
        last_known_date: str | None = None

        for item in parsed_items:
            resolved_item = item
            if item.hint_date is not None:
                last_known_date = item.hint_date
                if since_date and item.hint_date < since_date:
                    older_streak += 1
                    if older_streak >= 8:
                        stop_probing = True
                else:
                    older_streak = 0
            elif item.id not in known_ids:
                if stop_probing:
                    resolved_item = replace(item, hint_date=last_known_date)
                else:
                    lm, sz = head_pdf_metadata(http, item.official_url)
                    if lm is None and sz is None:
                        # Skip dead/broken 404 PDF links on JKSED mirror tables (e.g. Circular26/S.O.112.pdf)
                        continue
                    iso = _last_modified_to_iso(lm) or last_known_date
                    if iso:
                        last_known_date = iso
                        refreshed_id = make_jksed_notice_id(item.official_url, iso)
                        resolved_item = replace(item, id=refreshed_id, hint_date=iso)
                        if since_date and iso < since_date:
                            older_streak += 1
                            if older_streak >= 8:
                                stop_probing = True
                        else:
                            older_streak = 0

            if resolved_item.id not in seen_ids:
                seen_ids.add(resolved_item.id)
                enriched.append(resolved_item)

        return enriched


class JksedNotificationsAdapter(_JksedListAdapter):
    """Dedicated JKSED Notifications table (`notification.html`)."""

    source_id = "jksed_notifications"
    url = JKSED_NOTIFICATIONS_URL
    max_scan_items = 60


class JksedCircularsAdapter(_JksedListAdapter):
    """Dedicated JKSED Circulars & Notifications table (`circular.html`)."""

    source_id = "jksed_circulars"
    url = JKSED_CIRCULARS_URL
    max_scan_items = 60


class JksedHomeFlashAdapter(_JksedListAdapter):
    """JKSED Homepage Flash ticker & top Notifications box (`home.html`)."""

    source_id = "jksed_home"
    url = JKSED_HOME_URL
    max_scan_items = 30
