from __future__ import annotations

import html as html_lib
import re
from dataclasses import replace
from datetime import UTC
from email.utils import parsedate_to_datetime
from urllib.parse import unquote, urlsplit

import httpx
from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkssb import _PAST_ADVT_REFERENCE_RE, _to_valid_iso, infer_category
from suneha_scraper.http_client import head_pdf_metadata, make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

JKHED_HOST = "highereducation.jk.gov.in"
JKHED_NOTIFICATIONS_URL = "https://highereducation.jk.gov.in/notification.html"
JKHED_ORDERS_URL = "https://highereducation.jk.gov.in/order.html"

# Explicit `Dated DD-MM-YYYY` / `Dated: 16.07.2026` takes top priority over trailing
# reference dates like "as it stood on 31.05.2026" or upload batch suffixes in filenames.
_EXPLICIT_DATED_RE = re.compile(
    r"\bdated?\s*[:.\-–—]?\s*(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b",
    re.IGNORECASE,
)
_STOOD_ON_CLAUSE_RE = re.compile(
    r"\b(?:as\s+it\s+stood\s+on|as\s+stood\s+on|as\s+on|ending)\s+"
    r"\d{1,2}[./-]\d{1,2}[./-]20\d{2}\b",
    re.IGNORECASE,
)
_FILENAME_FULL_DATE_RE = re.compile(
    r"(?<!\d)(\d{1,2})[._-](\d{1,2})[._-](20\d{2})(?=\D*$|\.pdf$)",
    re.IGNORECASE,
)
# Handles concatenated order+date filenames such as `45624-12-2025.pdf` -> `24-12-2025`.
_FILENAME_SUFFIX_DATE_RE = re.compile(
    r"(\d{2})[._-](0[1-9]|1[0-2])[._-](20\d{2})\.pdf$",
    re.IGNORECASE,
)
_ANY_DMY_RE = re.compile(r"\b(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b")

_BARE_GENERIC_TITLES: frozenset[str] = frozenset(
    {
        "",
        "notice",
        "final notice",
        "public notice",
        "notification",
        "retirement notification",
        "notification-retirement",
        "order",
        "government order",
        "govt order",
        "corrigendum",
        "circular",
    }
)
_MEANINGLESS_STEM_RE = re.compile(
    r"^(?:notice|notification|order|circular|scan|doc|document|img|adobe\s*scan)"
    r"[\s._-]*(?:\d+|\(\d+\))*$",
    re.IGNORECASE,
)

# Pre-December-2025 legacy files on highereducation.jk.gov.in were bulk-copied onto the server
# on `Fri, 26 Dec 2025 12:10–12:12 GMT` (verified via PDF `/CreationDate` = 2025-09-25 and older).
_LEGACY_MIGRATION_SENTINEL_DATE = "2025-09-25"


def _pad2(num_s: str) -> str:
    return f"{int(num_s):02d}"


def normalize_jkhed_href(base_url: str, href: str) -> str | None:
    """Normalize Higher Education PDF links and drop dead external legacy hosts."""
    cleaned = href.strip()
    if not cleaned or cleaned.startswith(("#", "javascript:")):
        return None
    if not cleaned.lower().startswith(("http://", "https://")):
        cleaned = re.sub(r"/{2,}", "/", cleaned)

    path_only = cleaned.lower().split("?", 1)[0].split("#", 1)[0]
    if not path_only.endswith(".pdf") or path_only.rstrip("/").endswith("/.pdf"):
        return None

    normalized = normalize_url(base_url, cleaned)
    if normalized.startswith(f"http://{JKHED_HOST}/"):
        normalized = "https://" + normalized[len("http://") :]

    parsed = urlsplit(normalized)
    if parsed.netloc.lower() != JKHED_HOST:
        return None
    return normalized


def _word_tokens(text: str) -> set[str]:
    return set(re.findall(r"[a-z0-9]+", text.lower()))


