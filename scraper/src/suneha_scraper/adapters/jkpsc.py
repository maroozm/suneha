from __future__ import annotations

import html as html_lib
import logging
import re
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import replace

import httpx
from bs4 import BeautifulSoup

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkssb import _to_valid_iso, extract_iso_date, infer_category
from suneha_scraper.http_client import make_notice_id, normalize_url
from suneha_scraper.models import NoticeCategory, ScrapedNotice

logger = logging.getLogger(__name__)

JKPSC_BASE_URL = "https://jkpsc.nic.in/"
JKPSC_DOWNLOADER_TEMPLATE = "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid={nid}&type={ntype}"

_NID_QUERY_RE = re.compile(r"(?:[?&]|^)nid=(\d+)\b", re.IGNORECASE)
_TYPE_QUERY_RE = re.compile(r"(?:[?&]|^)type=([a-z0-9_]+)\b", re.IGNORECASE)
_LEADING_SLASH_DATE_RE = re.compile(r"^\s*(\d{2})[./-](0[1-9]|1[0-2])[./-](20\d{2})\s*(.*)$")
_CD_FILENAME_RE = re.compile(
    r"""filename\*?=(?:UTF-8''|")?([^";\r\n]+)"?""",
    re.IGNORECASE,
)
_TRAILING_FILE_DATE_RE = re.compile(
    r"[\s._-]*(\d{2})[._-](0[1-9]|1[0-2])[._-](20\d{2})\.pdf$",
    re.IGNORECASE,
)
# JKPSC filenames occasionally contain malformed '&amp' without a trailing semicolon (e.g. 'J&ampK').
_MALFORMED_AMP_RE = re.compile(r"&amp(?=[A-Za-z0-9_\s])")

# Hard floor so runaway sequential scans never walk back into 2018-2024 archives unintentionally.
MIN_BACKFILL_NID_FLOOR = 17000
BACKFILL_CHUNK_SIZE = 64
BACKFILL_WORKERS = 8
FORWARD_LOOKAHEAD_CAP = 20
FORWARD_MISS_STOP = 5
DAILY_GAP_WINDOW = 15


def extract_jkpsc_nid(url: str) -> int | None:
    match = _NID_QUERY_RE.search(url)
    if not match:
        return None
    return int(match.group(1))


def canonical_jkpsc_downloader_url(nid: int, ntype: str = "n") -> str:
    return JKPSC_DOWNLOADER_TEMPLATE.format(nid=nid, ntype=ntype.strip().lower() or "n")


def normalize_jkpsc_href(base_url: str, href: str) -> str | None:
    """Normalize JKPSC homepage links, rejecting empty `nid=` placeholders and non-PDF pages."""
    cleaned = href.strip()
    if not cleaned or cleaned.startswith(("#", "javascript:")):
        return None

    low = cleaned.lower()
    if "downloader1.ashx" in low or "nid=" in low:
        nid_match = _NID_QUERY_RE.search(cleaned)
        if not nid_match:
            return None
        type_match = _TYPE_QUERY_RE.search(cleaned)
        ntype = type_match.group(1).lower() if type_match else "n"
        return canonical_jkpsc_downloader_url(int(nid_match.group(1)), ntype)

    path_only = low.split("?", 1)[0].split("#", 1)[0]
    if not path_only.endswith(".pdf") or path_only.rstrip("/").endswith("/.pdf"):
        return None

    normalized = normalize_url(base_url, cleaned)
    if normalized.startswith("http://jkpsc.nic.in/"):
        normalized = "https://" + normalized[len("http://") :]
    return normalized


def clean_jkpsc_text(raw: str) -> str:
    unescaped = html_lib.unescape(_MALFORMED_AMP_RE.sub("&", raw))
    return re.sub(r"\s+", " ", unescaped).strip()


