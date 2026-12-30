from __future__ import annotations

from suneha_scraper.adapters.jkssb import (
    JkssbWhatsNewAdapter,
    extract_iso_date,
    filter_notices_since,
    infer_category,
)
from suneha_scraper.config import normalize_cutoff_date, should_cache_pdf
from suneha_scraper.models import ScrapedNotice
from suneha_scraper.summarizer import build_fallback_summary


def test_pdf_filename_date_overrides_older_referenced_advt_date_in_title() -> None:
    title = (
        "Final Selection List for the post of Electrician, Information Department, UT Cadre, "
        "advertised vide Advertisement Notification No. 02 of 2021 dated 03.02.2021"
    )
    url = "https://jkssb.nic.in/Pdf/Final_List_Electrician_23122026.pdf"
    assert extract_iso_date(title, url) == "2026-12-23"


def test_pdf_filename_date_without_leading_underscore() -> None:
    assert (
        extract_iso_date(
            "IMPORTANT NOTICE TO CANDIDATES",
            "https://jkssb.nic.in/Pdf/ImportantNotice25112026.pdf",
        )
        == "2026-11-25"
    )


def test_past_advt_reference_does_not_misclassify_notice_as_new_advertisement() -> None:
    cancellation_title = (
        "Cancellation of withheld recommendation of candidates for the post of Works Supervisor "
        "advertised vide Advertisement Notification No. 04 of 2022"
    )
    assert infer_category(cancellation_title) == "general"

    release_title = (
        "Release of withheld recommendation for the post of Junior Engineer "
        "pursuant to Advertisement Notification No. 06 of 2022"
    )
    assert infer_category(release_title) == "selection_list"

    real_advt_title = (
        "Notification regarding Advertisement for the posts of Constable in J&K Police, "
        "Home Department vide Advertisement Notification No. 17 of 2026 Dated: 28.12.2026"
    )
    assert infer_category(real_advt_title) == "advertisement"


def test_undated_rows_inherit_chronological_neighbor_date() -> None:
    html = """
    <html><body>
      <table class="table table-bordered">
        <tr><td><a href="../Pdf/Notice_15072026.pdf">First Notice</a></td></tr>
        <tr><td><a href="../Pdf/notice1.pdf">O.A. No. 430/2026 court order</a></td></tr>
        <tr><td><a href="../Pdf/Notice_12072026.pdf">Third Notice</a></td></tr>
      </table>
    </body></html>
    """
    items = JkssbWhatsNewAdapter().parse(html)
    assert [it.hint_date for it in items] == ["2026-07-15", "2026-07-15", "2026-07-12"]


def test_filter_notices_since_respects_floor_and_stops_after_streak() -> None:
    notices = [
        ScrapedNotice("1", "jkssb", "wn", "https://jkssb.nic.in/1.pdf", "N1", "general", "2026-12-28"),
        ScrapedNotice("2", "jkssb", "wn", "https://jkssb.nic.in/2.pdf", "N2", "general", "2026-04-01"),
        ScrapedNotice("3", "jkssb", "wn", "https://jkssb.nic.in/3.pdf", "N3", "general", "2026-03-29"),
        ScrapedNotice("4", "jkssb", "wn", "https://jkssb.nic.in/4.pdf", "N4", "general", "2026-03-20"),
        # Out-of-order late row before streak limit should still be captured if >= since_date
        ScrapedNotice("5", "jkssb", "wn", "https://jkssb.nic.in/5.pdf", "N5", "general", "2026-04-02"),
    ]
    kept = filter_notices_since(notices, "2026-04-01", max_older_streak=3)
    assert [n.id for n in kept] == ["1", "2", "5"]


def test_should_cache_pdf_cutoff_policy() -> None:
    cutoff = "2026-12-29"
    assert should_cache_pdf("2026-04-15", cutoff, today_iso="2026-12-29") is False
    assert should_cache_pdf("2026-12-29", cutoff, today_iso="2026-12-29") is False
    assert should_cache_pdf("2026-12-30", cutoff, today_iso="2026-12-30") is True
    assert should_cache_pdf(None, cutoff, today_iso="2026-12-30") is True
    assert should_cache_pdf("2026-05-01", normalize_cutoff_date("none")) is True


def test_rich_metadata_only_fallback_summary() -> None:
    notice = ScrapedNotice(
        id="abc123",
        site_key="jkssb",
        source_id="jkssb_whatsnew",
        official_url="https://jkssb.nic.in/Pdf/Provisional_list_26052026.pdf",
        raw_title=(
            "Notification regarding Provisional Selection List for 03 posts of Telephone Operator "
            "in Estates Department, UT Cadre, advertised vide Notification No. 04 of 2022"
        ),
        hint_category="selection_list",
        hint_date="2026-05-26",
    )
    summary = build_fallback_summary(notice, pdf=None)
    assert summary.category == "selection_list"
    assert summary.advt_number == "04 of 2022"
    assert summary.total_posts == 3
    assert "Estates Department" in summary.departments
    assert any("UT Cadre" in c for c in summary.cadres)
    assert not summary.notification_title.upper().startswith("JKSSB")
    assert not summary.notification_title.startswith("Notification regarding")
    assert len(summary.notification_title) <= 62
    assert "Open the official JKSSB PDF link for full details." in summary.detailed_summary

    jkpsc_notice = ScrapedNotice(
        id="psc123",
        site_key="jkpsc",
        source_id="jkpsc_notices",
        official_url="https://jkpsc.nic.in/pdf/assistant_prof_2026.pdf",
        raw_title="Notice regarding Interview Schedule for Assistant Professor (Physics)",
        hint_category="exam_update",
        hint_date="2026-12-30",
    )
    psc_summary = build_fallback_summary(jkpsc_notice, pdf=None)
    assert not psc_summary.notification_title.upper().startswith("JKPSC")
    assert psc_summary.notification_title == "Interview Schedule for Assistant Professor (Physics)"
    assert "Open the official JKPSC PDF link for full details." in psc_summary.detailed_summary
