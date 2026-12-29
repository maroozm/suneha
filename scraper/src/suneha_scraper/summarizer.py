from __future__ import annotations

import logging
import os
import re
import tempfile
import time

from google import genai
from google.genai import types

from suneha_scraper.models import NoticeSummary, PdfInspection, ScrapedNotice
from suneha_scraper.pdf_utils import trim_pdf_pages

logger = logging.getLogger(__name__)

INLINE_PDF_LIMIT_BYTES = 18 * 1024 * 1024  # 18 MB inline; larger uses Gemini Files API

# Categories whose annexures typically contain candidate personal data (names, parentage,
# roll numbers, categories, marks). Only their cover pages are sent to Gemini.
PII_SENSITIVE_CATEGORIES: frozenset[str] = frozenset(
    {"selection_list", "waiting_list", "dv_notice", "result"}
)
PII_COVER_PAGE_LIMIT = 3

SYSTEM_PROMPT = """You extract structured, accurate metadata from official Indian/J&K government recruitment & exam PDFs (such as JKSSB advertisements, selection lists, exam postponements, DV notices, answer keys, and date extensions).

Rules:
1. Be strictly factual. NEVER invent dates, post counts, fees, or qualifications not stated in the document. If a field is not present, return null (or empty list).
2. Read the PDF visually if scanned — fix obvious OCR artifacts (e.g., handwritten dates or mangled '@' in emails), while staying 100% faithful to the actual document.
3. All dates (`issued_date`, `apply_start_date`, `apply_end_date`) MUST be in strict `YYYY-MM-DD` format or null.
4. Keep `notification_title` under 65 characters and immediately informative (e.g. "JKSSB Advt 17/2026: 187 Police Constable Posts" or "JKSSB Final Selection List: 292 JE Electrical").
5. Keep `one_line_summary` under 180 characters, packing the highest-value facts for a student's phone notification (posts, dept/qualification, key deadline or action).
6. For `highlights`, provide 3 to 6 concise, scannable bullet strings.
"""


def should_trim_for_privacy(notice: ScrapedNotice) -> bool:
    """Return True if the notice likely contains candidate roster tables."""
    return notice.hint_category in PII_SENSITIVE_CATEGORIES


def build_fallback_summary(
    notice: ScrapedNotice,
    pdf: PdfInspection | None = None,
) -> NoticeSummary:
    """Deterministic fallback when GEMINI_API_KEY is unset or Gemini fails."""
    clean_title = re.sub(r"\s+", " ", notice.raw_title).strip()
    advt_match = re.search(r"\b(\d{1,2}\s+of\s+20\d{2})\b", clean_title, re.IGNORECASE)
    advt_number = advt_match.group(1) if advt_match else None

    prefix = notice.site_key.upper()
    if len(clean_title) <= 56:
        notif_title = f"{prefix}: {clean_title}"
    else:
        notif_title = f"{prefix}: {clean_title[:52].rstrip()}..."

    one_liner = clean_title[:175] + ("..." if len(clean_title) > 175 else "")
    highlights = [f"Source: {prefix} official portal"]
    if notice.hint_date:
        highlights.append(f"Date: {notice.hint_date}")
    if pdf and pdf.page_count:
        highlights.append(f"PDF: {pdf.page_count} page(s)")

    return NoticeSummary(
        category=notice.hint_category,
        advt_number=advt_number,
        issued_date=notice.hint_date,
        notification_title=notif_title,
        one_line_summary=one_liner,
        detailed_summary=f"{clean_title}\n\nOpen the cached PDF for full official details.",
        highlights=highlights,
    )


