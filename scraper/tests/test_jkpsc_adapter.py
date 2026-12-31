from __future__ import annotations

import httpx

from suneha_scraper.adapters import get_adapters
from suneha_scraper.adapters.jkpsc import (
    JkpscHomepageAdapter,
    canonical_jkpsc_downloader_url,
    extract_jkpsc_nid,
    infer_jkpsc_category,
    normalize_jkpsc_href,
    parse_jkpsc_content_disposition,
)
from suneha_scraper.http_client import IndiaRelayTransport, make_notice_id

SAMPLE_JKPSC_HTML = """
<!DOCTYPE html>
<html>
<body>
  <div id="headerbanner">
    <a href="../../pdf/image1106.pdf">Calendar For Department Examination</a>
    <a href="../../pdf/ONLINE_FORM_INSTRUCTIONS_2.pdf">How to apply</a>
  </div>

  <div id="notification" class="rightJQ">
    <ul>
      <li>
        <a href="Pdf/Downloader1.ashx?nid=18058&amp;type=n" visible="true">
          Deficiency notice for the post of Tutor in Madre i Meharban Institute of Nursing in SKIMS, HME Deptt
        </a>
      </li>
      <li>
        <a href="" visible="false">
          27/11/2026 Deficiency notice for the post of Tutor in Madre i Meharban Institute of Nursing in SKIMS, HME Deptt
        </a>
      </li>
      <li><a href="Pdf/Downloader1.ashx?nid=&amp;type=n"></a></li>
      <li><a href="http://jkpsc.nic.in/RESULT/KCSJ_MARKS_CARD_2025.HTML">11/06/2026 Download Marks Card</a></li>
    </ul>
  </div>

  <div id="whatsNew">
    <ul>
      <li>
        <a href="Pdf/Downloader1.ashx?nid=18060&amp;type=n" visible="true">
          Filling up of the post of Assistant Professor (Nursing) in various B.Sc. Nursing Colleges - Deficiency of documents thereof.
        </a>
      </li>
      <li>
        <a href="" visible="false">
          08/12/2026 Filling up of the post of Assistant Professor (Nursing) in various B.Sc. Nursing Colleges - Deficiency of documents thereof.
        </a>
      </li>
      <li>
        <a href="Pdf/Downloader1.ashx?nid=18059&amp;type=n" visible="true">
          Filling up of the posts of Tutor in Madre-i-Mehraban Institute of Nursing - Deficiency of documents thereof.
        </a>
      </li>
      <li>
        <a href="Pdf/Downloader1.ashx?nid=18057&amp;type=n" visible="true">
          Rejection of candidature for the post of Lecturer-II Non Engineering Office Management
        </a>
      </li>
      <li>
        <a href="" visible="false">
          26/11/2026 Rejection of candidature for the post of Lecturer-II Non Engineering Office Management
        </a>
      </li>
      <li><a href="Pdf/Downloader1.ashx?nid=&amp;type=n"></a></li>
      <li>
        <a href="http://jkpsc.nic.in/pdf/Question_Booklet_AN.pdf">
          12/08/2026 Written Examination for filling up of Gazetted posts in GMCs/SKIMS, Question Papers (Series A)
        </a>
      </li>
    </ul>
  </div>

  <div id="resetmargin">
    <a href="/pdf/SRO_103_CCE_2018.pdf">SRO 103-Syllabus for CCE(Main),2018</a>
  </div>
</body>
</html>
"""


def test_jkpsc_registered_in_adapter_registry() -> None:
    adapters = get_adapters(["jkpsc_whatsnew"])
    assert len(adapters) == 1
    assert isinstance(adapters[0], JkpscHomepageAdapter)


def test_parse_homepage_pairs_hidden_dates_skips_placeholders_and_static_boxes() -> None:
    adapter = JkpscHomepageAdapter()
    items = adapter.parse(SAMPLE_JKPSC_HTML)

    urls = [it.official_url for it in items]
    # Static 2018/header PDFs, empty nid=&type=n placeholders, and .HTML marks pages are excluded
    assert all("image1106.pdf" not in u for u in urls)
    assert all("SRO_103_CCE_2018.pdf" not in u for u in urls)
    assert all("MARKS_CARD" not in u for u in urls)
    assert len(items) == 5

    by_nid = {extract_jkpsc_nid(it.official_url): it for it in items}
    assert by_nid[18060].hint_date == "2026-12-08"
    assert by_nid[18060].hint_category == "dv_notice"
    assert by_nid[18058].hint_date == "2026-11-27"
    assert by_nid[18057].hint_date == "2026-11-26"
    assert by_nid[18057].hint_category == "general"

    # Direct http:// PDF upgraded to https:// with leading DD/MM/YYYY extracted cleanly
    direct_pdf = by_nid[None]
    assert direct_pdf.official_url == "https://jkpsc.nic.in/pdf/Question_Booklet_AN.pdf"
    assert direct_pdf.hint_date == "2026-08-12"
    assert not direct_pdf.raw_title.startswith("12/08/2026")

    # Strict newest-nid-first ordering holds even when 18059 had no hidden HTML date row
    ordered_nids = [extract_jkpsc_nid(it.official_url) for it in items]
    assert ordered_nids == [18060, 18059, 18058, 18057, None]


def test_parse_jkpsc_content_disposition_handles_dates_and_malformed_entities() -> None:
    cd = (
        "attachment;filename=Written Examination for the post of Assistant Director (E&ampS) "
        "in J&ampK_Planning Development &amp Monitoring Department 202324  "
        "Result of_Rechecking regarding 27_11_2025.pdf"
    )
    title, iso_date = parse_jkpsc_content_disposition(cd)
    assert iso_date == "2025-11-27"
    assert title is not None
    assert "Assistant Director (E&S) in J&K Planning Development & Monitoring Department" in title
    assert not title.lower().endswith(".pdf")


