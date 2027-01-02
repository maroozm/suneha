from __future__ import annotations

import html as html_lib
import logging
import re
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import replace
from datetime import datetime
from email.utils import parsedate_to_datetime
from urllib.parse import urlsplit, urlunsplit

import httpx
from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkssb import _to_valid_iso, extract_iso_date, infer_category
from suneha_scraper.http_client import make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

logger = logging.getLogger(__name__)

JU_BASE_URL = "https://www.jammuuniversity.ac.in/"
COEJU_BASE_URL = "https://www.coeju.com/"
COEJU_NOTICES_URL = "https://www.coeju.com/notices.aspx"
COEJU_CIRCULARS_URL = "https://www.coeju.com/circulars.aspx"
COEJU_DET_TEMPLATE = "https://www.coeju.com/det.aspx?type={notice_type}&id={item_id}"

_NODE_HREF_RE = re.compile(r"^/node/(\d+)(?:[?#].*)?$", re.IGNORECASE)
_COEJU_DET_RE = re.compile(
    r"det\.aspx\?(?:[^'\"\s]*&)?type=(\d+)&(?:amp;)?id=(\d+)\b",
    re.IGNORECASE,
)
_COEJU_DATE_TD_RE = re.compile(
    r"class=['\"]downloads['\"][^>]*>([^<]+)<",
    re.IGNORECASE,
)
_COEJU_TITLE_TD_RE = re.compile(
    r"class=['\"]maroon-heading['\"][^>]*>([^<]+)<",
    re.IGNORECASE,
)
_MONTH_MAP = {
    "jan": 1,
    "january": 1,
    "feb": 2,
    "february": 2,
    "mar": 3,
    "march": 3,
    "apr": 4,
    "april": 4,
    "may": 5,
    "jun": 6,
    "june": 6,
    "jul": 7,
    "july": 7,
    "aug": 8,
    "august": 8,
    "sep": 9,
    "sept": 9,
    "september": 9,
    "oct": 10,
    "october": 10,
    "nov": 11,
    "november": 11,
    "dec": 12,
    "december": 12,
}
_DMY_MONTH_NAME_RE = re.compile(
    r"\b(\d{1,2})(?:st|nd|rd|th)?\s+"
    r"(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|"
    r"Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"
    r",?\s+(20\d{2})\b",
    re.IGNORECASE,
)
_MDY_MONTH_NAME_RE = re.compile(
    r"\b(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|"
    r"Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"
    r"\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(20\d{2})\b",
    re.IGNORECASE,
)
_YYYYMMDD_FILENAME_RE = re.compile(r"(?<!\d)(20\d{2})(0[1-9]|1[0-2])([0-2]\d|3[01])(?!\d)")

_STATIC_COEJU_SKIP_PATHS = frozenset({"documentverificationsformat.pdf"})
_BARE_SUBLINK_RE = re.compile(
    r"^(?:extension\s+notice|corrigendum|addendum|last\s+date\s+extended)\b",
    re.IGNORECASE,
)

MAX_ANNOUNCEMENTS_BACKFILL_PAGES = 22
COEJU_LOOKAHEAD_STEPS = 4
COEJU_BACKFILL_MAX_CIRCULARS = 120
JU_HTTP_WORKERS = 6


def canonicalize_ju_url(base_url: str, href: str) -> str | None:
    """Normalize a Jammu University or COEJU URL to canonical HTTPS with www host."""
    cleaned = href.strip()
    if not cleaned or cleaned.startswith(("#", "javascript:", "mailto:", "tel:")):
        return None
    normalized = normalize_url(base_url, cleaned)
    parts = urlsplit(normalized)
    host = parts.netloc.lower()
    scheme = parts.scheme.lower()
    if host in {"jammuuniversity.ac.in", "www.jammuuniversity.ac.in"}:
        scheme = "https"
        host = "www.jammuuniversity.ac.in"
    elif host in {"coeju.com", "www.coeju.com"}:
        scheme = "https"
        host = "www.coeju.com"
    return urlunsplit((scheme, host, parts.path, parts.query, ""))


