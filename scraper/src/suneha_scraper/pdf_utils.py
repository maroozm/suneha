from __future__ import annotations

import hashlib
import io
import logging
import re

from pypdf import PdfReader, PdfWriter

from suneha_scraper.models import PdfInspection

logger = logging.getLogger(__name__)


def trim_pdf_pages(data: bytes, max_pages: int = 3) -> tuple[bytes, int, int]:
    """Return an in-memory PDF trimmed to at most `max_pages` opening pages.

    Returns `(trimmed_bytes, kept_pages, total_pages)` without mutating the original bytes.
    Raises if the PDF cannot be parsed so callers can fail closed on privacy-sensitive notices.
    """
    if max_pages < 1:
        raise ValueError("max_pages must be >= 1")

    reader = PdfReader(io.BytesIO(data))
    total_pages = len(reader.pages)
    if total_pages <= max_pages:
        return data, total_pages, total_pages

    writer = PdfWriter()
    for page in reader.pages[:max_pages]:
        writer.add_page(page)

    buf = io.BytesIO()
    writer.write(buf)
    return buf.getvalue(), max_pages, total_pages


def inspect_pdf(data: bytes, last_modified: str | None = None) -> PdfInspection:
    """Compute SHA-256, page count, scanned-PDF heuristic, and bounded fallback text."""
    sha256 = hashlib.sha256(data).hexdigest()
    size_bytes = len(data)

    page_count = 0
    is_scanned = False
    extracted_chunks: list[str] = []

    try:
        reader = PdfReader(io.BytesIO(data))
        page_count = len(reader.pages)

        # Sample up to first 8 pages + last 4 pages (covers header, dates, fees, and Annexure A)
        indices: list[int] = list(range(min(page_count, 8)))
        if page_count > 8:
            tail_start = max(8, page_count - 4)
            indices.extend(range(tail_start, page_count))

        image_pages = 0
        total_chars_sampled = 0
        for idx in indices:
            page = reader.pages[idx]
            text = (page.extract_text() or "").strip()
            total_chars_sampled += len(text)
            if text:
                extracted_chunks.append(f"--- Page {idx + 1} ---\n{text}")
            if idx < 3:
                try:
                    if len(page.images) > 0:
                        image_pages += 1
                except Exception:
                    pass

        # Heuristic: embedded images in the opening pages or very sparse text indicates a scan
        avg_chars = total_chars_sampled / max(len(indices), 1)
        if image_pages > 0 or avg_chars < 120:
            is_scanned = True
    except Exception as exc:
        logger.warning("pypdf inspection failed (will rely on multimodal Gemini): %s", exc)
        is_scanned = True

    combined_text = re.sub(r"\n{3,}", "\n\n", "\n\n".join(extracted_chunks))[:24000]
    return PdfInspection(
        data=data,
        sha256=sha256,
        size_bytes=size_bytes,
        page_count=page_count,
        is_scanned=is_scanned,
        extracted_text=combined_text,
        last_modified=last_modified,
    )
