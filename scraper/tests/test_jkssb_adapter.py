from __future__ import annotations

from suneha_scraper.adapters.jkssb import (
    JkssbAdvertisementsAdapter,
    JkssbWhatsNewAdapter,
    extract_iso_date,
    infer_category,
)
from suneha_scraper.http_client import normalize_url
from suneha_scraper.summarizer import build_fallback_summary

# Mirrors the real Whatsnew.html quirk: empty <tbody></tbody> with <tr> rows directly under <table>
WHATSNEW_FIXTURE = """
<!DOCTYPE html>
<html>
<body>
  <nav>
    <a href="pdf/Advance_Notice_Feb_03012024.pdf">Recruitment Calendar</a>
  </nav>
  <table class="table table-bordered">
    <thead><tr><th>#</th><th></th></tr></thead>
    <tbody></tbody>
    <!--
    <tr>
      <th scope="row"></th>
      <td><a href="../Pdf/.pdf" class="linkText"></a></td>
    </tr>
    -->
    <tr>
      <th scope="row"></th>
      <td>
        <a href="../Pdf/POSTPONEMENT_NOTICE_COSNTABLE_29122026.pdf" class="linkText">
          Postponement of OMR Based Examination for the posts of Constable (Photographer)
        </a>
      </td>
    </tr>
    <tr>
      <th scope="row"></th>
      <td>
        <a href="../Pdf/Advertisement_17OF2026_28122026.pdf" class="linkText">
          Notification regarding Advertisement for the posts of Constable (Telecommunication)
          Advertisement Notification No. 17 of 2026 Dated: 28.12.2026
        </a>
      </td>
    </tr>
    <tr>
      <th scope="row"></th>
      <td>
        <a href="../Pdf/Extension_Notice_11OF2026_28122026.pdf" class="linkText">
          Extension in the last date for submission of Online Application Forms for UT Cadre posts
        </a>
      </td>
    </tr>
    <tr>
      <th scope="row"></th>
      <td>
        <a href="../Pdf/Final_Selection_List_Stock Assistant_27062024.pdf" class="linkText">
          Final Selection List for the post of Stock Assistant
        </a>
      </td>
    </tr>
  </table>
</body>
</html>
"""

ADVT_FIXTURE = """
<!DOCTYPE html>
<html>
<body>
  <table class="table table-bordered">
    <tbody>
      <!--
      <tr><th></th><td><a href="../Pdf/.pdf" class="linkText"></a></td></tr>
      -->
      <tr>
        <th scope="row"> </th>
        <td>
          <a href="../Pdf/Advertisement_17OF2026_28122026.pdf" class="linkText">
            17 of 2026 -- (28/12/2026)
          </a>
        </td>
      </tr>
      <tr>
        <th scope="row"> </th>
        <td>
          <a href="../Pdf/advt_04_of_2022_-_below_Level-6__1_ final_27072022.pdf" class="linkText">
            04 of 2022--(27/07/2022)
          </a>
        </td>
      </tr>
    </tbody>
  </table>
</body>
</html>
"""


def test_whatsnew_handles_empty_tbody_and_ignores_nav_and_comments() -> None:
    items = JkssbWhatsNewAdapter().parse(WHATSNEW_FIXTURE)
    assert len(items) == 4
    urls = [i.official_url for i in items]
    assert all("Advance_Notice_Feb_03012024.pdf" not in u for u in urls)
    assert all(not u.endswith("/.pdf") for u in urls)

    assert items[0].hint_category == "exam_update"
    assert items[0].hint_date == "2026-12-29"

    assert items[1].hint_category == "advertisement"
    assert items[1].hint_date == "2026-12-28"

    assert items[2].hint_category == "date_extension"
    assert items[3].hint_category == "selection_list"
    assert "%20" in items[3].official_url


def test_cross_feed_deduplication_id_matches() -> None:
    wn_items = JkssbWhatsNewAdapter().parse(WHATSNEW_FIXTURE)
    advt_items = JkssbAdvertisementsAdapter().parse(ADVT_FIXTURE)

    wn_17 = next(i for i in wn_items if "Advertisement_17OF2026_28122026.pdf" in i.official_url)
    advt_17 = next(i for i in advt_items if "Advertisement_17OF2026_28122026.pdf" in i.official_url)

    assert wn_17.official_url == advt_17.official_url
    assert wn_17.id == advt_17.id


def test_url_space_encoding_without_double_encoding() -> None:
    raw = normalize_url(
        "https://jkssb.nic.in/Advertisement.html",
        "../Pdf/advt_04_of_2022_-_below_Level-6__1_ final_27072022.pdf",
    )
    assert (
        raw == "https://jkssb.nic.in/Pdf/advt_04_of_2022_-_below_Level-6__1_%20final_27072022.pdf"
    )
    # Running normalize_url again should be idempotent
    assert normalize_url("https://jkssb.nic.in/Advertisement.html", raw) == raw


def test_category_and_date_heuristics() -> None:
    assert infer_category("Waiting List for the posts of Panchayat Secretary") == "waiting_list"
    assert infer_category("Provisional Answer Key for OMR Written Exam") == "answer_key"
    assert infer_category("Document Verification of candidates for MPHW") == "dv_notice"
    assert extract_iso_date("17 of 2026 -- (28/12/2026)", "") == "2026-12-28"
    assert (
        extract_iso_date("Notice", "https://jkssb.nic.in/Pdf/Dv_Notice_24122026.pdf")
        == "2026-12-24"
    )


def test_fallback_summary_builds_valid_schema() -> None:
    items = JkssbAdvertisementsAdapter().parse(ADVT_FIXTURE)
    summary = build_fallback_summary(items[0])
    assert summary.category == "advertisement"
    assert summary.advt_number == "17 of 2026"
    assert summary.issued_date == "2026-12-28"
    assert not summary.notification_title.upper().startswith("JKSSB")
    assert len(summary.notification_title) <= 62