def clean_ju_title(raw: str) -> str:
    """Normalize whitespace, HTML entities, trailing '.pdf', and wrapping brackets."""
    text = html_lib.unescape(raw)
    text = re.sub(r"\s+", " ", text).strip()
    text = re.sub(r"\.pdf$", "", text, flags=re.IGNORECASE).strip()
    if (text.startswith("[") and text.endswith("]")) or (
        text.startswith("(") and text.endswith(")")
    ):
        inner = text[1:-1].strip()
        if inner:
            text = inner
    return text.strip(" .")


def parse_ju_date_text(text: str) -> str | None:
    """Parse common University of Jammu date formats into strict YYYY-MM-DD."""
    if not text:
        return None

    m = _DMY_MONTH_NAME_RE.search(text)
    if m:
        month = _MONTH_MAP.get(m.group(2).lower())
        if month:
            iso = _to_valid_iso(m.group(1), f"{month:02d}", m.group(3))
            if iso:
                return iso

    m2 = _MDY_MONTH_NAME_RE.search(text)
    if m2:
        month = _MONTH_MAP.get(m2.group(1).lower())
        if month:
            iso = _to_valid_iso(m2.group(2), f"{month:02d}", m2.group(3))
            if iso:
                return iso

    return extract_iso_date(text, "")


def parse_ju_filename_date(url: str) -> str | None:
    """Extract YYYY-MM-DD from PDF filenames like `BP-30M35_20260617_164710_0.pdf` or `Adobe Scan 02 Apr 2026.pdf`."""
    if not url:
        return None
    filename = url.rsplit("/", 1)[-1]
    from urllib.parse import unquote

    decoded = unquote(filename)
    iso = extract_iso_date("", decoded)
    if iso:
        return iso
    iso = parse_ju_date_text(decoded)
    if iso:
        return iso
    m = _YYYYMMDD_FILENAME_RE.search(decoded)
    if m:
        return _to_valid_iso(m.group(3), m.group(2), m.group(1))
    return None


def parse_http_last_modified(raw: str | None) -> str | None:
    """Convert an HTTP Last-Modified header into strict YYYY-MM-DD."""
    if not raw or not raw.strip():
        return None
    try:
        dt = parsedate_to_datetime(raw.strip())
        if 2015 <= dt.year <= 2035:
            return dt.strftime("%Y-%m-%d")
    except (TypeError, ValueError, OverflowError):
        return None
    return None


def canonical_coeju_det_url(notice_type: int, item_id: int) -> str:
    return COEJU_DET_TEMPLATE.format(notice_type=notice_type, item_id=item_id)


def extract_coeju_det_params(url: str) -> tuple[int, int] | None:
    m = _COEJU_DET_RE.search(url)
    if not m:
        return None
    return int(m.group(1)), int(m.group(2))


def parse_coeju_det_html(html: str) -> tuple[str | None, str | None, bool]:
    """Parse a COEJU `det.aspx` popup into `(iso_date, clean_title, has_download_button)`."""
    has_btn = 'id="Button1"' in html or "name=\"Button1\"" in html or "Button1" in html
    iso_date: str | None = None
    dm = _COEJU_DATE_TD_RE.search(html)
    if dm:
        raw_date = html_lib.unescape(dm.group(1)).strip()
        # Example: "Friday, January 1, 2027"
        iso_date = parse_ju_date_text(raw_date)
        if not iso_date:
            for fmt in ("%A, %B %d, %Y", "%B %d, %Y", "%d-%m-%Y", "%d/%m/%Y"):
                try:
                    iso_date = datetime.strptime(raw_date, fmt).strftime("%Y-%m-%d")
                    break
                except ValueError:
                    continue

    title: str | None = None
    tm = _COEJU_TITLE_TD_RE.search(html)
    if tm:
        cleaned = clean_ju_title(tm.group(1))
        if cleaned:
            title = cleaned

    return iso_date, title, has_btn