class GeminiSummarizer:
    def __init__(
        self,
        api_key: str,
        model: str = "gemini-3.5-flash-lite",
        call_delay_seconds: float = 4.0,
    ) -> None:
        self._client = genai.Client(api_key=api_key)
        self.model = model
        self.call_delay_seconds = max(0.0, call_delay_seconds)
        self._last_call_monotonic: float | None = None

    def _wait_for_rate_limit(self) -> None:
        if self._last_call_monotonic is None or self.call_delay_seconds <= 0:
            return
        elapsed = time.monotonic() - self._last_call_monotonic
        remaining = self.call_delay_seconds - elapsed
        if remaining > 0:
            logger.debug("Pacing Gemini API call: sleeping %.2fs", remaining)
            time.sleep(remaining)

    def summarize(
        self,
        notice: ScrapedNotice,
        pdf: PdfInspection,
    ) -> tuple[NoticeSummary, bool]:
        """Returns (summary, ai_summarized_flag). Falls back cleanly on API error."""
        uploaded_file = None
        tmp_path: str | None = None
        try:
            pdf_bytes = pdf.data
            privacy_note = ""
            if should_trim_for_privacy(notice):
                # Fail closed: if trimming raises on a malformed PDF, never send full bytes.
                pdf_bytes, kept_pages, total_pages = trim_pdf_pages(
                    pdf.data,
                    max_pages=PII_COVER_PAGE_LIMIT,
                )
                if kept_pages < total_pages:
                    logger.info(
                        "Trimmed %s PDF (%s) from %d to %d cover pages for privacy",
                        notice.hint_category,
                        notice.id,
                        total_pages,
                        kept_pages,
                    )
                    privacy_note = (
                        f"\nNote: Only the first {kept_pages} cover page(s) of this "
                        f"{total_pages}-page document are attached; candidate roster tables "
                        "were intentionally omitted for privacy."
                    )

            user_prompt = (
                f"Portal: {notice.site_key.upper()}\n"
                f"Raw website link text: {notice.raw_title}\n"
                f"Official URL: {notice.official_url}\n"
                f"Hint category: {notice.hint_category}\n"
                f"Hint date: {notice.hint_date or 'unknown'}"
                f"{privacy_note}\n\n"
                "Analyze the attached official PDF and return the structured JSON summary."
            )

            self._wait_for_rate_limit()
            try:
                if len(pdf_bytes) <= INLINE_PDF_LIMIT_BYTES:
                    pdf_part = types.Part.from_bytes(
                        data=pdf_bytes,
                        mime_type="application/pdf",
                    )
                    contents: list[object] = [pdf_part, user_prompt]
                else:
                    with tempfile.NamedTemporaryFile(suffix=".pdf", delete=False) as tmp:
                        tmp.write(pdf_bytes)
                        tmp_path = tmp.name
                    uploaded_file = self._client.files.upload(file=tmp_path)
                    contents = [uploaded_file, user_prompt]

                response = self._client.models.generate_content(
                    model=self.model,
                    contents=contents,
                    config=types.GenerateContentConfig(
                        system_instruction=SYSTEM_PROMPT,
                        response_mime_type="application/json",
                        response_schema=NoticeSummary,
                        temperature=0.1,
                    ),
                )
            finally:
                self._last_call_monotonic = time.monotonic()

            if not response.text:
                raise ValueError("Gemini returned an empty response")

            summary = NoticeSummary.model_validate_json(response.text)
            # Enforce notification length budgets defensively
            summary.notification_title = summary.notification_title.strip()[:80]
            summary.one_line_summary = summary.one_line_summary.strip()[:220]
            if not summary.issued_date and notice.hint_date:
                summary.issued_date = notice.hint_date
            return summary, True
        except Exception as exc:
            logger.error("Gemini summarization failed for %s: %s", notice.official_url, exc)
            return build_fallback_summary(notice, pdf), False
        finally:
            if uploaded_file is not None and getattr(uploaded_file, "name", None):
                try:
                    self._client.files.delete(name=uploaded_file.name)
                except Exception:
                    pass
            if tmp_path and os.path.exists(tmp_path):
                try:
                    os.unlink(tmp_path)
                except OSError:
                    pass
