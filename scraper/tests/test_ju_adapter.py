from __future__ import annotations

import httpx

from suneha_scraper.adapters import get_adapters, site_requires_indian_ip
from suneha_scraper.adapters.ju import (
    JuAnnouncementsAdapter,
    JuCoeExamsAdapter,
    JuNonTeachingJobsAdapter,
    JuStudentNotificationsAdapter,
    JuTeachingJobsAdapter,
    canonical_coeju_det_url,
    clean_ju_title,
    extract_coeju_det_params,
    infer_ju_category,
    parse_coeju_det_html,
    parse_http_last_modified,
    parse_ju_date_text,
    parse_ju_filename_date,
)
from suneha_scraper.http_client import download_pdf, is_coeju_det_url, probe_pdf_liveness

SAMPLE_JU_ANNOUNCEMENTS_HTML = """
<!DOCTYPE html>
<html><body>
  <nav><a href="/node/1">Ignored Navbar Node</a></nav>
  <main>
    <div class="list">
      <div><a href="/node/10052">Notice/Schedule for Lecture cum Powerpoint Presentation for Assistant Professor in Sciences</a></div>
      <div><a href="/node/10051">Admission Notice for MBA (Tourism and Travel Management) Batch 2027-29</a></div>
      <div><a href="/node/10000">HTML Only Announcement Without PDF</a></div>
    </div>
  </main>
</body></html>
"""

SAMPLE_JU_NODE_10052 = """
<html><body><main>
  <p>28 December 2026</p>
  <a href="/sites/default/files/Announcements/Notice%20Sciences%20SIIEDC.pdf">Download Notice</a>
</main></body></html>
"""

SAMPLE_JU_NODE_10051 = """
<html><body><main>
  <p>24 December 2026</p>
  <a href="http://jammuuniversity.ac.in/sites/default/files/Announcements/All-In_One2.pdf">Download PDF</a>
</main></body></html>
"""

SAMPLE_JU_NODE_NO_PDF = """
<html><body><main><p>20 December 2026</p><p>No PDF attached</p></main></body></html>
"""

SAMPLE_JU_TEACHING_HTML = """
<html><body><main>
  <ul>
    <li>
      <a href="/sites/default/files/inline-files/Advertisement%20%20UIET.pdf">Applications invited for various positions in UIET, University of Jammu.pdf</a>
      (<a href="https://jkrec.samarth.edu.in/">Click here for online form submission</a>)
    </li>
    <li>
      <a href="/sites/default/files/inline-files/Advertisement%20%281%29.pdf">Advertisement No. Adm/TW/C&amp;R/23/311 dated 09-06-2023</a>
      <a href="/sites/default/files/inline-files/Adobe%20Scan%207%20Jul%202023.pdf">(Extension Notice : Last date extended upto 15-07-2023)</a>
    </li>
  </ul>
</main></body></html>
"""

SAMPLE_COEJU_HOME_HTML = """
<html><body>
  <a href="https://www.coeju.com/onlinerrportal.pdf" class="heading">Introduction of Online R/R Portal for Medical, Law and BPES course</a>
  <a href="https://www.coeju.com/DocumentVerificationsFormat.pdf" class="heading">Document verification Format(pdf)</a>
  <a href="javascript:void(0);" onclick="window.open('det.aspx?type=1&amp;id=14461','_blank');">Notification No. 12 - B.Ed. 4th Semester Examination - 2026</a>
  <a href="javascript:void(0);" onclick="window.open('det.aspx?type=2&amp;id=5056','_blank');">Date Sheet of LL.M. 1st Semester Examinations 2026-27</a>
</body></html>
"""

SAMPLE_COEJU_DET_VALID = """
<html><body>
  <form name="form1" method="post" action="det.aspx?type=1&amp;id=14461" id="form1">
    <input type="hidden" name="__VIEWSTATE" value="FAKE_VS" />
    <input type="hidden" name="__VIEWSTATEGENERATOR" value="3D8ACD26" />
    <input type="hidden" name="__EVENTVALIDATION" value="FAKE_EV" />
    <span id="lbldata"><table><tr class='maroon-clr'><td class='downloads'>Friday, January 1, 2027</td></tr>
    <tr><td class='maroon-heading'>Notification No. 12 - B.Ed. 4th Semester Examination - 2026</td></tr></table></span>
    <input type="submit" name="Button1" value="DOWNLOAD" id="Button1" />
  </form>
</body></html>
"""

SAMPLE_COEJU_DET_EMPTY = """
<html><body>
  <form name="form1" method="post" action="det.aspx?type=1&amp;id=14462" id="form1">
    <span id="lbldata"></span>
  </form>
</body></html>
"""


