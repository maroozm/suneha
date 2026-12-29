from __future__ import annotations

import logging
import os
import re
import tempfile
import time
from collections.abc import Iterable
from typing import Any

from google import genai
from google.genai import types

from suneha_scraper.models import NoticeSummary, PdfInspection, ScrapedNotice
from suneha_scraper.pdf_utils import trim_pdf_pages

logger = logging.getLogger(__name__)

INLINE_PDF_LIMIT_BYTES = 18 * 1024 * 1024  # 18 MB inline; larger uses Gemini Files API

# Static safety net used only if client.models.list() fails or returns no matches.
FALLBACK_FLASH_MODELS: tuple[str, ...] = (
    "gemini-flash-lite-latest",
    "gemini-flash-latest",
    "gemini-3.5-flash-lite",
)

# Specialized/non-document Gemini variants to exclude during auto-discovery.
_EXCLUDED_MODEL_TOKENS: tuple[str, ...] = (
    "tts",
    "image",
    "audio",
    "live",
    "embedding",
    "robotics",
    "computer-use",
    "customtools",
    "deep-research",
    "veo",
    "imagen",
    "learnlm",
    "thinking",
    "2.0-flash-exp",
)

_VERSION_RE = re.compile(r"^gemini-(\d+)(?:\.(\d+))?(?:\.(\d+))?-", re.IGNORECASE)

# Categories whose annexures typically contain candidate personal data (names, parentage,
# roll numbers, categories, marks). Only their cover pages are sent to Gemini.
PII_SENSITIVE_CATEGORIES: frozenset[str] = frozenset(
    {"selection_list", "waiting_list", "dv_notice", "result"}
)
PII_COVER_PAGE_LIMIT = 3

MAX_FAILOVER_ATTEMPTS = 4

SYSTEM_PROMPT = """You extract structured, accurate metadata from official Indian/J&K government recruitment & exam PDFs (such as JKSSB advertisements, selection lists, exam postponements, DV notices, answer keys, and date extensions).

Rules:
1. Be strictly factual. NEVER invent dates, post counts, fees, or qualifications not stated in the document. If a field is not present, return null (or empty list).
2. Read the PDF visually if scanned — fix obvious OCR artifacts (e.g., handwritten dates or mangled '@' in emails), while staying 100% faithful to the actual document.
3. All dates (`issued_date`, `apply_start_date`, `apply_end_date`, `event_date`) MUST be in strict `YYYY-MM-DD` format or null. Use `event_date` only for a scheduled exam start date, Document Verification (DV) start date, or key event date (never copy `issued_date` or `apply_end_date` into it).
4. Keep `notification_title` under 65 characters and immediately informative (e.g. "JKSSB Advt 17/2026: 187 Police Constable Posts" or "JKSSB Final Selection List: 292 JE Electrical").
5. Keep `one_line_summary` under 180 characters, packing the highest-value facts for a student's phone notification (posts, dept/qualification, key deadline or action).
6. For `highlights`, provide 3 to 6 concise, scannable bullet strings.
"""


def _strip_model_prefix(name: str) -> str:
    return name.removeprefix("models/").strip()


def rank_gemini_flash_models(raw_models: Iterable[Any]) -> list[str]:
    """Filter and rank discovered Gemini API models for free-tier multimodal PDF extraction.

    Preference order (highest first):
    1. Versioned stable Flash-Lite / Flash models, newest semantic version first.
    2. Versioned preview/experimental Flash-Lite / Flash models, newest version first.
    3. Evergreen aliases (`gemini-flash-lite-latest`, `gemini-flash-latest`).
    """
    scored: list[tuple[tuple[int, int, int, int, int, int, int], str]] = []
    seen: set[str] = set()

    for m in raw_models:
        raw_name = getattr(m, "name", None)
        if not isinstance(raw_name, str) or not raw_name.strip():
            continue

        actions = getattr(m, "supported_actions", None)
        if actions is not None and "generateContent" not in actions:
            continue

        model_id = _strip_model_prefix(raw_name)
        lower = model_id.lower()

        if not lower.startswith("gemini-") or "flash" not in lower:
            continue
        if any(tok in lower for tok in _EXCLUDED_MODEL_TOKENS):
            continue
        if model_id in seen:
            continue
        seen.add(model_id)

        is_lite = 1 if "lite" in lower else 0
        is_preview = 1 if ("preview" in lower or "exp" in lower) else 0
        is_dated_snapshot = 1 if re.search(r"-\d{2}-\d{4}$|-\d{3}$", lower) else 0

        ver_match = _VERSION_RE.match(lower)
        if ver_match:
            major = int(ver_match.group(1))
            minor = int(ver_match.group(2) or 0)
            patch = int(ver_match.group(3) or 0)
            # Prefer newest major version, stable over preview, flash-lite over standard flash
            # (faster & higher free-tier quota on multi-page PDFs), then newer minor/patch.
            score = (
                1,
                major,
                1 - is_preview,
                is_lite,
                minor,
                patch,
                1 - is_dated_snapshot,
            )
        elif lower in ("gemini-flash-lite-latest", "gemini-flash-latest"):
            # Evergreen aliases sit as reliable fallbacks after concrete versioned models.
            score = (0, 0, 1, is_lite, 0, 0, 1)
        else:
            score = (0, 0, 0, is_lite, 0, 0, 0)

        scored.append((score, model_id))

    scored.sort(key=lambda pair: (pair[0], pair[1]), reverse=True)
    return [model_id for _, model_id in scored]