def parse_jkpsc_content_disposition(cd_header: str) -> tuple[str | None, str | None]:
    """Extract `(clean_title, iso_date)` from JKPSC `Content-Disposition` filename headers."""
    if not cd_header or "filename" not in cd_header.lower():
        return None, None

    fn_match = _CD_FILENAME_RE.search(cd_header)
    filename = (fn_match.group(1) if fn_match else cd_header).strip().strip('"').strip("'")
    if not filename:
        return None, None

    iso_date: str | None = None
    date_match = _TRAILING_FILE_DATE_RE.search(filename)
    if date_match:
        iso_date = _to_valid_iso(date_match.group(1), date_match.group(2), date_match.group(3))
        title_part = filename[: date_match.start()]
    elif filename.lower().endswith(".pdf"):
        title_part = filename[:-4]
    else:
        title_part = filename

    clean_title = clean_jkpsc_text(title_part.replace("_", " ")).strip(" .-_")
    if not clean_title:
        return None, iso_date

    if iso_date is None:
        iso_date = extract_iso_date(clean_title, filename)

    return clean_title, iso_date


def infer_jkpsc_category(title: str, default: NoticeCategory = "general") -> NoticeCategory:
    """Categorize JKPSC notice titles accurately across KAS, Assistant Professor, Medical & Dept exams."""
    t = title.lower()
    if (
        ("extension" in t and ("date" in t or "submission" in t or "application" in t))
        or "edit window" in t
    ):
        return "date_extension"
    if "waiting list" in t:
        return "waiting_list"
    if (
        "selection list" in t
        or "select list" in t
        or "provisional selection" in t
        or "final selection" in t
        or "recommendation" in t
    ) and "cancellation" not in t:
        return "selection_list"
    if "answer key" in t:
        return "answer_key"
    if "admit card" in t or "summon letter" in t:
        return "admit_card"
    if (
        "document verification" in t
        or "deficiency notice" in t
        or "deficiency of documents" in t
        or "deficiency" in t
    ):
        return "dv_notice"
    if "syllabus" in t or "syllabi" in t:
        return "syllabus"
    if (
        "declaration of result" in t
        or "result of" in t
        or t.startswith("result ")
        or "merit list" in t
        or "marks sheet" in t
    ):
        return "result"
    if (
        "interview schedule" in t
        or "interview notice" in t
        or "viva-voce" in t
        or "viva voce" in t
        or "date sheet" in t
        or "time table" in t
        or "postponement" in t
        or "reschedul" in t
        or "conduct of" in t
        or "written examination" in t
        or "written test" in t
    ):
        return "exam_update"
    if (
        "rejection of candidature" in t
        or "rejection notice" in t
        or "disposal of representation" in t
        or "consideration order" in t
        or "corrigendum" in t
    ):
        return "general"
    if (
        "advertisement" in t
        or "online applications are invited" in t
        or ("notification no" in t and "filling up" in t)
    ):
        return "advertisement"
    return infer_category(title, default=default)


def _probe_nid_head(http: httpx.Client, nid: int, source_id: str, site_key: str) -> ScrapedNotice | None:
    """Send a lightweight HTTP HEAD to `Downloader1.ashx?nid=<nid>&type=n` (0-byte PDF transfer)."""
    url = canonical_jkpsc_downloader_url(nid, "n")
    for attempt in range(3):
        try:
            resp = http.head(url)
            if resp.status_code != 200:
                return None
            cl_raw = (resp.headers.get("Content-Length") or "0").strip()
            content_len = int(cl_raw) if cl_raw.isdigit() else 0
            cd = resp.headers.get("Content-Disposition") or ""
            if content_len <= 0 or not cd:
                return None
            title, iso_date = parse_jkpsc_content_disposition(cd)
            if not title:
                return None
            return ScrapedNotice(
                id=make_notice_id(url),
                site_key=site_key,
                source_id=source_id,
                official_url=url,
                raw_title=title,
                hint_category=infer_jkpsc_category(title),
                hint_date=iso_date,
            )
        except httpx.HTTPError:
            if attempt == 2:
                return None
    return None


def _sort_jkpsc_notices(items: list[ScrapedNotice]) -> list[ScrapedNotice]:
    """Order JKPSC notices newest-first using monotonic `nid` order + date placement for direct PDFs."""
    dated_nids: list[tuple[str, int]] = [
        (it.hint_date, nid)
        for it in items
        if it.hint_date and (nid := extract_jkpsc_nid(it.official_url)) is not None
    ]
    max_nid = max((extract_jkpsc_nid(it.official_url) or 0 for it in items), default=0)

    def sort_key(it: ScrapedNotice) -> tuple[float, str]:
        nid = extract_jkpsc_nid(it.official_url)
        if nid is not None:
            return (float(nid), it.hint_date or "")
        # Direct non-nid PDF: place alongside nids of the same/older date so chronological order holds
        if it.hint_date and dated_nids:
            matching = [n for d, n in dated_nids if d <= it.hint_date]
            if matching:
                return (float(max(matching)) + 0.5, it.hint_date)
            return (float(min(n for _, n in dated_nids)) - 0.5, it.hint_date)
        return (float(max_nid) + 0.5, it.hint_date or "")

    return sorted(items, key=sort_key, reverse=True)


