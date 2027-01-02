from __future__ import annotations

from typing import Any

import httpx
import pytest

from suneha_scraper import main as scraper_main
from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.api_client import KnownNoticeState, SourceSyncState, SunehaApiClient
from suneha_scraper.config import ScraperConfig
from suneha_scraper.http_client import PageFetchResult, PdfDownloadResult
from suneha_scraper.models import PdfInspection, ScrapedNotice


class _DummyAdapter(SourceAdapter):
    site_key = "ju"
    source_id = "ju_test_feed"
    url = "https://www.jammuuniversity.ac.in/test"

    def __init__(self, notices: list[ScrapedNotice]) -> None:
        self._notices = notices

    def parse(self, html: str) -> list[ScrapedNotice]:
        return list(self._notices)


class _FakeApiClient:
    def __init__(self, state: SourceSyncState) -> None:
        self._state = state
        self.upserted: list[dict[str, Any]] = []
        self.sync_statuses: list[dict[str, Any]] = []

    def close(self) -> None:
        pass

    def get_source_state(self, source_id: str) -> SourceSyncState:
        assert source_id == self._state.source_id
        return self._state

    def upload_pdf(
        self, r2_key: str, pdf_bytes: bytes, sha256: str, official_url: str
    ) -> None:
        pass

    def upsert_notice(self, **kwargs: Any) -> None:
        self.upserted.append(kwargs)

    def record_sync_status(self, **kwargs: Any) -> None:
        self.sync_statuses.append(kwargs)


def _test_config() -> ScraperConfig:
    return ScraperConfig(
        api_url="https://example.workers.dev",
        ingest_key="test-key",
        gemini_api_key=None,
        gemini_model="gemini-2.5-flash",
        fcm_service_account_json=None,
        india_http_proxy=None,
        india_relay_url=None,
        india_relay_key=None,
        max_new_per_run=10,
        max_pdf_bytes=10 * 1024 * 1024,
        http_timeout_seconds=10.0,
        request_delay_seconds=0.0,
        gemini_call_delay_seconds=0.0,
        min_notice_date="2025-12-01",
        pdf_cache_after_date="2026-12-29",
        pdf_retention_days=14,
        notice_audit_days=15,
    )


def test_api_client_parses_source_enabled_flag() -> None:
    payloads = [
        {"source": {"id": "ju_coe_exams", "site_key": "ju", "enabled": 0}, "known_notices": []},
        {"source": {"id": "ju_announcements", "site_key": "ju", "enabled": 1}, "known_notices": []},
        {"source": {"id": "legacy_src", "site_key": "jkssb"}, "known_notices": []},
    ]
    idx = 0

    def handler(request: httpx.Request) -> httpx.Response:
        nonlocal idx
        resp = httpx.Response(200, json=payloads[idx])
        idx += 1
        return resp

    client = SunehaApiClient("https://example.workers.dev", "secret")
    client._client.close()
    client._client = httpx.Client(
        base_url="https://example.workers.dev",
        transport=httpx.MockTransport(handler),
    )
    try:
        assert client.get_source_state("ju_coe_exams").enabled is False
        assert client.get_source_state("ju_announcements").enabled is True
        assert client.get_source_state("legacy_src").enabled is True
    finally:
        client.close()


