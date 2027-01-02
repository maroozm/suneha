from __future__ import annotations

import httpx

from suneha_scraper.adapters import site_requires_indian_ip
from suneha_scraper.config import resolve_effective_pdf_cutoff
from suneha_scraper.http_client import probe_pdf_liveness


def test_resolve_effective_pdf_cutoff_combines_floor_and_rolling_window() -> None:
    # Before floor + 14 days, the static floor protects historical notices
    assert (
        resolve_effective_pdf_cutoff("2026-12-29", retention_days=14, today_iso="2027-01-05")
        == "2026-12-29"
    )
    # After floor + 14 days, the rolling 14-day window advances automatically every day
    assert (
        resolve_effective_pdf_cutoff("2026-12-29", retention_days=14, today_iso="2027-01-25")
        == "2027-01-11"
    )
    # Explicitly disabling with 'none' overrides retention_days
    assert resolve_effective_pdf_cutoff("none", retention_days=14, today_iso="2027-01-25") is None
    # Empty explicit floor uses rolling retention directly
    assert (
        resolve_effective_pdf_cutoff(None, retention_days=14, today_iso="2027-01-25")
        == "2027-01-11"
    )


def test_site_requires_indian_ip_uses_registered_adapters() -> None:
    assert site_requires_indian_ip("jkpsc") is True
    assert site_requires_indian_ip("JKPSC") is True
    assert site_requires_indian_ip("jkhed") is False
    assert site_requires_indian_ip("jksed") is False
    assert site_requires_indian_ip("jkssb") is False
    assert site_requires_indian_ip("unknown_org") is False


def test_probe_pdf_liveness_jkssb_alive_missing_and_transient_errors() -> None:
    responses: list[httpx.Response] = [
        httpx.Response(200, headers={"Content-Type": "application/pdf", "Content-Length": "42000"}),
        # Definitive 404 on both initial check and confirmation check
        httpx.Response(404),
        httpx.Response(404),
        # Flaky blip: 404 once, then 200 on immediate re-check -> alive (not missing!)
        httpx.Response(404),
        httpx.Response(200, headers={"Content-Type": "application/pdf", "Content-Length": "12000"}),
        # Transient 503 -> error (never treated as missing)
        httpx.Response(503),
        # HTML maintenance page returning 200 -> error (inconclusive)
        httpx.Response(200, headers={"Content-Type": "text/html; charset=utf-8"}),
    ]
    call_idx = 0

    def handler(request: httpx.Request) -> httpx.Response:
        nonlocal call_idx
        resp = responses[call_idx]
        call_idx += 1
        return resp

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        url = "https://jkssb.nic.in/Pdf/Notice_01012027.pdf"
        assert probe_pdf_liveness(client, url, "jkssb", confirm_delay_seconds=0) == "alive"
        assert probe_pdf_liveness(client, url, "jkssb", confirm_delay_seconds=0) == "missing"
        assert probe_pdf_liveness(client, url, "jkssb", confirm_delay_seconds=0) == "alive"
        assert probe_pdf_liveness(client, url, "jkssb", confirm_delay_seconds=0) == "error"
        assert probe_pdf_liveness(client, url, "jkssb", confirm_delay_seconds=0) == "error"


def test_probe_pdf_liveness_jkpsc_empty_downloader_and_405_fallback() -> None:
    def jkpsc_handler(request: httpx.Request) -> httpx.Response:
        if "nid=18061" in str(request.url):
            # Deleted/empty nid on JKPSC returns 200 with Content-Length: 0 and no filename
            return httpx.Response(200, headers={"Content-Length": "0"})
        return httpx.Response(
            200,
            headers={
                "Content-Length": "184320",
                "Content-Disposition": 'attachment;filename="KAS_Schedule_01_01_2027.pdf"',
            },
        )

    with httpx.Client(transport=httpx.MockTransport(jkpsc_handler)) as client:
        assert (
            probe_pdf_liveness(
                client,
                "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18061&type=n",
                "jkpsc",
                confirm_delay_seconds=0,
            )
            == "missing"
        )
        assert (
            probe_pdf_liveness(
                client,
                "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18062&type=n",
                "jkpsc",
                confirm_delay_seconds=0,
            )
            == "alive"
        )

    def head_blocked_handler(request: httpx.Request) -> httpx.Response:
        if request.method == "HEAD":
            return httpx.Response(405)
        return httpx.Response(
            206,
            headers={"Content-Type": "application/pdf"},
            content=b"%PDF-1.7\n1 0 obj",
        )

    with httpx.Client(transport=httpx.MockTransport(head_blocked_handler)) as client:
        assert (
            probe_pdf_liveness(
                client,
                "https://portal.example.gov.in/notice.pdf",
                "custom",
                confirm_delay_seconds=0,
            )
            == "alive"
        )
        # JKHED skips HEAD altogether and verifies via 16-byte Range GET
        assert (
            probe_pdf_liveness(
                client,
                "https://highereducation.jk.gov.in/pdf/475_JKHE_2026.pdf",
                "jkhed",
                confirm_delay_seconds=0,
            )
            == "alive"
        )