def _is_model_failover_error(exc: Exception) -> bool:
    """Return True if an exception indicates a retired/unavailable/rate-limited model."""
    msg = str(exc).lower()
    if any(
        tok in msg
        for tok in ("api_key_invalid", "invalid api key", "permission_denied", "401", "403")
    ):
        return False
    return any(
        tok in msg
        for tok in (
            "404",
            "not_found",
            "no longer available",
            "deprecated",
            "not supported",
            "429",
            "resource_exhausted",
            "quota",
            "503",
            "504",
            "overloaded",
            "timeout",
            "timed out",
            "deadline_exceeded",
        )
    )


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
        model: str = "auto",
        call_delay_seconds: float = 4.0,
        request_timeout_ms: int = 60_000,
    ) -> None:
        self._client = genai.Client(
            api_key=api_key,
            http_options=types.HttpOptions(timeout=request_timeout_ms),
        )
        self.requested_model = model.strip() if model and model.strip() else "auto"
        self.call_delay_seconds = max(0.0, call_delay_seconds)
        self._last_call_monotonic: float | None = None
        self._candidate_models: list[str] | None = None
        self._retired_models: set[str] = set()
        self.last_used_model: str | None = None

    @property
    def model(self) -> str:
        """Return the last working model, or the configured setting if none used yet."""
        return self.last_used_model or self.requested_model

    def _discover_candidates(self) -> list[str]:
        """Build ordered candidate list once per run via client.models.list()."""
        if self._candidate_models is not None:
            return self._candidate_models

        candidates: list[str] = []
        if self.requested_model.lower() != "auto":
            candidates.append(_strip_model_prefix(self.requested_model))

        try:
            discovered = rank_gemini_flash_models(self._client.models.list())
            for m in discovered:
                if m not in candidates:
                    candidates.append(m)
            if discovered:
                logger.info(
                    "Auto-discovered Gemini Flash models (top 5): %s",
                    ", ".join(discovered[:5]),
                )
        except Exception as exc:
            logger.warning("Gemini model discovery via models.list() failed: %s", exc)

        for fallback in FALLBACK_FLASH_MODELS:
            if fallback not in candidates:
                candidates.append(fallback)

        self._candidate_models = candidates
        return candidates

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
        self.last_used_model = None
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

            candidates = [m for m in self._discover_candidates() if m not in self._retired_models]
            if not candidates:
                raise RuntimeError("No working Gemini Flash models available.")

            last_exc: Exception | None = None
            for attempt_idx, model_name in enumerate(candidates[:MAX_FAILOVER_ATTEMPTS]):
                if attempt_idx == 0:
                    self._wait_for_rate_limit()
                try:
                    response = self._client.models.generate_content(
                        model=model_name,
                        contents=contents,
                        config=types.GenerateContentConfig(
                            system_instruction=SYSTEM_PROMPT,
                            response_mime_type="application/json",
                            response_schema=NoticeSummary,
                            temperature=0.1,
                        ),
                    )
                    self._last_call_monotonic = time.monotonic()

                    if not response.text:
                        raise ValueError(f"Gemini model '{model_name}' returned an empty response")

                    summary = NoticeSummary.model_validate_json(response.text)
                    summary.notification_title = summary.notification_title.strip()[:80]
                    summary.one_line_summary = summary.one_line_summary.strip()[:220]
                    if not summary.issued_date and notice.hint_date:
                        summary.issued_date = notice.hint_date

                    self.last_used_model = model_name
                    # Promote the working model to the front for subsequent PDFs in this run
                    if self._candidate_models and self._candidate_models[0] != model_name:
                        self._candidate_models = [model_name] + [
                            m for m in self._candidate_models if m != model_name
                        ]
                    return summary, True
                except Exception as exc:
                    last_exc = exc
                    err_lower = str(exc).lower()
                    if any(
                        tok in err_lower
                        for tok in ("404", "not_found", "no longer available", "deprecated")
                    ):
                        self._retired_models.add(model_name)
                    if not _is_model_failover_error(exc):
                        raise
                    logger.warning(
                        "Gemini model '%s' failed (%s); failing over to next candidate...",
                        model_name,
                        exc,
                    )
                    if "429" in err_lower or "resource_exhausted" in err_lower:
                        self._last_call_monotonic = time.monotonic()
                        self._wait_for_rate_limit()

            assert last_exc is not None
            raise last_exc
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
