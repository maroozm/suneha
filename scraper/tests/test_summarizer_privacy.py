from __future__ import annotations

import io
from types import SimpleNamespace
from unittest.mock import MagicMock

import pytest
from pypdf import PdfReader, PdfWriter

from suneha_scraper.config import ScraperConfig
from suneha_scraper.models import NoticeCategory, NoticeSummary, PdfInspection, ScrapedNotice
from suneha_scraper.pdf_utils import inspect_pdf, trim_pdf_pages
from suneha_scraper.summarizer import (
    PII_COVER_PAGE_LIMIT,
    PII_SENSITIVE_CATEGORIES,
    GeminiSummarizer,
)


def _make_pdf_bytes(num_pages: int) -> bytes:
    writer = PdfWriter()
    for _ in range(num_pages):
        writer.add_blank_page(width=595, height=842)
    buf = io.BytesIO()
    writer.write(buf)
    return buf.getvalue()


def _make_notice(category: NoticeCategory) -> ScrapedNotice:
    return ScrapedNotice(
        id="abcd1234ef567890",
        site_key="jkssb",
        source_id="jkssb_whatsnew",
        official_url=f"https://jkssb.nic.in/Pdf/sample_{category}_28122026.pdf",
        raw_title=f"Sample {category} notice",
        hint_category=category,
        hint_date="2026-12-28",
    )


def _mock_summarizer(
    monkeypatch: pytest.MonkeyPatch,
    category: NoticeCategory,
    call_delay_seconds: float = 0.0,
) -> tuple[GeminiSummarizer, MagicMock]:
    fake_summary = NoticeSummary(
        category=category,
        advt_number="06 of 2020",
        issued_date="2026-12-28",
        notification_title="JKSSB Sample Notice",
        one_line_summary="Concise AI summary of notice.",
        detailed_summary="Detailed summary text.",
        highlights=["Point 1", "Point 2"],
    )
    fake_response = SimpleNamespace(text=fake_summary.model_dump_json())
    generate_mock = MagicMock(return_value=fake_response)
    fake_client = SimpleNamespace(
        models=SimpleNamespace(generate_content=generate_mock),
        files=SimpleNamespace(upload=MagicMock(), delete=MagicMock()),
    )
    monkeypatch.setattr("suneha_scraper.summarizer.genai.Client", lambda api_key: fake_client)
    return (
        GeminiSummarizer(
            api_key="test-key",
            model="gemini-3.5-flash-lite",
            call_delay_seconds=call_delay_seconds,
        ),
        generate_mock,
    )


def test_trim_pdf_pages_trims_multipage_and_preserves_short() -> None:
    six_page_pdf = _make_pdf_bytes(6)
    trimmed, kept, total = trim_pdf_pages(six_page_pdf, max_pages=3)
    assert (kept, total) == (3, 6)
    assert len(PdfReader(io.BytesIO(trimmed)).pages) == 3
    # Original buffer remains intact (6 pages)
    assert len(PdfReader(io.BytesIO(six_page_pdf)).pages) == 6

    two_page_pdf = _make_pdf_bytes(2)
    same, kept2, total2 = trim_pdf_pages(two_page_pdf, max_pages=3)
    assert (kept2, total2) == (2, 2)
    assert same is two_page_pdf


@pytest.mark.parametrize("category", sorted(PII_SENSITIVE_CATEGORIES))
def test_pii_sensitive_notices_are_trimmed_to_3_pages_before_gemini(
    monkeypatch: pytest.MonkeyPatch,
    category: NoticeCategory,
) -> None:
    full_pdf_bytes = _make_pdf_bytes(6)
    pdf_info = inspect_pdf(full_pdf_bytes)
    original_sha = pdf_info.sha256

    summarizer, generate_mock = _mock_summarizer(monkeypatch, category)
    summary, used_ai = summarizer.summarize(_make_notice(category), pdf_info)

    assert used_ai is True
    assert summary.category == category
    assert generate_mock.call_count == 1

    sent_contents = generate_mock.call_args.kwargs["contents"]
    pdf_part, prompt_text = sent_contents[0], sent_contents[1]
    sent_pdf_bytes = pdf_part.inline_data.data
    assert len(PdfReader(io.BytesIO(sent_pdf_bytes)).pages) == PII_COVER_PAGE_LIMIT
    assert "candidate roster tables were intentionally omitted for privacy" in prompt_text

    # Original PdfInspection bytes remain full and unmodified for R2 upload
    assert pdf_info.data == full_pdf_bytes
    assert pdf_info.sha256 == original_sha
    assert len(PdfReader(io.BytesIO(pdf_info.data)).pages) == 6


def test_regular_advertisement_is_sent_untrimmed_to_gemini(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    full_pdf_bytes = _make_pdf_bytes(6)
    pdf_info = inspect_pdf(full_pdf_bytes)

    summarizer, generate_mock = _mock_summarizer(monkeypatch, "advertisement")
    summary, used_ai = summarizer.summarize(_make_notice("advertisement"), pdf_info)

    assert used_ai is True
    assert summary.category == "advertisement"
    sent_contents = generate_mock.call_args.kwargs["contents"]
    pdf_part, prompt_text = sent_contents[0], sent_contents[1]
    assert len(PdfReader(io.BytesIO(pdf_part.inline_data.data)).pages) == 6
    assert "omitted for privacy" not in prompt_text


def test_corrupt_selection_list_fails_closed_without_calling_gemini(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    corrupt_pdf = PdfInspection(
        data=b"%PDF-1.7\ncorrupt-payload-with-pii",
        sha256="deadbeef",
        size_bytes=32,
        page_count=0,
        is_scanned=True,
        extracted_text="",
    )
    summarizer, generate_mock = _mock_summarizer(monkeypatch, "selection_list")
    summary, used_ai = summarizer.summarize(_make_notice("selection_list"), corrupt_pdf)

    assert used_ai is False
    assert generate_mock.call_count == 0
    assert summary.category == "selection_list"


def test_gemini_call_delay_config_and_pacing(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("GEMINI_CALL_DELAY_SECONDS", raising=False)
    assert ScraperConfig.from_env().gemini_call_delay_seconds == 4.0

    monkeypatch.setenv("GEMINI_CALL_DELAY_SECONDS", "2.5")
    assert ScraperConfig.from_env().gemini_call_delay_seconds == 2.5

    sleep_calls: list[float] = []
    monkeypatch.setattr("suneha_scraper.summarizer.time.sleep", sleep_calls.append)
    # Simulate consecutive calls happening 1.0s apart when delay is 4.0s
    clock = iter([100.0, 101.0, 105.0])
    monkeypatch.setattr("suneha_scraper.summarizer.time.monotonic", lambda: next(clock))

    pdf_info = inspect_pdf(_make_pdf_bytes(2))
    summarizer, _ = _mock_summarizer(monkeypatch, "advertisement", call_delay_seconds=4.0)

    # First call: no sleep
    summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert sleep_calls == []

    # Second call 1.0s later: sleeps remaining 3.0s
    summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert sleep_calls == [pytest.approx(3.0)]