def test_normalize_jkpsc_href_canonicalizes_downloader_and_rejects_empty_nid() -> None:
    assert normalize_jkpsc_href("https://jkpsc.nic.in/", "Pdf/Downloader1.ashx?nid=&type=n") is None
    assert normalize_jkpsc_href("https://jkpsc.nic.in/", "#") is None
    assert (
        normalize_jkpsc_href("https://jkpsc.nic.in/", "/pdf/downloader1.ashx?nid=17955&type=N")
        == "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=17955&type=n"
    )


def test_infer_jkpsc_category_classifications() -> None:
    assert (
        infer_jkpsc_category(
            "Conduct of written Test for Lecturer (Geography) Final Answer Key thereof"
        )
        == "answer_key"
    )
    assert (
        infer_jkpsc_category(
            "Filling up of the posts of Lecturer (Music) Declaration of result of written test reg."
        )
        == "result"
    )
    assert (
        infer_jkpsc_category("Interview Schedule for the post of Lecturer Punjabi in SED")
        == "exam_update"
    )
    assert (
        infer_jkpsc_category("Syllabus for the Posts of College Director of Physical Education")
        == "syllabus"
    )
    assert (
        infer_jkpsc_category("Filling up of the posts of Superintendent Jail. Edit Window Reg.")
        == "date_extension"
    )


def test_enrich_and_discover_fills_undated_gaps_lookahead_and_stops_at_since_floor() -> None:
    adapter = JkpscHomepageAdapter()
    parsed = adapter.parse(SAMPLE_JKPSC_HTML)

    # Simulate remote Downloader1.ashx HEAD responses:
    # - 18061: brand-new lookahead notice!
    # - 18059: undated on homepage -> enriched with 2026-11-27
    # - 18056: unlinked gap notice between 18057 and 18055 -> recovered!
    # - 18055: deleted draft (Content-Length: 0) -> skipped!
    # - 18054..18040: older than since_date="2026-01-01" -> triggers clean stop!
    fake_archive: dict[int, tuple[int, str]] = {
        18061: (
            512000,
            "attachment;filename=Combined Competitive (Preliminary) Examination 2026 Notification 31_12_2026.pdf",
        ),
        18059: (
            669000,
            "attachment;filename=Filling up of the posts of Tutor in Madre-i-Mehraban Institute of Nursing 27_11_2026.pdf",
        ),
        18056: (
            2337000,
            "attachment;filename=Syllabus for the Posts of College Director of Physical Education and Sports 17_11_2026.pdf",
        ),
        18055: (0, ""),
    }
    for old_nid in range(18054, 18035, -1):
        fake_archive[old_nid] = (
            120000,
            f"attachment;filename=Archived Notice {old_nid} 15_11_2025.pdf",
        )

    def handler(request: httpx.Request) -> httpx.Response:
        nid = extract_jkpsc_nid(str(request.url))
        if nid is not None and nid in fake_archive:
            size, cd = fake_archive[nid]
            headers = {"Content-Length": str(size)}
            if cd:
                headers["Content-Disposition"] = cd
                headers["Content-Type"] = "application/pdf"
            return httpx.Response(200, headers=headers)
        return httpx.Response(200, headers={"Content-Length": "0"})

    known_18058_id = make_notice_id(canonical_jkpsc_downloader_url(18058, "n"))
    with httpx.Client(transport=httpx.MockTransport(handler)) as mock_http:
        enriched = adapter.enrich_and_discover(
            http=mock_http,
            parsed_items=parsed,
            known_ids={known_18058_id},
            since_date="2026-01-01",
            backfill_sequential=True,
        )

    nids = [extract_jkpsc_nid(it.official_url) for it in enriched]
    assert 18061 in nids  # forward lookahead caught
    assert 18056 in nids  # unlinked gap caught
    assert 18055 not in nids  # deleted draft skipped
    assert all(n is None or n >= 18056 for n in nids)  # pre-cutoff 2025 notices excluded

    by_nid = {extract_jkpsc_nid(it.official_url): it for it in enriched}
    assert by_nid[18059].hint_date == "2026-11-27"
    assert by_nid[18056].hint_category == "syllabus"


def test_india_relay_transport_rewrites_url_adds_bearer_and_restores_content_length() -> None:
    seen_requests: list[httpx.Request] = []

    def relay_mock(req: httpx.Request) -> httpx.Response:
        seen_requests.append(req)
        return httpx.Response(
            200,
            headers={
                "Content-Type": "application/pdf",
                "Content-Length": "0",
                "X-Upstream-Content-Length": "1639214",
                "Content-Disposition": "attachment;filename=KAS Notice 08_12_2026.pdf",
                "X-Relay-Region": "bom1",
            },
        )

    transport = IndiaRelayTransport(
        relay_url="https://suneha-india-relay.vercel.app/api/relay",
        relay_key="secret-mumbai-token",
        inner=httpx.MockTransport(relay_mock),
    )
    with httpx.Client(transport=transport) as client:
        resp = client.head("https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18060&type=n")

    assert resp.status_code == 200
    assert resp.headers["Content-Length"] == "1639214"
    assert len(seen_requests) == 1
    sent = seen_requests[0]
    assert sent.headers["Authorization"] == "Bearer secret-mumbai-token"
    assert str(sent.url).startswith("https://suneha-india-relay.vercel.app/api/relay?url=")
    assert "jkpsc.nic.in" in str(sent.url)