def enrich_generic_title_from_url(clean_title: str, canonical_url: str) -> str:
    """Enrich bare anchor labels like `'Notice'` using descriptive PDF filename stems."""
    probe_key = re.sub(r"\s+", " ", clean_title.strip(" .:-_*")).lower()
    filename = unquote(urlsplit(canonical_url).path.rsplit("/", 1)[-1])
    stem = filename[:-4] if filename.lower().endswith(".pdf") else filename
    stem_clean = re.sub(r"\s+", " ", stem.replace("_", " ")).strip(" .:-_")

    if probe_key not in _BARE_GENERIC_TITLES:
        return clean_title
    if not stem_clean or _MEANINGLESS_STEM_RE.match(stem_clean):
        return clean_title or "Official Notice"

    base_label = clean_title.strip(" .:-_*") or "Notice"
    new_tokens = _word_tokens(stem_clean) - _word_tokens(base_label)
    if not new_tokens or all(tok.isdigit() for tok in new_tokens):
        return clean_title or base_label

    leading_label_re = re.compile(
        r"^" + r"[\s._\-–—]+".join(re.escape(part) for part in base_label.split()),
        re.IGNORECASE,
    )
    prefix_match = leading_label_re.match(stem_clean)
    if prefix_match:
        remainder = stem_clean[prefix_match.end() :].strip(" .:-_–—")
        if remainder and not re.fullmatch(r"\d+", remainder):
            return f"{base_label} — {remainder}"
        return clean_title or base_label
    return f"{base_label} — {stem_clean}"


def clean_jkhed_title(raw_text: str, canonical_url: str) -> str:
    unescaped = html_lib.unescape(raw_text)
    collapsed = re.sub(r"\s+", " ", unescaped).strip().strip("*")
    if collapsed.lower().endswith(".pdf"):
        collapsed = collapsed[:-4].rstrip()
    collapsed = collapsed.strip()
    return enrich_generic_title_from_url(collapsed, canonical_url)


def extract_jkhed_iso_date(title: str, canonical_url: str) -> str | None:
    """Extract YYYY-MM-DD issuance date, prioritizing explicit `Dated DD-MM-YYYY` clauses."""
    if title:
        for d_s, m_s, y_s in reversed(_EXPLICIT_DATED_RE.findall(title)):
            iso = _to_valid_iso(_pad2(d_s), _pad2(m_s), y_s)
            if iso:
                return iso

    if canonical_url:
        filename = unquote(urlsplit(canonical_url).path.rsplit("/", 1)[-1])
        for regex in (_FILENAME_FULL_DATE_RE, _FILENAME_SUFFIX_DATE_RE):
            for d_s, m_s, y_s in reversed(regex.findall(filename)):
                iso = _to_valid_iso(_pad2(d_s), _pad2(m_s), y_s)
                if iso:
                    return iso

    if title:
        scrubbed = _STOOD_ON_CLAUSE_RE.sub(" ", title)
        for d_s, m_s, y_s in reversed(_ANY_DMY_RE.findall(scrubbed)):
            iso = _to_valid_iso(_pad2(d_s), _pad2(m_s), y_s)
            if iso:
                return iso

    return None


def infer_edu_category(title: str, default: NoticeCategory = "general") -> NoticeCategory:
    """Shared heuristic categorizer for Higher Education & School Education notices/orders."""
    t = title.lower()
    if (
        "extension of timeline" in t
        or "extension of tameline" in t
        or ("extension" in t and ("date" in t or "timeline" in t or "tameline" in t or "submission" in t or "application" in t))
    ):
        return "date_extension"
    if "waiting list" in t or "wait list" in t:
        return "waiting_list"
    if (
        "selection of candidate" in t
        or "selection of candidates" in t
        or "select list" in t
        or "selection list" in t
        or "provisional selection" in t
        or "final selection" in t
    ) and "cancellation" not in t:
        return "selection_list"
    if "answer key" in t:
        return "answer_key"
    if "admit card" in t:
        return "admit_card"
    if (
        "document verification" in t
        or "verification of documents" in t
        or "verification of character and antecedents" in t
    ):
        return "dv_notice"
    if "syllabus" in t or "syllabi" in t:
        return "syllabus"
    if (
        "declaration of result" in t
        or "result of" in t
        or "merit list" in t
    ):
        return "result"
    if (
        "date sheet" in t
        or "examination schedule" in t
        or "admission notification" in t
        or "admission schedule" in t
    ):
        return "exam_update"

    cleaned_for_advt = _PAST_ADVT_REFERENCE_RE.sub(" ", t)
    cleaned_for_advt = re.sub(
        r"[-–—,\s]+advertisement\s+(?:notification\s+)?no\.?\s*\d+.*$",
        " ",
        cleaned_for_advt,
        flags=re.IGNORECASE,
    )
    if (
        "advertisement" in cleaned_for_advt
        or "applications are invited" in cleaned_for_advt
        or "inviting applications" in cleaned_for_advt
        or "appointment of vice chancellor" in cleaned_for_advt
        or "appointment of vice-chancellor" in cleaned_for_advt
    ):
        return "advertisement"

    return infer_category(title, default=default)


