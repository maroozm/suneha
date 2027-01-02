from __future__ import annotations

from urllib.parse import unquote as unquote_test_path

import httpx

from suneha_scraper.adapters import get_adapters, site_requires_indian_ip
from suneha_scraper.adapters.jkhed import (
    JkhedNotificationsAdapter,
    JkhedOrdersAdapter,
    extract_jkhed_iso_date,
    infer_edu_category,
    is_jkhed_legacy_migration_last_modified,
)
from suneha_scraper.adapters.jksed import (
    JksedCircularsAdapter,
    JksedHomeFlashAdapter,
    JksedNotificationsAdapter,
    JksedOrdersAdapter,
    clean_jksed_title,
    extract_jksed_iso_date,
    make_jksed_notice_id,
)
from suneha_scraper.adapters.jkssb import filter_notices_since


def test_registry_registers_jkhed_and_jksed_as_india_geofenced() -> None:
    assert site_requires_indian_ip("jkhed") is True
    assert site_requires_indian_ip("jksed") is True
    adapters = get_adapters(
        [
            "jkhed_notifications",
            "jkhed_orders",
            "jksed_orders",
            "jksed_notifications",
            "jksed_circulars",
            "jksed_home",
        ]
    )
    assert [a.source_id for a in adapters] == [
        "jkhed_notifications",
        "jkhed_orders",
        "jksed_orders",
        "jksed_notifications",
        "jksed_circulars",
        "jksed_home",
    ]


def test_jkhed_date_extraction_prioritizes_explicit_dated_over_stood_on_and_filename() -> None:
    # Must pick "Dated 16.07.2026" instead of trailing "as it stood on 31.05.2026"
    title_seniority = (
        "Notification No. 03-JK(HE) of 2026 Dated 16.07.2026: Final Seniority List "
        "of Assistant Professors as it stood on 31.05.2026"
    )
    assert (
        extract_jkhed_iso_date(
            title_seniority,
            "https://highereducation.jk.gov.in/pdf/SeniorityList2026.pdf",
        )
        == "2026-07-16"
    )

    # Must pick official "Dated 04-12-2025" over upload-batch filename "45224-12-2025.pdf"
    title_order = (
        "Suspension of Associate Professor. "
        "Government Order No. 452 - JK(HE) of 2025 Dated 04-12-2025"
    )
    assert (
        extract_jkhed_iso_date(
            title_order,
            "https://highereducation.jk.gov.in/pdf/45224-12-2025.pdf",
        )
        == "2025-12-04"
    )

    # Fallback to concatenated order+date filename when title lacks a date
    assert (
        extract_jkhed_iso_date(
            "Grant of permission in favour of Assistant Professor",
            "https://highereducation.jk.gov.in/pdf/45624-12-2025.pdf",
        )
        == "2025-12-24"
    )


def test_jkhed_notifications_malformed_html_generic_title_and_migration_boundary() -> None:
    # Mirrors real highereducation.jk.gov.in/notification.html unclosed table rows
    html = """
    <html><body>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="pdf/SO 285 Dated 02-11-2026.pdf">SO 285 Dated 02-11-2026.</a></td>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="pdf/Notice_ Naveen Sharma.pdf">Notice</a></td>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="http://www.jkhighereducation.nic.in/old_dead.pdf">Legacy Dead Host</a></td>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="pdf/Notice12026.pdf">Select List for the post of Assistant Professor (CS)</a></td>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="pdf/Verification of Character and Antecedents.pdf">Verification of Character and Antecedents.pdf</a></td>
      <table id="dataTables-example"><tr><td>*</td>
        <td><a href="pdf/Notice_0003.pdf">Selection of candidate for post of Assistant Professor (Mathematics)</a></td>
    </body></html>
    """
    adapter = JkhedNotificationsAdapter()
    parsed = adapter.parse(html)
    assert len(parsed) == 5  # Dead external host www.jkhighereducation.nic.in excluded
    assert parsed[0].hint_date == "2026-11-02"
    assert parsed[1].raw_title == "Notice — Naveen Sharma"
    assert parsed[1].hint_date is None
    assert parsed[2].hint_category == "selection_list"
    assert parsed[3].raw_title == "Verification of Character and Antecedents"
    assert parsed[3].hint_category == "dv_notice"

    # Simulate Range GET (HEAD returns 404 on highereducation.jk.gov.in) + 2025-12-26 12:11 GMT migration batch
    def handler(req: httpx.Request) -> httpx.Response:
        if req.method == "HEAD":
            return httpx.Response(404, headers={"Content-Type": "text/html"})
        assert req.headers.get("Range") == "bytes=0-15"
        path = unquote_test_path(req.url.path)
        if "Naveen Sharma" in path:
            lm = "Wed, 28 Oct 2026 09:30:00 GMT"
        elif "Notice12026" in path:
            lm = "Mon, 02 Mar 2026 05:15:06 GMT"
        else:
            # Pre-Oct-2025 legacy files bulk-copied on 26 Dec 2025 at 12:11 GMT
            lm = "Fri, 26 Dec 2025 12:11:27 GMT"
        return httpx.Response(
            206,
            headers={
                "Content-Type": "application/pdf",
                "Content-Range": "bytes 0-15/457356",
                "Last-Modified": lm,
            },
            content=b"%PDF-1.7\n1234567",
        )

    assert is_jkhed_legacy_migration_last_modified("Fri, 26 Dec 2025 12:11:27 GMT") is True
    assert is_jkhed_legacy_migration_last_modified("Mon, 02 Mar 2026 05:15:06 GMT") is False

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        enriched = adapter.enrich_and_discover(
            http=client,
            parsed_items=parsed,
            known_ids=set(),
            since_date="2025-12-01",
            backfill_sequential=True,
        )
    filtered = filter_notices_since(enriched, "2025-12-01")
    assert [it.raw_title for it in filtered] == [
        "SO 285 Dated 02-11-2026.",
        "Notice — Naveen Sharma",
        "Select List for the post of Assistant Professor (CS)",
    ]
    assert [it.hint_date for it in filtered] == ["2026-11-02", "2026-10-28", "2026-03-02"]