def infer_ju_category(title: str, default: NoticeCategory = "general") -> NoticeCategory:
    """Categorize University of Jammu notices across admissions, exams, results, and jobs."""
    t = title.lower()
    if (
        ("extension" in t and ("date" in t or "submission" in t or "application" in t or "upto" in t))
        or "last date extended" in t
        or "edit window" in t
    ):
        return "date_extension"
    if "waiting list" in t:
        return "waiting_list"
    if "answer key" in t:
        return "answer_key"
    if "admit card" in t or "roll number slip" in t or "hall ticket" in t:
        return "admit_card"
    if (
        "document verification" in t
        or "deficiency" in t
        or "list of applicants" in t
        or "eligible / ineligible" in t
        or "eligible/ineligible" in t
        or "shortlisted" in t
    ):
        return "dv_notice"
    if (
        "selection list" in t
        or "select list" in t
        or "selection of the candidate" in t
        or "merit list" in t
        or "gold medal" in t
    ) and "cancellation" not in t:
        return "selection_list"
    if (
        "re-evaluation result" in t
        or "reevaluation result" in t
        or "result notification" in t
        or "result of " in t
        or t.startswith("result ")
        or "score-sheet" in t
        or "score sheet" in t
        or "consolidated result" in t
        or "merit-wise total marks" in t
        or ("phd notification" in t and "qualified" in t)
        or ("ph.d" in t and "qualified for degree" in t)
    ):
        return "result"
    if (
        "date sheet" in t
        or "datesheet" in t
        or "centre notice" in t
        or "center notice" in t
        or "interview" in t
        or "powerpoint presentation" in t
        or "lecture cum" in t
        or "postponement" in t
        or "reschedul" in t
        or "exam form submission" in t
        or "written test" in t
        or "screening test" in t
        or "skill test" in t
        or "unfairmeans" in t
        or "misconduct" in t
        or "special chance" in t
    ):
        return "exam_update"
    if (
        "syllabus" in t
        or "syllabi" in t
        or "scheme of examination" in t
        or "statute" in t
        or "guidelines" in t
        or "credit framework" in t
    ):
        return "syllabus"
    if (
        "applications invited" in t
        or "applications are invited" in t
        or "advertisement" in t
        or "admission notice" in t
        or "phd admission" in t
        or "ph.d admission" in t
        or "mop-up round" in t
        or "walk-in" in t
        or "empanelment" in t
        or "engagement of" in t
        or "expression of interest" in t
        or re.search(r"\beoi\b", t)
        or "project fellow" in t
    ):
        return "advertisement"
    return infer_category(title, default=default)


def _head_pdf_last_modified_iso(http: httpx.Client, url: str) -> str | None:
    """Lightweight HEAD probe to recover upload date from Drupal PDF Last-Modified header."""
    for attempt in range(2):
        try:
            resp = http.head(url)
            if resp.status_code == 200:
                return parse_http_last_modified(resp.headers.get("Last-Modified"))
            return None
        except httpx.HTTPError:
            if attempt == 1:
                return None
    return None