def is_jkhed_legacy_migration_last_modified(last_modified: str | None) -> bool:
    """Detect the `Fri, 26 Dec 2025 12:10–12:12 GMT` bulk server migration timestamp."""
    if not last_modified:
        return False
    try:
        dt = parsedate_to_datetime(last_modified).astimezone(UTC)
        return dt.strftime("%Y-%m-%d") == "2025-12-26" and dt.hour == 12
    except (TypeError, ValueError):
        return False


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


class _JkhedHtmlAdapter(SourceAdapter):
    """Shared parser for `highereducation.jk.gov.in` (`notification.html` and `order.html`).

    Note: Both pages emit unclosed `<table id="dataTables-example..."><tr><td>...` fragments per
    row, so we iterate `<a href="...">` elements in document order rather than nested `<tr>` trees.
    """

    site_key = "jkhed"
    requires_indian_ip = False
    default_category: NoticeCategory = "general"

    def parse(self, html: str) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        items: list[ScrapedNotice] = []
        seen_urls: set[str] = set()

        for anchor in soup.find_all("a", href=True):
            raw_href = (anchor.get("href") or "").strip()
            canonical_url = normalize_jkhed_href(self.url, raw_href)
            if not canonical_url or canonical_url in seen_urls:
                continue

            raw_text = anchor.get_text(" ", strip=True)
            title = clean_jkhed_title(raw_text, canonical_url)
            if not title:
                continue

            seen_urls.add(canonical_url)
            hint_date = extract_jkhed_iso_date(title, canonical_url)

            items.append(
                ScrapedNotice(
                    id=make_notice_id(canonical_url),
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
        older_streak = 0
        stop_probing = False
        last_seen_valid_date: str | None = None

        for item in parsed_items:
            if item.hint_date is not None:
                last_seen_valid_date = item.hint_date
                if since_date and item.hint_date < since_date:
                    older_streak += 1
                    if older_streak >= 8:
                        stop_probing = True
                else:
                    older_streak = 0
                enriched.append(item)
                continue

            if item.id in known_ids:
                enriched.append(item)
                continue

            if stop_probing:
                fallback_old = (
                    _LEGACY_MIGRATION_SENTINEL_DATE
                    if (since_date and since_date > _LEGACY_MIGRATION_SENTINEL_DATE)
                    else last_seen_valid_date
                )
                enriched.append(replace(item, hint_date=fallback_old))
                continue

            lm, _ = head_pdf_metadata(http, item.official_url)
            if is_jkhed_legacy_migration_last_modified(lm):
                iso = _LEGACY_MIGRATION_SENTINEL_DATE
                if since_date and iso < since_date:
                    older_streak += 1
                    if older_streak >= 2:
                        stop_probing = True
            else:
                iso = _last_modified_to_iso(lm) or last_seen_valid_date
                if iso:
                    last_seen_valid_date = iso
                    if since_date and iso < since_date:
                        older_streak += 1
                        if older_streak >= 6:
                            stop_probing = True
                    else:
                        older_streak = 0

            enriched.append(replace(item, hint_date=iso))

        return enriched


class JkhedNotificationsAdapter(_JkhedHtmlAdapter):
    """Live Notifications feed (`notification.html` embedded inside `govtnotification.html`)."""

    source_id = "jkhed_notifications"
    url = JKHED_NOTIFICATIONS_URL
    max_scan_items = 60
    default_category: NoticeCategory = "general"


class JkhedOrdersAdapter(_JkhedHtmlAdapter):
    """Live Government Orders feed (`order.html` embedded inside `govtorder.html`)."""

    source_id = "jkhed_orders"
    url = JKHED_ORDERS_URL
    max_scan_items = 60
    default_category: NoticeCategory = "general"