def test_all_five_ju_adapters_registered_and_non_geofenced() -> None:
    expected = [
        ("ju_announcements", JuAnnouncementsAdapter),
        ("ju_student_notifications", JuStudentNotificationsAdapter),
        ("ju_coe_exams", JuCoeExamsAdapter),
        ("ju_jobs_nonteaching", JuNonTeachingJobsAdapter),
        ("ju_jobs_teaching", JuTeachingJobsAdapter),
    ]
    adapters = get_adapters([sid for sid, _ in expected])
    assert len(adapters) == 5
    for adapter, (sid, cls) in zip(adapters, expected, strict=True):
        assert isinstance(adapter, cls)
        assert adapter.source_id == sid
        assert adapter.site_key == "ju"
    assert site_requires_indian_ip("ju") is False


def test_ju_date_title_and_category_helpers() -> None:
    assert clean_ju_title("Revised Fee Structure 2026-27.pdf") == "Revised Fee Structure 2026-27"
    assert clean_ju_title("[Guidelines for Assistant Professors]") == "Guidelines for Assistant Professors"
    assert parse_ju_date_text("28 December 2026") == "2026-12-28"
    assert parse_ju_date_text("Friday, January 1, 2027") == "2027-01-01"
    assert parse_ju_date_text("Schedule on 18th April 2026 (Saturday)") == "2026-04-18"
    assert parse_ju_filename_date("https://www.jammuuniversity.ac.in/sites/default/files/BP-30M35_20260617_164710_0.pdf") == "2026-06-17"
    assert parse_ju_filename_date("https://www.jammuuniversity.ac.in/sites/default/files/Adobe%20Scan%2002%20Apr%202026.pdf") == "2026-04-02"
    assert parse_http_last_modified("Mon, 10 Aug 2026 05:06:13 GMT") == "2026-08-10"

    assert infer_ju_category("Date Sheet Cum Centre Notice for B.Tech 1st Sem") == "exam_update"
    assert infer_ju_category("Re-evaluation Result Notification: MDP 2nd Semester") == "result"
    assert infer_ju_category("PHD NOTIFICATION NO. 17/2026 - QUALIFIED FOR DEGREE OF DOCTOR") == "result"
    assert infer_ju_category("Admission Notice for MBA Batch 2027-29") == "advertisement"
    assert infer_ju_category("Extension Notice : Last date extended upto 31-03-2026") == "date_extension"
    assert infer_ju_category("Syllabus for Entrance Test for Scientific Officer") == "syllabus"
    assert infer_ju_category("List of applicants submitted online form for Junior Stenographer") == "dv_notice"


def test_ju_announcements_resolves_node_pdfs_dates_and_skips_pdf_less_nodes() -> None:
    adapter = JuAnnouncementsAdapter()
    stubs = adapter.parse(SAMPLE_JU_ANNOUNCEMENTS_HTML)
    assert len(stubs) == 3

    def handler(req: httpx.Request) -> httpx.Response:
        url = str(req.url)
        if url.endswith("/node/10052"):
            return httpx.Response(200, text=SAMPLE_JU_NODE_10052)
        if url.endswith("/node/10051"):
            return httpx.Response(200, text=SAMPLE_JU_NODE_10051)
        if url.endswith("/node/10000"):
            return httpx.Response(200, text=SAMPLE_JU_NODE_NO_PDF)
        return httpx.Response(404)

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        resolved = adapter.enrich_and_discover(client, stubs, known_ids=set(), since_date="2025-12-01")

    assert len(resolved) == 2
    assert resolved[0].official_url == "https://www.jammuuniversity.ac.in/sites/default/files/Announcements/Notice%20Sciences%20SIIEDC.pdf"
    assert resolved[0].hint_date == "2026-12-28"
    assert resolved[0].hint_category == "exam_update"
    assert resolved[1].official_url == "https://www.jammuuniversity.ac.in/sites/default/files/Announcements/All-In_One2.pdf"
    assert resolved[1].hint_date == "2026-12-24"
    assert resolved[1].hint_category == "advertisement"


def test_ju_drupal_pdf_list_attaches_parent_context_and_enriches_head_last_modified() -> None:
    adapter = JuTeachingJobsAdapter()
    parsed = adapter.parse(SAMPLE_JU_TEACHING_HTML)
    assert len(parsed) == 3
    assert parsed[0].raw_title == "Applications invited for various positions in UIET, University of Jammu"
    assert "Advertisement No. Adm/TW/C&R/23/311" in parsed[2].raw_title
    assert "Extension Notice" in parsed[2].raw_title
    assert parsed[2].hint_date == "2023-07-07"  # from filename 'Adobe Scan 7 Jul 2023.pdf'

    def handler(req: httpx.Request) -> httpx.Response:
        if req.method == "HEAD" and "Advertisement%20%20UIET.pdf" in str(req.url):
            return httpx.Response(200, headers={"Last-Modified": "Mon, 14 Dec 2026 11:34:23 GMT"})
        if req.method == "HEAD":
            return httpx.Response(200, headers={"Last-Modified": "Fri, 09 Jun 2023 10:00:00 GMT"})
        return httpx.Response(404)

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        enriched = adapter.enrich_and_discover(client, parsed, known_ids=set(), since_date="2025-12-01")

    assert enriched[0].hint_date == "2026-12-14"
    assert enriched[1].hint_date == "2023-06-09"


