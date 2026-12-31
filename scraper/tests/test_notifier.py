from __future__ import annotations

import json
from unittest.mock import MagicMock

import pytest

from suneha_scraper.adapters import get_adapters
from suneha_scraper.models import NoticeSummary, ScrapedNotice
from suneha_scraper.notifier import (
    FcmNotifier,
    _build_push_title,
    build_fcm_condition,
    build_fcm_message_payload,
    build_portal_group_key,
)


def test_build_fcm_condition_supports_multi_site_and_legacy_topics() -> None:
    cond = build_fcm_condition("JKPSC", "Advertisement")
    assert cond == (
        "'site_jkpsc_advertisement' in topics || "
        "('all_sites' in topics && 'cat_advertisement' in topics)"
    )


def test_build_fcm_condition_payload_matches_android_contract() -> None:
    payload = build_fcm_message_payload(
        notice_id="abc123def4567890",
        site_key="jkssb",
        category="advertisement",
        title="JKSSB • Advt 17/2026: 187 Posts",
        body="Apply online from 30 Jan to 28 Feb 2027.",
        advt_number="17 of 2026",
        apply_end_date="2027-02-28",
        official_url="https://jkssb.nic.in/Pdf/Advertisement_17OF2026_28122026.pdf",
    )

    msg = payload["message"]
    assert msg["condition"] == (
        "'site_jkssb_advertisement' in topics || "
        "('all_sites' in topics && 'cat_advertisement' in topics)"
    )
    assert "topic" not in msg
    assert "token" not in msg
    assert msg["android"]["priority"] == "high"
    assert msg["android"]["notification"]["channel_id"] == "suneha_advertisements"
    assert msg["android"]["notification"]["tag"] == "abc123def4567890"
    assert msg["data"] == {
        "notice_id": "abc123def4567890",
        "site_key": "jkssb",
        "category": "advertisement",
        "channel_id": "suneha_advertisements",
        "group_key": build_portal_group_key("jkssb"),
        "title": "JKSSB • Advt 17/2026: 187 Posts",
        "body": "Apply online from 30 Jan to 28 Feb 2027.",
        "advt_number": "17 of 2026",
        "apply_end_date": "2027-02-28",
        "official_url": "https://jkssb.nic.in/Pdf/Advertisement_17OF2026_28122026.pdf",
    }


def test_build_fcm_explicit_topic_and_token_overrides() -> None:
    topic_payload = build_fcm_message_payload(
        notice_id="n-topic",
        site_key="jkpsc",
        category="exam_update",
        title="Exam Schedule",
        body="Mains starts 10 Mar.",
        topic="site_jkpsc_exam_update",
    )
    assert topic_payload["message"]["topic"] == "site_jkpsc_exam_update"
    assert "condition" not in topic_payload["message"]

    token_payload = build_fcm_message_payload(
        notice_id="abc123def4567890",
        site_key="jkssb",
        category="selection_list",
        title="Final Selection List",
        body="Stock Assistant final selection list released.",
        token="fcm-device-token-xyz",
    )

    msg = token_payload["message"]
    assert msg["token"] == "fcm-device-token-xyz"
    assert "topic" not in msg
    assert "condition" not in msg
    assert msg["android"]["notification"]["channel_id"] == "suneha_results"
    assert msg["data"]["channel_id"] == "suneha_results"
    assert msg["data"]["group_key"] == "in.suneha.app.SITE_jkssb"


def test_build_push_title_prefixes_portal_only_when_missing() -> None:
    notice = ScrapedNotice(
        id="n1",
        site_key="jkssb",
        source_id="jkssb_whatsnew",
        official_url="https://jkssb.nic.in/Pdf/Advt_17_2026.pdf",
        raw_title="Advt 17 of 2026",
        hint_category="advertisement",
        hint_date="2026-12-28",
    )
    clean_summary = NoticeSummary(
        category="advertisement",
        notification_title="Advt 17/2026: 187 Police Constable Posts",
        one_line_summary="Apply online by 28 Feb 2027.",
        detailed_summary="Details.",
        highlights=["187 posts"],
    )
    assert _build_push_title(notice, clean_summary) == (
        "JKSSB • Advt 17/2026: 187 Police Constable Posts"
    )

    prefixed_summary = clean_summary.model_copy(
        update={"notification_title": "JKSSB Advt 17/2026: 187 Posts"}
    )
    assert _build_push_title(notice, prefixed_summary) == "JKSSB Advt 17/2026: 187 Posts"

    sentence_summary = clean_summary.model_copy(
        update={"notification_title": "jkssb has postponed the OMR examination"}
    )
    assert _build_push_title(notice, sentence_summary) == (
        "jkssb has postponed the OMR examination"
    )


def test_send_notice_applies_portal_push_title_and_multi_site_condition(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    fake_sa = json.dumps(
        {
            "type": "service_account",
            "project_id": "suneha-test",
            "private_key_id": "key1",
            "private_key": "-----BEGIN PRIVATE KEY-----\nMIIB\n-----END PRIVATE KEY-----\n",
            "client_email": "fcm@suneha-test.iam.gserviceaccount.com",
            "client_id": "123",
            "token_uri": "https://oauth2.googleapis.com/token",
        }
    )
    fake_creds = MagicMock(valid=True, expired=False, token="fake-oauth-token")
    monkeypatch.setattr(
        "suneha_scraper.notifier.service_account.Credentials.from_service_account_info",
        lambda info, scopes: fake_creds,
    )
    captured: dict[str, object] = {}

    def fake_post(url: str, json: dict[str, object], headers: dict[str, str], timeout: float):
        captured["url"] = url
        captured["json"] = json
        resp = MagicMock()
        resp.raise_for_status.return_value = None
        return resp

    monkeypatch.setattr("suneha_scraper.notifier.httpx.post", fake_post)

    notifier = FcmNotifier(fake_sa)
    notice = ScrapedNotice(
        id="psc99",
        site_key="jkpsc",
        source_id="jkpsc_whatsnew",
        official_url="https://jkpsc.nic.in/pdf/cce_2026.pdf",
        raw_title="Combined Competitive Preliminary Examination 2026",
        hint_category="advertisement",
        hint_date="2026-12-30",
    )
    summary = NoticeSummary(
        category="advertisement",
        notification_title="Combined Competitive Prelim Exam 2026",
        one_line_summary="Online applications invited for CCE 2026.",
        detailed_summary="Details.",
        highlights=["CCE 2026"],
    )

    assert notifier.send_notice(notice, summary) is True
    sent = captured["json"]
    assert isinstance(sent, dict)
    msg = sent["message"]
    assert msg["condition"] == (
        "'site_jkpsc_advertisement' in topics || "
        "('all_sites' in topics && 'cat_advertisement' in topics)"
    )
    assert msg["data"]["group_key"] == "in.suneha.app.SITE_jkpsc"
    assert msg["notification"]["title"] == "JKPSC • Combined Competitive Prelim Exam 2026"
    assert msg["data"]["title"] == "JKPSC • Combined Competitive Prelim Exam 2026"


def test_get_adapters_supports_csv_and_skips_partial_unknowns() -> None:
    adapters = get_adapters(["jkssb_whatsnew,jkssb_advertisements", "jkssb_whatsnew"])
    assert [a.source_id for a in adapters] == ["jkssb_whatsnew", "jkssb_advertisements"]

    partial = get_adapters(["jkssb_whatsnew,unregistered_future_source"])
    assert [a.source_id for a in partial] == ["jkssb_whatsnew"]

    with pytest.raises(ValueError, match="Unknown source"):
        get_adapters(["completely_unknown_source"])