def test_jkhed_orders_adapter_parses_orders_and_categories() -> None:
    html = """
    <html><body>
      <table><tr><td>*</td><td>
        <a href="pdf/475_JKHE_2026.pdf">
          Transfers and Postings of Associate/Assistant Professors (English) in the Higher Education Department.
          Government Order No. 475 - JK(HE) of 2026 Dated 21-12-2026
        </a>
      </td></tr></table>
      <table><tr><td>*</td><td>
        <a href="pdf/VC_Advt_2026.pdf">
          Advertisement for Appointment of Vice Chancellor, Cluster University of Jammu Dated 10-12-2026
        </a>
      </td></tr></table>
    </body></html>
    """
    items = JkhedOrdersAdapter().parse(html)
    assert len(items) == 2
    assert items[0].hint_date == "2026-12-21"
    assert items[0].hint_category == "general"
    assert items[1].hint_date == "2026-12-10"
    assert items[1].hint_category == "advertisement"
    assert (
        infer_edu_category(
            "Selection of candidates for Assistant PTI - Advertisement No.06 of 2020"
        )
        == "selection_list"
    )


def test_jksed_cross_folder_deduplication_and_title_cleanup() -> None:
    # Exact same notice uploaded to Notifications26, Circular26, and flash must share 1 ID
    id_notif = make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/Notifications26/Extension%20Notice%20.pdf"
    )
    id_circ = make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/Circular26/Extension%20Notice.pdf"
    )
    id_flash = make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/flash/Extension%20Notice.pdf",
        year_hint="2026-12-11",
    )
    assert id_notif == id_circ == id_flash

    # Flash Gorder500.pdf must share ID with Gorder26/Gorder500.pdf
    assert make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/flash/Gorder500.pdf",
        year_hint="2026-12-06",
    ) == make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/Gorder26/Gorder500.pdf",
        year_hint="2026-12-06",
    )

    # Different years remain distinct
    assert make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/Circular25/Final-Notice.pdf"
    ) != make_jksed_notice_id(
        "https://schooleducation.jk.gov.in/pdf/Circular26/Final-Notice.pdf"
    )

    # Short-year filename date & typo cleanup
    assert (
        extract_jksed_iso_date(
            "Retirement Notification",
            "https://schooleducation.jk.gov.in/pdf/flash/Retirement-Notification-13-08-26.pdf",
        )
        == "2026-08-13"
    )
    assert (
        clean_jksed_title(
            "Final Notice .*********",
            "https://schooleducation.jk.gov.in/pdf/Notifications26/Final-Notice-Mr.Farhan%20Wajahat.pdf",
        )
        == "Final Notice — Mr.Farhan Wajahat"
    )
    assert (
        clean_jksed_title(
            "Notice- Extension of tameline.",
            "https://schooleducation.jk.gov.in/pdf/Circular26/Extension%20Notice.pdf",
        )
        == "Notice — Extension of timeline"
    )
    assert (
        clean_jksed_title(
            "Retirement Notification. *********",
            "https://schooleducation.jk.gov.in/pdf/flash/Notification-Retirement.pdf",
        )
        == "Retirement Notification."
    )