class JkpscHomepageAdapter(SourceAdapter):
    """Scraper for Jammu & Kashmir Public Service Commission (`https://jkpsc.nic.in/`).

    Combines live homepage parsing (`#whatsNew` + `#notification`, handling paired hidden date
    anchors and direct PDF links) with zero-download `HTTP HEAD` sequential `nid` discovery on
    `Downloader1.ashx?nid=<N>&type=n` to recover unlinked notices and historical archives.
    """

    source_id = "jkpsc_whatsnew"
    site_key = "jkpsc"
    url = JKPSC_BASE_URL
    max_scan_items = 200
    requires_indian_ip = True

    def parse(self, html: str) -> list[ScrapedNotice]:
        soup = BeautifulSoup(html, "html.parser")
        containers = [
            el for el in (soup.find(id="whatsNew"), soup.find(id="notification")) if el is not None
        ]
        if not containers:
            return []

        by_url: dict[str, ScrapedNotice] = {}
        ordered_urls: list[str] = []
        last_item_url: str | None = None

        for container in containers:
            last_item_url = None
            for anchor in container.find_all("a"):
                raw_href = (anchor.get("href") or "").strip()
                text = clean_jkpsc_text(anchor.get_text(" ", strip=True))

                # Paired hidden `<a href="" visible="false">DD/MM/YYYY Title...</a>` supplies the date
                # for the immediately preceding visible notice anchor in `#whatsNew` / `#notification`.
                if not raw_href:
                    if text and last_item_url and last_item_url in by_url:
                        m_date = _LEADING_SLASH_DATE_RE.match(text)
                        if m_date:
                            iso = _to_valid_iso(m_date.group(1), m_date.group(2), m_date.group(3))
                            prev = by_url[last_item_url]
                            if iso and prev.hint_date is None:
                                by_url[last_item_url] = replace(prev, hint_date=iso)
                    continue

                canonical_url = normalize_jkpsc_href(self.url, raw_href)
                if not canonical_url or not text:
                    continue

                hint_date: str | None = None
                m_lead = _LEADING_SLASH_DATE_RE.match(text)
                if m_lead:
                    hint_date = _to_valid_iso(m_lead.group(1), m_lead.group(2), m_lead.group(3))
                    stripped = m_lead.group(4).strip(" -–—:")
                    if stripped:
                        text = stripped

                if hint_date is None:
                    hint_date = extract_iso_date(text, canonical_url)

                notice = ScrapedNotice(
                    id=make_notice_id(canonical_url),
                    site_key=self.site_key,
                    source_id=self.source_id,
                    official_url=canonical_url,
                    raw_title=text,
                    hint_category=infer_jkpsc_category(text),
                    hint_date=hint_date,
                )

                if canonical_url not in by_url:
                    by_url[canonical_url] = notice
                    ordered_urls.append(canonical_url)
                else:
                    existing = by_url[canonical_url]
                    better_date = existing.hint_date or notice.hint_date
                    better_title = (
                        notice.raw_title
                        if len(notice.raw_title) > len(existing.raw_title)
                        else existing.raw_title
                    )
                    by_url[canonical_url] = replace(
                        existing,
                        raw_title=better_title,
                        hint_category=infer_jkpsc_category(better_title),
                        hint_date=better_date,
                    )

                last_item_url = canonical_url

        items = _sort_jkpsc_notices([by_url[u] for u in ordered_urls])
        return items[: self.max_scan_items]

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        by_id: dict[str, ScrapedNotice] = {it.id: it for it in parsed_items}
        homepage_nids = [
            nid
            for it in parsed_items
            if (nid := extract_jkpsc_nid(it.official_url)) is not None
        ]
        if not homepage_nids:
            return parsed_items

        max_homepage_nid = max(homepage_nids)
        highest_nid = max_homepage_nid

        # 1. Forward lookahead: catch newly uploaded Downloader1.ashx notices even before homepage HTML updates
        consecutive_misses = 0
        for candidate_nid in range(max_homepage_nid + 1, max_homepage_nid + FORWARD_LOOKAHEAD_CAP + 1):
            cand_url = canonical_jkpsc_downloader_url(candidate_nid, "n")
            cand_id = make_notice_id(cand_url)
            if cand_id in known_ids or cand_id in by_id:
                highest_nid = max(highest_nid, candidate_nid)
                consecutive_misses = 0
                continue
            probed = _probe_nid_head(http, candidate_nid, self.source_id, self.site_key)
            if probed is not None:
                by_id[probed.id] = probed
                highest_nid = max(highest_nid, candidate_nid)
                consecutive_misses = 0
            else:
                consecutive_misses += 1
                if consecutive_misses >= FORWARD_MISS_STOP:
                    break

        # 2. Enrich any new homepage nid items missing an HTML date (or truncated title) via fast HEAD
        undated_new_nids = [
            nid
            for it in parsed_items
            if it.id not in known_ids
            and it.hint_date is None
            and (nid := extract_jkpsc_nid(it.official_url)) is not None
        ]
        if undated_new_nids:
            with ThreadPoolExecutor(max_workers=min(BACKFILL_WORKERS, len(undated_new_nids))) as pool:
                futs = {
                    pool.submit(_probe_nid_head, http, nid, self.source_id, self.site_key): nid
                    for nid in undated_new_nids
                }
                for fut in as_completed(futs):
                    enriched = fut.result()
                    if enriched is None:
                        continue
                    prev = by_id.get(enriched.id)
                    if prev is None:
                        by_id[enriched.id] = enriched
                    else:
                        best_title = (
                            enriched.raw_title
                            if len(enriched.raw_title) >= len(prev.raw_title)
                            else prev.raw_title
                        )
                        by_id[enriched.id] = replace(
                            prev,
                            raw_title=best_title,
                            hint_category=infer_jkpsc_category(best_title),
                            hint_date=enriched.hint_date or prev.hint_date,
                        )

        # 3. Downward sequential scan:
        #    - Daily syncs: check recent gap window (`highest_nid - DAILY_GAP_WINDOW .. highest_nid`)
        #      for unlinked notices not yet in `known_ids` (e.g. `nid=18056`).
        #    - Backfill / initial seed (`backfill_sequential=True` or empty `known_ids`): walk downward
        #      in parallel chunks until notices fall older than `since_date`.
        do_deep_backfill = backfill_sequential
        lower_nid_bound = (
            MIN_BACKFILL_NID_FLOOR
            if do_deep_backfill
            else max(MIN_BACKFILL_NID_FLOOR, highest_nid - DAILY_GAP_WINDOW)
        )

        older_streak = 0
        cursor = highest_nid
        while cursor >= lower_nid_bound:
            chunk_end = max(lower_nid_bound, cursor - BACKFILL_CHUNK_SIZE + 1)
            to_probe: list[int] = []
            for nid in range(cursor, chunk_end - 1, -1):
                cand_id = make_notice_id(canonical_jkpsc_downloader_url(nid, "n"))
                if cand_id in known_ids or cand_id in by_id:
                    continue
                to_probe.append(nid)

            probed_by_nid: dict[int, ScrapedNotice] = {}
            if to_probe:
                workers = min(BACKFILL_WORKERS, len(to_probe))
                with ThreadPoolExecutor(max_workers=workers) as pool:
                    futs = {
                        pool.submit(_probe_nid_head, http, nid, self.source_id, self.site_key): nid
                        for nid in to_probe
                    }
                    for fut in as_completed(futs):
                        nid = futs[fut]
                        res = fut.result()
                        if res is not None:
                            probed_by_nid[nid] = res

            stop_scan = False
            for nid in range(cursor, chunk_end - 1, -1):
                item = probed_by_nid.get(nid)
                if item is None:
                    continue
                if since_date and item.hint_date and item.hint_date < since_date:
                    older_streak += 1
                    if older_streak >= 12:
                        stop_scan = True
                        break
                    continue
                older_streak = 0
                by_id[item.id] = item

            if stop_scan:
                break
            cursor = chunk_end - 1

        return _sort_jkpsc_notices(list(by_id.values()))