class _JuDrupalPdfListAdapter(SourceAdapter):
    """Shared parser for University of Jammu Drupal inline-file PDF listing pages."""

    site_key = "ju"
    default_category: NoticeCategory = "general"
    max_scan_items = 60

    def parse(self, html: str) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        container = soup.find("main") or soup.find(id="main-content") or soup

        items: list[ScrapedNotice] = []
        seen_urls: set[str] = set()

        for anchor in container.find_all("a", href=True):
            raw_href = (anchor.get("href") or "").strip()
            path_only = raw_href.lower().split("?", 1)[0].split("#", 1)[0]
            if not path_only.endswith(".pdf") or path_only.rstrip("/").endswith("/.pdf"):
                continue

            canonical_url = canonicalize_ju_url(self.url, raw_href)
            if not canonical_url or canonical_url in seen_urls:
                continue

            raw_text = clean_ju_title(anchor.get_text(" ", strip=True))
            if not raw_text:
                continue

            # If an anchor is a bare sub-link like "(Extension Notice : Last date extended...)"
            # inside the same <li> as its parent job advertisement, attach parent context.
            if _BARE_SUBLINK_RE.match(raw_text):
                parent_li = anchor.find_parent("li")
                if parent_li is not None:
                    first_a = parent_li.find("a", href=True)
                    if first_a is not None and first_a is not anchor:
                        parent_title = clean_ju_title(first_a.get_text(" ", strip=True))
                        if parent_title and parent_title.lower() not in raw_text.lower():
                            raw_text = f"{parent_title} — {raw_text}"

            seen_urls.add(canonical_url)
            # Only trust filename dates immediately during HTML parse; titles often reference
            # older years (e.g. "UGC Guidelines 2023") while PDF Last-Modified holds upload date.
            hint_date = parse_ju_filename_date(canonical_url)

            items.append(
                ScrapedNotice(
                    id=make_notice_id(canonical_url),
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=raw_text,
                    hint_category=infer_ju_category(raw_text, default=self.default_category),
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
        """Populate issuance dates for unknown PDFs via fast parallel HEAD Last-Modified probes."""
        enriched: list[ScrapedNotice] = list(parsed_items)
        chunk_size = 10
        older_streak = 0

        for start in range(0, len(enriched), chunk_size):
            end = min(len(enriched), start + chunk_size)
            indices_to_probe = [
                idx
                for idx in range(start, end)
                if enriched[idx].id not in known_ids and enriched[idx].hint_date is None
            ]
            if indices_to_probe:
                workers = min(JU_HTTP_WORKERS, len(indices_to_probe))
                with ThreadPoolExecutor(max_workers=workers) as pool:
                    futs = {
                        pool.submit(_head_pdf_last_modified_iso, http, enriched[idx].official_url): idx
                        for idx in indices_to_probe
                    }
                    for fut in as_completed(futs):
                        idx = futs[fut]
                        lm_iso = fut.result()
                        if lm_iso:
                            enriched[idx] = replace(enriched[idx], hint_date=lm_iso)
                        else:
                            # Fallback to title date if server omitted Last-Modified
                            fallback_iso = parse_ju_date_text(enriched[idx].raw_title)
                            if fallback_iso:
                                enriched[idx] = replace(enriched[idx], hint_date=fallback_iso)

            if since_date:
                stop_probing = False
                for idx in range(start, end):
                    d = enriched[idx].hint_date
                    if d is not None:
                        if d < since_date:
                            older_streak += 1
                            if older_streak >= 8:
                                stop_probing = True
                                break
                        else:
                            older_streak = 0
                if stop_probing:
                    # Drop unprobed historical tail below since_date so ancient undated PDFs
                    # don't bypass filter_notices_since() with hint_date=None.
                    enriched = enriched[:end]
                    break

        return enriched


class JuStudentNotificationsAdapter(_JuDrupalPdfListAdapter):
    """Academic & student notifications on jammuuniversity.ac.in/student/Notification."""

    source_id = "ju_student_notifications"
    url = "https://www.jammuuniversity.ac.in/student/Notification"
    default_category: NoticeCategory = "general"
    max_scan_items = 60


class JuNonTeachingJobsAdapter(_JuDrupalPdfListAdapter):
    """Non-teaching & technical recruitment notices on jammuuniversity.ac.in/jobsatju."""

    source_id = "ju_jobs_nonteaching"
    url = "https://www.jammuuniversity.ac.in/jobsatju/non-teaching-staff-technical-staff"
    default_category: NoticeCategory = "advertisement"
    max_scan_items = 60


class JuTeachingJobsAdapter(_JuDrupalPdfListAdapter):
    """Teaching faculty recruitment notices on jammuuniversity.ac.in/jobsatju/teaching-staff."""

    source_id = "ju_jobs_teaching"
    url = "https://www.jammuuniversity.ac.in/jobsatju/teaching-staff"
    default_category: NoticeCategory = "advertisement"
    max_scan_items = 40


def _extract_announcement_node_stubs(html: str, base_url: str, source_id: str) -> list[ScrapedNotice]:
    """Parse `/node/<id>` stubs from a JU `/announcements` listing page."""
    soup = BeautifulSoup(html, "html.parser")
    container = soup.find("main") or soup.find(id="main-content") or soup
    stubs: list[ScrapedNotice] = []
    seen: set[str] = set()

    for anchor in container.find_all("a", href=True):
        href = (anchor.get("href") or "").strip()
        if not _NODE_HREF_RE.match(href):
            continue
        node_url = canonicalize_ju_url(base_url, href)
        if not node_url or node_url in seen:
            continue
        title = clean_ju_title(anchor.get_text(" ", strip=True))
        if not title:
            continue
        seen.add(node_url)
        stubs.append(
            ScrapedNotice(
                id=make_notice_id(node_url),
                site_key="ju",
                source_id=source_id,
                official_url=node_url,
                raw_title=title,
                hint_category=infer_ju_category(title),
                hint_date=None,
            )
        )
    return stubs


def _resolve_announcement_node(http: httpx.Client, stub: ScrapedNotice) -> ScrapedNotice | None:
    """Fetch a JU `/node/<id>` page to extract its publication date and primary PDF link."""
    for attempt in range(2):
        try:
            resp = http.get(stub.official_url)
            if resp.status_code != 200:
                return None
            soup = BeautifulSoup(resp.text, "html.parser")
            main = soup.find("main") or soup.find(id="main-content") or soup

            pdf_url: str | None = None
            for anchor in main.find_all("a", href=True):
                href = (anchor.get("href") or "").strip()
                path_only = href.lower().split("?", 1)[0].split("#", 1)[0]
                if path_only.endswith(".pdf") and not path_only.rstrip("/").endswith("/.pdf"):
                    pdf_url = canonicalize_ju_url(stub.official_url, href)
                    if pdf_url:
                        break
            if not pdf_url:
                return None

            main_text = re.sub(r"\s+", " ", main.get_text(" ", strip=True))
            iso_date = parse_ju_date_text(main_text[:600])
            if not iso_date:
                iso_date = parse_ju_filename_date(pdf_url) or _head_pdf_last_modified_iso(
                    http, pdf_url
                )

            return ScrapedNotice(
                id=make_notice_id(pdf_url),
                site_key=stub.site_key,
                source_id=stub.source_id,
                official_url=pdf_url,
                raw_title=stub.raw_title,
                hint_category=infer_ju_category(stub.raw_title),
                hint_date=iso_date,
            )
        except httpx.HTTPError:
            if attempt == 1:
                return None
    return None


class JuAnnouncementsAdapter(SourceAdapter):
    """Announcements & Notifications on jammuuniversity.ac.in/announcements (paginated Drupal nodes)."""

    source_id = "ju_announcements"
    site_key = "ju"
    url = "https://www.jammuuniversity.ac.in/announcements"
    max_scan_items = 40

    def parse(self, html: str) -> list[ScrapedNotice]:
        return _extract_announcement_node_stubs(html, self.url, self.source_id)

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        resolved_by_url: dict[str, ScrapedNotice] = {}
        ordered_urls: list[str] = []

        def _resolve_batch(stubs: list[ScrapedNotice]) -> list[ScrapedNotice]:
            if not stubs:
                return []
            ordered: list[ScrapedNotice | None] = [None] * len(stubs)
            workers = min(JU_HTTP_WORKERS, len(stubs))
            with ThreadPoolExecutor(max_workers=workers) as pool:
                futs = {
                    pool.submit(_resolve_announcement_node, http, stub): idx
                    for idx, stub in enumerate(stubs)
                }
                for fut in as_completed(futs):
                    ordered[futs[fut]] = fut.result()
            return [item for item in ordered if item is not None]

        # Always resolve page 0 (10 newest announcements)
        page0_resolved = _resolve_batch(parsed_items)
        for item in page0_resolved:
            if item.official_url not in resolved_by_url:
                resolved_by_url[item.official_url] = item
                ordered_urls.append(item.official_url)

        if backfill_sequential:
            older_pages = 0
            for page_num in range(1, MAX_ANNOUNCEMENTS_BACKFILL_PAGES + 1):
                if len(ordered_urls) >= self.max_scan_items:
                    break
                page_url = f"{self.url}?page={page_num}"
                try:
                    resp = http.get(page_url)
                    if resp.status_code != 200:
                        break
                except httpx.HTTPError:
                    break
                stubs = _extract_announcement_node_stubs(resp.text, self.url, self.source_id)
                if not stubs:
                    break
                resolved_page = _resolve_batch(stubs)
                page_has_recent = False
                for item in resolved_page:
                    if not since_date or not item.hint_date or item.hint_date >= since_date:
                        page_has_recent = True
                    if item.official_url not in resolved_by_url:
                        resolved_by_url[item.official_url] = item
                        ordered_urls.append(item.official_url)
                if since_date and not page_has_recent:
                    older_pages += 1
                    if older_pages >= 2:
                        break
                else:
                    older_pages = 0

        return [resolved_by_url[u] for u in ordered_urls[: self.max_scan_items]]


def _parse_coeju_listing_html(
    html: str,
    base_url: str,
    source_id: str,
    *,
    include_pinned_pdfs: bool = True,
) -> list[ScrapedNotice]:
    """Extract `det.aspx?type=<1|2>&id=<N>` notices and pinned PDFs from COEJU HTML."""
    soup = BeautifulSoup(html, "html.parser")
    items: list[ScrapedNotice] = []
    seen_urls: set[str] = set()

    for anchor in soup.find_all("a"):
        onclick = (anchor.get("onclick") or "").strip()
        href = (anchor.get("href") or "").strip()
        title = clean_ju_title(anchor.get_text(" ", strip=True))
        if not title:
            continue

        det_match = _COEJU_DET_RE.search(onclick) or _COEJU_DET_RE.search(href)
        if det_match:
            notice_type = int(det_match.group(1))
            item_id = int(det_match.group(2))
            canonical_url = canonical_coeju_det_url(notice_type, item_id)
            if canonical_url in seen_urls:
                continue
            seen_urls.add(canonical_url)
            default_cat: NoticeCategory = "result" if notice_type == 1 else "exam_update"
            items.append(
                ScrapedNotice(
                    id=make_notice_id(canonical_url),
                    site_key="ju",
                    source_id=source_id,
                    official_url=canonical_url,
                    raw_title=title,
                    hint_category=infer_ju_category(title, default=default_cat),
                    hint_date=None,
                )
            )
            continue

        if include_pinned_pdfs and href:
            path_only = href.lower().split("?", 1)[0].split("#", 1)[0]
            filename_lower = path_only.rsplit("/", 1)[-1]
            if path_only.endswith(".pdf") and filename_lower not in _STATIC_COEJU_SKIP_PATHS:
                canonical_url = canonicalize_ju_url(base_url, href)
                if not canonical_url or canonical_url in seen_urls:
                    continue
                seen_urls.add(canonical_url)
                items.append(
                    ScrapedNotice(
                        id=make_notice_id(canonical_url),
                        site_key="ju",
                        source_id=source_id,
                        official_url=canonical_url,
                        raw_title=title,
                        hint_category=infer_ju_category(title, default="exam_update"),
                        hint_date=parse_ju_filename_date(canonical_url),
                    )
                )

    return items


def _fetch_coeju_det_notice(
    http: httpx.Client,
    notice_type: int,
    item_id: int,
    source_id: str,
) -> ScrapedNotice | None:
    """Fetch a COEJU `det.aspx` popup and return a dated ScrapedNotice if valid."""
    url = canonical_coeju_det_url(notice_type, item_id)
    for attempt in range(2):
        try:
            resp = http.get(url)
            if resp.status_code != 200:
                return None
            iso_date, title, has_btn = parse_coeju_det_html(resp.text)
            if not has_btn or not title:
                return None
            default_cat: NoticeCategory = "result" if notice_type == 1 else "exam_update"
            return ScrapedNotice(
                id=make_notice_id(url),
                site_key="ju",
                source_id=source_id,
                official_url=url,
                raw_title=title,
                hint_category=infer_ju_category(title, default=default_cat),
                hint_date=iso_date,
            )
        except httpx.HTTPError:
            if attempt == 1:
                return None
    return None


def _sort_coeju_notices(items: list[ScrapedNotice]) -> list[ScrapedNotice]:
    def sort_key(it: ScrapedNotice) -> tuple[str, int, int]:
        params = extract_coeju_det_params(it.official_url)
        if params is not None:
            return (it.hint_date or "", params[1], params[0])
        return (it.hint_date or "", 0, 0)

    return sorted(items, key=sort_key, reverse=True)


class JuCoeExamsAdapter(SourceAdapter):
    """Controller of Examinations, University of Jammu (`https://www.coeju.com/`).

    Parses pinned PDF notices, Results/Notifications (`det.aspx?type=1&id=...`), and
    Date Sheets/Centre Notices (`det.aspx?type=2&id=...`), with forward ID lookahead and
    optional backfill from `notices.aspx` and `circulars.aspx`.
    """

    source_id = "ju_coe_exams"
    site_key = "ju"
    url = COEJU_BASE_URL
    max_scan_items = 60

    def parse(self, html: str) -> list[ScrapedNotice]:
        return _parse_coeju_listing_html(html, self.url, self.source_id, include_pinned_pdfs=True)

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        by_id: dict[str, ScrapedNotice] = {it.id: it for it in parsed_items}

        # 1. Optional backfill from full listing pages (notices.aspx + circulars.aspx)
        if backfill_sequential:
            for listing_url, cap in (
                (COEJU_NOTICES_URL, 110),
                (COEJU_CIRCULARS_URL, COEJU_BACKFILL_MAX_CIRCULARS),
            ):
                try:
                    resp = http.get(listing_url)
                    if resp.status_code == 200:
                        extra = _parse_coeju_listing_html(
                            resp.text, self.url, self.source_id, include_pinned_pdfs=False
                        )
                        for item in extra[:cap]:
                            by_id.setdefault(item.id, item)
                except httpx.HTTPError:
                    continue

        # 2. Forward lookahead on both type=1 (results/notifications) and type=2 (datesheets/circulars)
        max_by_type: dict[int, int] = {}
        for item in by_id.values():
            params = extract_coeju_det_params(item.official_url)
            if params is not None:
                ntype, iid = params
                max_by_type[ntype] = max(max_by_type.get(ntype, 0), iid)

        for ntype, max_id in max_by_type.items():
            for cand_id in range(max_id + 1, max_id + COEJU_LOOKAHEAD_STEPS + 1):
                cand_url = canonical_coeju_det_url(ntype, cand_id)
                cand_notice_id = make_notice_id(cand_url)
                if cand_notice_id in known_ids or cand_notice_id in by_id:
                    continue
                probed = _fetch_coeju_det_notice(http, ntype, cand_id, self.source_id)
                if probed is not None:
                    by_id[probed.id] = probed
                else:
                    break

        # 3. Enrich dates for unknown items via lightweight parallel det.aspx GET or PDF HEAD
        to_enrich_det: list[tuple[str, int, int]] = []
        to_enrich_pdf: list[tuple[str, str]] = []
        for item in by_id.values():
            if item.id in known_ids or item.hint_date is not None:
                continue
            params = extract_coeju_det_params(item.official_url)
            if params is not None:
                to_enrich_det.append((item.id, params[0], params[1]))
            else:
                to_enrich_pdf.append((item.id, item.official_url))

        if to_enrich_det:
            workers = min(JU_HTTP_WORKERS, len(to_enrich_det))
            with ThreadPoolExecutor(max_workers=workers) as pool:
                futs = {
                    pool.submit(_fetch_coeju_det_notice, http, ntype, iid, self.source_id): nid
                    for nid, ntype, iid in to_enrich_det
                }
                for fut in as_completed(futs):
                    nid = futs[fut]
                    fetched = fut.result()
                    if fetched is not None:
                        prev = by_id[nid]
                        best_title = (
                            fetched.raw_title
                            if len(fetched.raw_title) >= len(prev.raw_title)
                            else prev.raw_title
                        )
                        by_id[nid] = replace(
                            prev,
                            raw_title=best_title,
                            hint_category=infer_ju_category(
                                best_title, default=fetched.hint_category
                            ),
                            hint_date=fetched.hint_date or prev.hint_date,
                        )

        if to_enrich_pdf:
            workers = min(JU_HTTP_WORKERS, len(to_enrich_pdf))
            with ThreadPoolExecutor(max_workers=workers) as pool:
                futs = {
                    pool.submit(_head_pdf_last_modified_iso, http, pdf_url): nid
                    for nid, pdf_url in to_enrich_pdf
                }
                for fut in as_completed(futs):
                    nid = futs[fut]
                    lm_iso = fut.result()
                    if lm_iso:
                        by_id[nid] = replace(by_id[nid], hint_date=lm_iso)

        return _sort_coeju_notices(list(by_id.values()))