def test_jksed_orders_year_rollover_and_2025_backfill() -> None:
    html_2027 = """
    <table>
      <tr><th>Date</th><th>Order No</th><th>Subject</th></tr>
      <tr>
        <td>02/01/2027</td>
        <td>Government Order No.01-JK(Edu)of 2027</td>
        <td><a href="pdf/Gorder27/Gorder01.pdf">Winter Academic Calendar 2027.</a></td>
      </tr>
    </table>
    """
    html_2026 = """
    <table>
      <tr>
        <td>31/12/2026</td>
        <td>Government Order No.557-JK(Edu)of 2026</td>
        <td><a href="pdf/Gorder26/Gorder557.pdf">Delegation of Drawing and Disbursing Powers.</a></td>
      </tr>
    </table>
    """
    html_2025 = """
    <table>
      <tr>
        <td>30/12/2025</td>
        <td>Corrigendum to Retirement Notification Dated 28.10.2025</td>
        <td><a href="pdf/Gorders2025/Corrigendum.pdf">Corrigendum to Retirement Notification Dated 28.10.2025.</a></td>
      </tr>
      <tr>
        <td>15/11/2025</td>
        <td>Government Order No: 680-JK(Edu)of 2025</td>
        <td><a href="pdf/Gorders2025/Gorder680.pdf">Older November Order.</a></td>
      </tr>
    </table>
    """

    def handler(req: httpx.Request) -> httpx.Response:
        url_s = str(req.url)
        if url_s.endswith("/header.html"):
            return httpx.Response(200, text='<a href="gOrder2027.html">Govt Orders</a>')
        if url_s.endswith("/gOrder2027.html"):
            return httpx.Response(200, text=html_2027)
        if url_s.endswith("/gOrder2026.html"):
            return httpx.Response(200, text=html_2026)
        if url_s.endswith("/gOrder2025.html"):
            return httpx.Response(200, text=html_2025)
        return httpx.Response(404)

    adapter = JksedOrdersAdapter()
    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        live_url = adapter.resolve_live_url(client)
        assert live_url == "https://schooleducation.jk.gov.in/gOrder2027.html"
        parsed = adapter.parse(html_2027)
        enriched = adapter.enrich_and_discover(
            http=client,
            parsed_items=parsed,
            known_ids=set(),
            since_date="2025-12-01",
            backfill_sequential=True,
        )

    assert [it.hint_date for it in enriched] == ["2027-01-02", "2026-12-31", "2025-12-30"]
    assert enriched[0].raw_title == (
        "Government Order No.01-JK(Edu)of 2027: Winter Academic Calendar 2027."
    )
    # Corrigendum where col 2 == col 3 should not repeat the text twice
    assert enriched[2].raw_title == "Corrigendum to Retirement Notification Dated 28.10.2025."


def test_jksed_home_notif_circular_skip_static_brochures_and_enrich_via_head() -> None:
    home_html = """
    <html><body>
      <a href="pdf/flash/Gorder500.pdf">Preponement of Winter Vacations.*********</a>
      <a href="pdf//Notifications26/Notice Abdul Aziz Teli.pdf">Fixation of seniority of Late Abdul Aziz Teli</a>
      <a href="pdf/Women-Education.pdf"></a>
      <a href="faq.pdf">FAQ</a>
      <a href="pdf/2023/Old2023.pdf">Old 2023 Notice</a>
      <a href="pdf/Circular24/Old2024.pdf">Old 2024 Circular</a>
    </body></html>
    """
    home_items = JksedHomeFlashAdapter().parse(home_html)
    assert len(home_items) == 2
    assert home_items[0].raw_title == "Preponement of Winter Vacations."
    assert (
        home_items[1].official_url
        == "https://schooleducation.jk.gov.in/pdf/Notifications26/Notice%20Abdul%20Aziz%20Teli.pdf"
    )

    def handler(req: httpx.Request) -> httpx.Response:
        assert req.method == "HEAD"
        if "Gorder500" in req.url.path:
            return httpx.Response(200, headers={"Last-Modified": "Sun, 06 Dec 2026 10:00:00 GMT"})
        return httpx.Response(200, headers={"Last-Modified": "Wed, 16 Dec 2026 11:00:00 GMT"})

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        enriched = JksedHomeFlashAdapter().enrich_and_discover(
            http=client,
            parsed_items=home_items,
            known_ids=set(),
            since_date="2025-12-01",
        )
    assert [it.hint_date for it in enriched] == ["2026-12-06", "2026-12-16"]

    # Confirm Notifications & Circulars adapters also parse cleanly
    assert len(JksedNotificationsAdapter().parse(home_html)) == 2
    assert len(JksedCircularsAdapter().parse(home_html)) == 2