def test_run_sync_skips_disabled_source_in_scheduled_mode_but_allows_explicit_source(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    notice = ScrapedNotice(
        id="n-1",
        site_key="ju",
        source_id="ju_test_feed",
        official_url="https://www.jammuuniversity.ac.in/test.pdf",
        raw_title="Test Notice",
        hint_category="general",
        hint_date="2027-01-01",
    )
    adapter = _DummyAdapter([notice])
    state = SourceSyncState(
        source_id="ju_test_feed",
        site_key="ju",
        last_modified_header=None,
        last_etag=None,
        known_by_id={},
        enabled=False,
    )
    fake_api = _FakeApiClient(state)
    fetch_calls = 0

    def fake_fetch_page(*args: Any, **kwargs: Any) -> PageFetchResult:
        nonlocal fetch_calls
        fetch_calls += 1
        return PageFetchResult(
            not_modified=True,
            html=None,
            last_modified=None,
            etag=None,
            content_length=None,
        )

    monkeypatch.setattr(scraper_main, "get_adapters", lambda _ids: [adapter])
    monkeypatch.setattr(scraper_main, "SunehaApiClient", lambda *a, **kw: fake_api)
    monkeypatch.setattr(scraper_main, "fetch_page", fake_fetch_page)

    # Scheduled all-source mode (source_ids=None): disabled source is skipped cleanly
    rc = scraper_main.run_sync(
        _test_config(),
        source_ids=None,
        seed=True,
        limit=5,
        force=False,
        send_notifications=False,
    )
    assert rc == 0
    assert fetch_calls == 0
    assert fake_api.sync_statuses == []

    # Explicit --source mode: disabled source still executes when manually requested
    rc_explicit = scraper_main.run_sync(
        _test_config(),
        source_ids=["ju_test_feed"],
        seed=True,
        limit=5,
        force=False,
        send_notifications=False,
    )
    assert rc_explicit == 0
    assert fetch_calls == 1
    assert len(fake_api.sync_statuses) == 1


def test_run_sync_does_not_treat_null_pdf_last_modified_as_overwrite(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    notice_no_baseline = ScrapedNotice(
        id="n-backfilled",
        site_key="ju",
        source_id="ju_test_feed",
        official_url="https://www.jammuuniversity.ac.in/old.pdf",
        raw_title="Old Backfilled Notice",
        hint_category="general",
        hint_date=None,
    )
    notice_overwritten = ScrapedNotice(
        id="n-overwritten",
        site_key="ju",
        source_id="ju_test_feed",
        official_url="https://www.jammuuniversity.ac.in/corrigendum.pdf",
        raw_title="Active Notice Updated In Place",
        hint_category="general",
        hint_date=None,
    )
    adapter = _DummyAdapter([notice_no_baseline, notice_overwritten])
    state = SourceSyncState(
        source_id="ju_test_feed",
        site_key="ju",
        last_modified_header=None,
        last_etag=None,
        known_by_id={
            "n-backfilled": KnownNoticeState(
                id="n-backfilled",
                official_url=notice_no_baseline.official_url,
                has_cached_pdf=False,
                pdf_sha256=None,
                pdf_last_modified=None,
                notified_at="2026-08-10T12:00:00Z",
                ai_summarized=True,
            ),
            "n-overwritten": KnownNoticeState(
                id="n-overwritten",
                official_url=notice_overwritten.official_url,
                has_cached_pdf=True,
                pdf_sha256="old-sha",
                pdf_last_modified="Thu, 01 Jan 2027 10:00:00 GMT",
                notified_at="2027-01-01T10:05:00Z",
                ai_summarized=True,
            ),
        },
        enabled=True,
    )
    fake_api = _FakeApiClient(state)
    head_urls: list[str] = []
    downloaded_urls: list[str] = []

    monkeypatch.setattr(scraper_main, "get_adapters", lambda _ids: [adapter])
    monkeypatch.setattr(scraper_main, "SunehaApiClient", lambda *a, **kw: fake_api)
    monkeypatch.setattr(
        scraper_main,
        "fetch_page",
        lambda *a, **kw: PageFetchResult(
            not_modified=False,
            html="<html></html>",
            last_modified="Fri, 02 Jan 2027 03:00:00 GMT",
            etag='"12345"',
            content_length=13,
        ),
    )

    def fake_head_pdf_metadata(_http: Any, url: str) -> tuple[str | None, int | None]:
        head_urls.append(url)
        return ("Fri, 02 Jan 2027 03:05:00 GMT", 1024)

    def fake_download_pdf(_http: Any, url: str, max_bytes: int) -> PdfDownloadResult:
        downloaded_urls.append(url)
        return PdfDownloadResult(
            data=b"%PDF-1.4\n%%EOF",
            last_modified="Fri, 02 Jan 2027 03:05:00 GMT",
        )

    monkeypatch.setattr(scraper_main, "head_pdf_metadata", fake_head_pdf_metadata)
    monkeypatch.setattr(scraper_main, "download_pdf", fake_download_pdf)
    monkeypatch.setattr(
        scraper_main,
        "inspect_pdf",
        lambda data, last_modified=None: PdfInspection(
            data=data,
            sha256="new-sha",
            size_bytes=len(data),
            page_count=1,
            extracted_text="Updated notice body",
            is_scanned=False,
            last_modified=last_modified,
        ),
    )

    rc = scraper_main.run_sync(
        _test_config(),
        source_ids=["ju_test_feed"],
        seed=True,
        limit=5,
        force=False,
        send_notifications=False,
    )
    assert rc == 0
    # Backfilled/pruned notice with pdf_last_modified=None is NOT probed or downloaded
    assert head_urls == [notice_overwritten.official_url]
    assert downloaded_urls == [notice_overwritten.official_url]
    assert [entry["notice"].id for entry in fake_api.upserted] == ["n-overwritten"]
