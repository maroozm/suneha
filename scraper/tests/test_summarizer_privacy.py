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
    METADATA_BATCH_SYSTEM_PROMPT,
    PII_COVER_PAGE_LIMIT,
    PII_SENSITIVE_CATEGORIES,
    SYSTEM_PROMPT,
    BatchNoticeSummaryItem,
    BatchNoticeSummaryResponse,
    GeminiSummarizer,
    rank_gemini_flash_models,
    should_trim_for_privacy,
    strip_leading_site_prefix,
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


def _fake_model_entry(name: str, actions: list[str] | None = None) -> SimpleNamespace:
    return SimpleNamespace(
        name=name,
        supported_actions=["generateContent"] if actions is None else actions,
    )


def _mock_summarizer(
    monkeypatch: pytest.MonkeyPatch,
    category: NoticeCategory,
    model: str = "auto",
    call_delay_seconds: float = 0.0,
    listed_models: list[SimpleNamespace] | None = None,
    generate_side_effect: object | None = None,
) -> tuple[GeminiSummarizer, MagicMock, MagicMock]:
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
    if generate_side_effect is not None:
        generate_mock = MagicMock(side_effect=generate_side_effect)
    else:
        generate_mock = MagicMock(return_value=fake_response)

    models_list = (
        listed_models
        if listed_models is not None
        else [_fake_model_entry("models/gemini-3.5-flash-lite")]
    )
    list_mock = MagicMock(return_value=models_list)
    fake_client = SimpleNamespace(
        models=SimpleNamespace(generate_content=generate_mock, list=list_mock),
        files=SimpleNamespace(upload=MagicMock(), delete=MagicMock()),
    )
    monkeypatch.setattr(
        "suneha_scraper.summarizer.genai.Client", lambda api_key, **kwargs: fake_client
    )
    return (
        GeminiSummarizer(
            api_key="test-key",
            model=model,
            call_delay_seconds=call_delay_seconds,
        ),
        generate_mock,
        list_mock,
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

    summarizer, generate_mock, _ = _mock_summarizer(monkeypatch, category)
    summary, used_ai = summarizer.summarize(_make_notice(category), pdf_info)

    assert used_ai is True
    assert summarizer.last_used_model == "gemini-3.5-flash-lite"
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

    summarizer, generate_mock, _ = _mock_summarizer(monkeypatch, "advertisement")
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
    summarizer, generate_mock, _ = _mock_summarizer(monkeypatch, "selection_list")
    summary, used_ai = summarizer.summarize(_make_notice("selection_list"), corrupt_pdf)

    assert used_ai is False
    assert generate_mock.call_count == 0
    assert summary.category == "selection_list"


def test_gemini_call_delay_config_and_pacing(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("GEMINI_CALL_DELAY_SECONDS", raising=False)
    monkeypatch.delenv("GEMINI_MODEL", raising=False)
    cfg = ScraperConfig.from_env()
    assert cfg.gemini_call_delay_seconds == 4.0
    assert cfg.gemini_model == "auto"

    monkeypatch.setenv("GEMINI_CALL_DELAY_SECONDS", "2.5")
    assert ScraperConfig.from_env().gemini_call_delay_seconds == 2.5

    sleep_calls: list[float] = []
    monkeypatch.setattr("suneha_scraper.summarizer.time.sleep", sleep_calls.append)
    # Simulate consecutive calls happening 1.0s apart when delay is 4.0s
    clock = iter([100.0, 101.0, 105.0])
    monkeypatch.setattr("suneha_scraper.summarizer.time.monotonic", lambda: next(clock))

    pdf_info = inspect_pdf(_make_pdf_bytes(2))
    summarizer, _, _ = _mock_summarizer(monkeypatch, "advertisement", call_delay_seconds=4.0)

    # First call: no sleep
    summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert sleep_calls == []

    # Second call 1.0s later: sleeps remaining 3.0s
    summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert sleep_calls == [pytest.approx(3.0)]


def test_rank_gemini_flash_models_prefers_newest_stable_flash_lite() -> None:
    raw = [
        _fake_model_entry("models/gemini-3.5-pro"),
        _fake_model_entry("models/gemini-3.5-flash-tts"),
        _fake_model_entry("models/gemini-3.5-flash-image"),
        _fake_model_entry("models/gemini-embedding-001"),
        _fake_model_entry("models/gemini-2.5-flash", actions=["embedContent"]),
        _fake_model_entry("models/gemini-flash-latest"),
        _fake_model_entry("models/gemini-flash-lite-latest"),
        _fake_model_entry("models/gemini-3.0-flash"),
        _fake_model_entry("models/gemini-3.5-flash-preview-09-2026"),
        _fake_model_entry("models/gemini-3.6-flash"),
        _fake_model_entry("models/gemini-3.5-flash-lite"),
        _fake_model_entry("models/gemini-4.0-flash-lite"),
    ]
    ranked = rank_gemini_flash_models(raw)
    assert ranked == [
        "gemini-4.0-flash-lite",
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.0-flash",
        "gemini-3.5-flash-preview-09-2026",
        "gemini-flash-lite-latest",
        "gemini-flash-latest",
    ]


def test_auto_failover_skips_retired_404_model_and_pins_winner(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    fake_summary = NoticeSummary(
        category="advertisement",
        issued_date="2026-12-28",
        notification_title="JKSSB Advt 17/2026",
        one_line_summary="Summary text.",
        detailed_summary="Details.",
        highlights=["Point 1"],
    )
    ok_resp = SimpleNamespace(text=fake_summary.model_dump_json())

    calls: list[str] = []

    def fake_generate(model: str, **kwargs: object) -> SimpleNamespace:
        calls.append(model)
        if model == "gemini-4.0-flash-lite":
            raise RuntimeError("404 NOT_FOUND: model no longer available to new users")
        return ok_resp

    listed = [
        _fake_model_entry("models/gemini-4.0-flash-lite"),
        _fake_model_entry("models/gemini-3.5-flash-lite"),
        _fake_model_entry("models/gemini-flash-lite-latest"),
    ]
    summarizer, _, list_mock = _mock_summarizer(
        monkeypatch,
        "advertisement",
        model="auto",
        listed_models=listed,
        generate_side_effect=fake_generate,
    )
    pdf_info = inspect_pdf(_make_pdf_bytes(2))

    # First PDF: tries 4.0 (404 -> retired), fails over to 3.5-flash-lite and succeeds
    _, used_ai1 = summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert used_ai1 is True
    assert summarizer.last_used_model == "gemini-3.5-flash-lite"
    assert calls == ["gemini-4.0-flash-lite", "gemini-3.5-flash-lite"]
    assert list_mock.call_count == 1  # Discovery cached!

    # Second PDF: jumps straight to the winning model without re-hitting the 404 model
    _, used_ai2 = summarizer.summarize(_make_notice("advertisement"), pdf_info)
    assert used_ai2 is True
    assert calls == ["gemini-4.0-flash-lite", "gemini-3.5-flash-lite", "gemini-3.5-flash-lite"]
    assert list_mock.call_count == 1


def test_auth_error_does_not_failover_across_models(monkeypatch: pytest.MonkeyPatch) -> None:
    calls: list[str] = []

    def fake_generate(model: str, **kwargs: object) -> SimpleNamespace:
        calls.append(model)
        raise RuntimeError("403 PERMISSION_DENIED: API_KEY_INVALID")

    listed = [
        _fake_model_entry("models/gemini-3.5-flash-lite"),
        _fake_model_entry("models/gemini-3.5-flash"),
    ]
    summarizer, _, _ = _mock_summarizer(
        monkeypatch,
        "advertisement",
        model="auto",
        listed_models=listed,
        generate_side_effect=fake_generate,
    )
    _, used_ai = summarizer.summarize(
        _make_notice("advertisement"), inspect_pdf(_make_pdf_bytes(2))
    )
    assert used_ai is False
    assert calls == ["gemini-3.5-flash-lite"]


def test_event_date_roundtrips_through_summarizer_and_api_payload(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from suneha_scraper.api_client import SunehaApiClient
    from suneha_scraper.summarizer import build_fallback_summary

    notice = _make_notice("exam_update")
    assert build_fallback_summary(notice).event_date is None

    ai_summary = NoticeSummary(
        category="exam_update",
        issued_date="2026-12-28",
        event_date="2027-01-18",
        notification_title="JKSSB Exam Schedule: Junior Engineer",
        one_line_summary="Written exam scheduled on 18 Jan 2027.",
        detailed_summary="Exam starts on 18 Jan 2027.",
        highlights=["Exam date: 18 Jan 2027"],
    )
    fake_resp = SimpleNamespace(text=ai_summary.model_dump_json())
    fake_client = SimpleNamespace(
        models=SimpleNamespace(
            generate_content=MagicMock(return_value=fake_resp),
            list=MagicMock(return_value=[_fake_model_entry("models/gemini-3.5-flash-lite")]),
        ),
        files=SimpleNamespace(upload=MagicMock(), delete=MagicMock()),
    )
    monkeypatch.setattr(
        "suneha_scraper.summarizer.genai.Client", lambda api_key, **kwargs: fake_client
    )

    summarizer = GeminiSummarizer(api_key="test-key", call_delay_seconds=0.0)
    pdf_info = inspect_pdf(_make_pdf_bytes(2))
    parsed, used_ai = summarizer.summarize(notice, pdf_info)
    assert used_ai is True
    assert parsed.event_date == "2027-01-18"

    api_client = SunehaApiClient("https://example.workers.dev", "secret")
    captured: dict[str, object] = {}

    def fake_post(path: str, json: dict[str, object]) -> SimpleNamespace:
        captured["path"] = path
        captured["json"] = json
        return SimpleNamespace(raise_for_status=lambda: None)

    monkeypatch.setattr(api_client._client, "post", fake_post)
    try:
        api_client.upsert_notice(
            notice=notice,
            summary=parsed,
            pdf=pdf_info,
            r2_key="jkssb/2026/abcd1234ef567890.pdf",
            ai_summarized=True,
            ai_model="gemini-3.5-flash-lite",
        )
    finally:
        api_client.close()

    assert captured["path"] == "/internal/notices"
    payload = captured["json"]
    assert isinstance(payload, dict)
    assert payload["event_date"] == "2027-01-18"
    assert payload["notification_title"] == "Exam Schedule: Junior Engineer"


def test_strip_leading_site_prefix_and_prompt_rules(monkeypatch: pytest.MonkeyPatch) -> None:
    assert 'Do NOT start `notification_title` with the portal/board name' in SYSTEM_PROMPT
    assert (
        'Do NOT start `notification_title` with the portal/board name'
        in METADATA_BATCH_SYSTEM_PROMPT
    )

    assert (
        strip_leading_site_prefix("JKSSB: Advt 17/2026: 187 Constable Posts", "jkssb")
        == "Advt 17/2026: 187 Constable Posts"
    )
    assert (
        strip_leading_site_prefix("JKSSB - Final Selection List: JE Civil", "jkssb")
        == "Final Selection List: JE Civil"
    )
    assert (
        strip_leading_site_prefix("JKSSB Final Selection List: 292 JE Electrical", "jkssb")
        == "Final Selection List: 292 JE Electrical"
    )
    assert (
        strip_leading_site_prefix("jkpsc Combined Competitive Exam 2026", "jkpsc")
        == "Combined Competitive Exam 2026"
    )
    # Preserve natural grammar sentences where site_key is the subject of a lowercase verb
    assert (
        strip_leading_site_prefix("JKSSB has postponed the OMR exam", "jkssb")
        == "JKSSB has postponed the OMR exam"
    )
    assert (
        strip_leading_site_prefix("JKSSB postponed the Constable exam", "jkssb")
        == "JKSSB postponed the Constable exam"
    )

    # Also verify summarize_metadata_batch strips accidental portal prefixes
    notice = _make_notice("selection_list")
    batch_resp = BatchNoticeSummaryResponse(
        items=[
            BatchNoticeSummaryItem(
                notice_id=notice.id,
                category="selection_list",
                issued_date="2026-12-28",
                notification_title="JKSSB: Final Selection List: Stock Assistant",
                one_line_summary="Final selection list issued.",
                detailed_summary="Open the official portal PDF link for full details.",
                highlights=["Final list"],
            )
        ]
    )
    fake_client = SimpleNamespace(
        models=SimpleNamespace(
            generate_content=MagicMock(
                return_value=SimpleNamespace(text=batch_resp.model_dump_json())
            ),
            list=MagicMock(return_value=[_fake_model_entry("models/gemini-3.5-flash-lite")]),
        ),
        files=SimpleNamespace(upload=MagicMock(), delete=MagicMock()),
    )
    monkeypatch.setattr(
        "suneha_scraper.summarizer.genai.Client", lambda api_key, **kwargs: fake_client
    )
    summarizer = GeminiSummarizer(api_key="test-key", call_delay_seconds=0.0)
    results = summarizer.summarize_metadata_batch([notice])
    summary, used_model = results[notice.id]
    assert used_model == "gemini-3.5-flash-lite"
    assert summary.notification_title == "Final Selection List: Stock Assistant"


def test_strict_pii_rule_and_roster_order_cover_page_trimming(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    assert "STRICT PRIVACY / NO PERSONAL INFO RULE" in SYSTEM_PROMPT
    assert "STRICT PRIVACY / NO PERSONAL INFO RULE" in METADATA_BATCH_SYSTEM_PROMPT

    assert (
        strip_leading_site_prefix(
            "JKHED: Govt Order 475-JK(HE): Transfers of Assistant Professors", "jkhed"
        )
        == "Govt Order 475-JK(HE): Transfers of Assistant Professors"
    )
    assert (
        strip_leading_site_prefix(
            "JKSED - Govt Order 557-JK(Edu): Delegation of DDO Powers", "jksed"
        )
        == "Govt Order 557-JK(Edu): Delegation of DDO Powers"
    )

    transfer_order = ScrapedNotice(
        id="jkhed-transfer-475",
        site_key="jkhed",
        source_id="jkhed_orders",
        official_url="https://highereducation.jk.gov.in/pdf/475_JKHE_2026.pdf",
        raw_title="Transfers and Postings of Associate/Assistant Professors (English) Dated 21-12-2026",
        hint_category="general",
        hint_date="2026-12-21",
    )
    policy_order = ScrapedNotice(
        id="jksed-ddo-557",
        site_key="jksed",
        source_id="jksed_orders",
        official_url="https://schooleducation.jk.gov.in/pdf/Gorder26/Gorder557.pdf",
        raw_title="Government Order No.557-JK(Edu)of 2026: Delegation of Drawing and Disbursing Powers.",
        hint_category="general",
        hint_date="2026-12-31",
    )
    assert should_trim_for_privacy(transfer_order) is True
    assert should_trim_for_privacy(policy_order) is False

    # Multi-page general transfer order must be trimmed to 3 cover pages before calling Gemini
    six_page_pdf = inspect_pdf(_make_pdf_bytes(6))
    summarizer, generate_mock, _ = _mock_summarizer(monkeypatch, "general")
    summarizer.summarize(transfer_order, six_page_pdf)
    sent_pdf = generate_mock.call_args.kwargs["contents"][0].inline_data.data
    assert len(PdfReader(io.BytesIO(sent_pdf)).pages) == PII_COVER_PAGE_LIMIT