def test_coeju_adapter_parses_det_popups_lookahead_and_post_pdf_download_and_liveness() -> None:
    assert is_coeju_det_url("https://www.coeju.com/det.aspx?type=1&id=14461") is True
    assert is_coeju_det_url("https://www.coeju.com/onlinerrportal.pdf") is False
    assert extract_coeju_det_params(canonical_coeju_det_url(2, 5056)) == (2, 5056)

    iso, title, has_btn = parse_coeju_det_html(SAMPLE_COEJU_DET_VALID)
    assert iso == "2027-01-01"
    assert title == "Notification No. 12 - B.Ed. 4th Semester Examination - 2026"
    assert has_btn is True

    adapter = JuCoeExamsAdapter()
    parsed = adapter.parse(SAMPLE_COEJU_HOME_HTML)
    urls = [it.official_url for it in parsed]
    assert "https://www.coeju.com/DocumentVerificationsFormat.pdf" not in urls
    assert "https://www.coeju.com/onlinerrportal.pdf" in urls
    assert "https://www.coeju.com/det.aspx?type=1&id=14461" in urls
    assert "https://www.coeju.com/det.aspx?type=2&id=5056" in urls

    def handler(req: httpx.Request) -> httpx.Response:
        url = str(req.url)
        if req.method == "POST" and "id=14461" in url:
            body_text = req.content.decode("utf-8", errors="replace")
            assert "__VIEWSTATE=FAKE_VS" in body_text
            assert "Button1=DOWNLOAD" in body_text
            return httpx.Response(
                200,
                headers={"Content-Type": "application/octet-stream"},
                content=b"%PDF-1.3\n%coeju-sample-bytes",
            )
        if "type=1&id=14461" in url:
            return httpx.Response(200, text=SAMPLE_COEJU_DET_VALID)
        if "type=2&id=5056" in url:
            return httpx.Response(
                200,
                text=SAMPLE_COEJU_DET_VALID.replace(
                    "Notification No. 12 - B.Ed. 4th Semester Examination - 2026",
                    "Date Sheet of LL.M. 1st Semester Examinations 2026-27",
                ),
            )
        if "type=2&id=5057" in url:
            return httpx.Response(
                200,
                text=SAMPLE_COEJU_DET_VALID.replace(
                    "Notification No. 12 - B.Ed. 4th Semester Examination - 2026",
                    "Centre Notice: B.Tech 3rd Semester Exams 2027",
                ),
            )
        if "det.aspx" in url:
            return httpx.Response(200, text=SAMPLE_COEJU_DET_EMPTY)
        if req.method == "HEAD" and url.endswith("onlinerrportal.pdf"):
            return httpx.Response(200, headers={"Last-Modified": "Tue, 15 Dec 2026 09:00:00 GMT"})
        return httpx.Response(404)

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        enriched = adapter.enrich_and_discover(client, parsed, known_ids=set(), since_date="2025-12-01")
        enriched_urls = [it.official_url for it in enriched]
        # Lookahead caught type=2&id=5057 automatically!
        assert "https://www.coeju.com/det.aspx?type=2&id=5057" in enriched_urls
        by_url = {it.official_url: it for it in enriched}
        assert by_url["https://www.coeju.com/det.aspx?type=1&id=14461"].hint_date == "2027-01-01"
        assert by_url["https://www.coeju.com/onlinerrportal.pdf"].hint_date == "2026-12-15"

        # POST PDF download & liveness probe on det.aspx
        dl = download_pdf(client, "https://www.coeju.com/det.aspx?type=1&id=14461", max_bytes=1024 * 1024)
        assert dl.data.startswith(b"%PDF-1.3")
        assert (
            probe_pdf_liveness(
                client,
                "https://www.coeju.com/det.aspx?type=1&id=14461",
                site_key="ju",
                confirm_delay_seconds=0,
            )
            == "alive"
        )
        assert (
            probe_pdf_liveness(
                client,
                "https://www.coeju.com/det.aspx?type=1&id=14462",
                site_key="ju",
                confirm_delay_seconds=0,
            )
            == "missing"
        )
