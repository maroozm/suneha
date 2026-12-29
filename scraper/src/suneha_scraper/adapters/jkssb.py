from __future__ import annotations

import re
from datetime import datetime

from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.http_client import make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

_DATE_PATTERNS = [
    # e.g. 28.12.2026 or 28/12/2026 or 28-12-2026
    re.compile(r"\b(\d{2})[./-](\d{2})[./-](20\d{2})\b"),
    # e.g. _28122026.pdf in JKSSB filenames (DDMMYYYY)
    re.compile(r"_(\d{2})(\d{2})(20\d{2})\.pdf$", re.IGNORECASE),
]


def extract_iso_date(title: str, url: str) -> str | None:
    """Extract YYYY-MM-DD date from title text or JKSSB PDF filename suffix."""
    for text in (title, url):
        for pat in _DATE_PATTERNS:
            matches = pat.findall(text)
            if not matches:
                continue
            # Prefer the last date in the title (usually the notification issuance date)
            day_s, month_s, year_s = matches[-1]
            try:
                dt = datetime(int(year_s), int(month_s), int(day_s))
                if 2010 <= dt.year <= 2035:
                    return dt.strftime("%Y-%m-%d")
            except ValueError:
                continue
    return None


def infer_category(title: str, default: NoticeCategory = "general") -> NoticeCategory:
    """Fast heuristic categorizer used before / as fallback for Gemini."""
    t = title.lower()
    if "extension" in t and ("last date" in t or "submission" in t or "online application" in t):
        return "date_extension"
    if "waiting list" in t:
        return "waiting_list"
    if "selection list" in t or "provisional selection" in t or "final selection" in t:
        return "selection_list"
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
    if "result" in t or "score sheet" in t or "merit list" in t:
        return "result"
    if "advertisement" in t or re.search(r"\b\d{1,2}\s+of\s+20\d{2}\b", t):
        return "advertisement"
    return default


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

            items.append(
                ScrapedNotice(
                    id=make_notice_id(canonical_url),
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=raw_title,
                    hint_category=infer_category(raw_title, default=self.default_category),
                    hint_date=extract_iso_date(raw_title, canonical_url),
                )
            )
            if len(items) >= self.max_scan_items:
                break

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
