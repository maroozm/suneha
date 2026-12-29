from __future__ import annotations

import re
from dataclasses import replace
from datetime import datetime

from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.http_client import make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

# JKSSB PDF filenames almost always end with DDMMYYYY.pdf (with or without separators/underscores,
# e.g. _28122026.pdf, ImportantNotice25112026.pdf, _28.12.2026.pdf). This reflects the actual
# notice issuance/upload date, whereas title text frequently cites older 2020-2025 advertisements.
_FILENAME_DATE_RE = re.compile(
    r"(?<!\d)(\d{2})[._-]?(0[1-9]|1[0-2])[._-]?(20\d{2})\.pdf$",
    re.IGNORECASE,
)
_TITLE_DATE_RE = re.compile(r"\b(\d{2})[./-](0[1-9]|1[0-2])[./-](20\d{2})\b")

# Strip references to older advertisements ("advertised vide Advertisement Notification No. 04 of 2022")
# before deciding whether a notice is itself a new recruitment advertisement.
_PAST_ADVT_REFERENCE_RE = re.compile(
    r"\b(?:advertised\s+)?(?:vide|pursuant\s+to|under|reference\s+to|against)\s+"
    r"(?:jkssb\s+)?advertisement(?:\s+notification)?(?:\s+no\.?)?\s*"
    r"(?:\d{1,2}\s+of\s+20\d{2})?",
    re.IGNORECASE,
)


def _to_valid_iso(day_s: str, month_s: str, year_s: str) -> str | None:
    try:
        dt = datetime(int(year_s), int(month_s), int(day_s))
        if 2010 <= dt.year <= 2035:
            return dt.strftime("%Y-%m-%d")
    except ValueError:
        return None
    return None


def extract_iso_date(title: str, url: str) -> str | None:
    """Extract YYYY-MM-DD issuance date, prioritizing the PDF filename over title dates."""
    if url:
        filename = url.rsplit("/", 1)[-1]
        url_matches = _FILENAME_DATE_RE.findall(filename)
        for day_s, month_s, year_s in reversed(url_matches):
            iso = _to_valid_iso(day_s, month_s, year_s)
            if iso:
                return iso

    if title:
        title_matches = _TITLE_DATE_RE.findall(title)
        for day_s, month_s, year_s in reversed(title_matches):
            iso = _to_valid_iso(day_s, month_s, year_s)
            if iso:
                return iso

    return None


def infer_category(title: str, default: NoticeCategory = "general") -> NoticeCategory:
    """Fast heuristic categorizer used before / as fallback for Gemini."""
    t = title.lower()
    if "extension" in t and ("last date" in t or "submission" in t or "online application" in t):
        return "date_extension"
    if "waiting list" in t:
        return "waiting_list"
    if (
        "selection list" in t
        or "provisional selection" in t
        or "final selection" in t
        or "release of recommendation" in t
        or "release of withheld recommendation" in t
    ):
        return "selection_list"
    if "cancellation of" in t and ("candidature" in t or "recommendation" in t):
        return "general"
    if "answer key" in t:
        return "answer_key"
    if "admit card" in t:
        return "admit_card"
    if "document verification" in t or "dv notice" in t or "dv of" in t:
        return "dv_notice"
    if "syllabus" in t or "syllabi" in t:
        return "syllabus"
    if "postponement" in t or "reschedul" in t or "examination calendar" in t or "conduct of" in t:
        return "exam_update"
    if "result" in t or "score sheet" in t or "score-sheet" in t or "merit list" in t:
        return "result"

    cleaned_for_advt = _PAST_ADVT_REFERENCE_RE.sub(" ", t)
    if "advertisement" in cleaned_for_advt or re.match(
        r"^\s*\d{1,2}\s+of\s+20\d{2}\b", cleaned_for_advt
    ):
        return "advertisement"
    return default


def filter_notices_since(
    items: list[ScrapedNotice],
    since_date: str,
    max_older_streak: int = 15,
) -> list[ScrapedNotice]:
    """Filter a newest-first notice list down to items issued on or after `since_date`."""
    filtered: list[ScrapedNotice] = []
    older_streak = 0
    for item in items:
        if item.hint_date is not None:
            if item.hint_date < since_date:
                older_streak += 1
                if older_streak >= max_older_streak:
                    break
                continue
            older_streak = 0
        filtered.append(item)
    return filtered


class _JkssbTableAdapter(SourceAdapter):
    """Shared parser for JKSSB static HTML tables (Whatsnew, Advertisement, SelectionList)."""

    site_key = "jkssb"
    default_category: NoticeCategory = "general"

    def parse(self, html: str) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        table = soup.select_one("table.table-bordered")
        if table is None:
            return []

        items: list[ScrapedNotice] = []
        seen_urls: set[str] = set()
        last_known_date: str | None = None

        # Works for both Advertisement.html (rows inside <tbody>) and Whatsnew.html
        # (where <tbody> is empty and <tr> elements are direct children of <table>).
        for anchor in table.select("tr td a[href]"):
            href = (anchor.get("href") or "").strip()
            if not href or not href.lower().endswith(".pdf"):
                continue
            # Guard against broken placeholder paths like "../Pdf/.pdf"
            if href.rstrip("/").lower().endswith("/.pdf") or href.lower() == ".pdf":
                continue

            raw_title = re.sub(r"\s+", " ", anchor.get_text(" ", strip=True)).strip()
            if not raw_title:
                continue

            canonical_url = normalize_url(self.url, href)
            if canonical_url in seen_urls:
                continue
            seen_urls.add(canonical_url)

            extracted_date = extract_iso_date(raw_title, canonical_url)
            if extracted_date is not None:
                last_known_date = extracted_date

            items.append(
                ScrapedNotice(
                    id=make_notice_id(canonical_url),
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=raw_title,
                    hint_category=infer_category(raw_title, default=self.default_category),
                    hint_date=extracted_date or last_known_date,
                )
            )
            if len(items) >= self.max_scan_items:
                break

        # If any leading rows had no date, backfill from the first subsequent dated row
        first_dated = next((it.hint_date for it in items if it.hint_date is not None), None)
        if first_dated is not None:
            items = [
                replace(it, hint_date=first_dated) if it.hint_date is None else it for it in items
            ]

        return items


class JkssbWhatsNewAdapter(_JkssbTableAdapter):
    """Primary live master feed on jkssb.nic.in (ads, selection lists, exam updates, DV, keys)."""

    source_id = "jkssb_whatsnew"
    url = "https://jkssb.nic.in/Whatsnew.html"
    max_scan_items = 40
    default_category: NoticeCategory = "general"


class JkssbAdvertisementsAdapter(_JkssbTableAdapter):
    """Dedicated advertisements backup feed on jkssb.nic.in."""

    source_id = "jkssb_advertisements"
    url = "https://jkssb.nic.in/Advertisement.html"
    max_scan_items = 25
    default_category: NoticeCategory = "advertisement"
