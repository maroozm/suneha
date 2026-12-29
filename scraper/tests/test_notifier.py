from __future__ import annotations

from suneha_scraper.notifier import build_fcm_message_payload


def test_build_fcm_topic_payload_matches_android_contract() -> None:
    payload = build_fcm_message_payload(
        notice_id="abc123def4567890",
        site_key="jkssb",
        category="advertisement",
        title="JKSSB Advt 17/2026: 187 Posts",
        body="Apply online from 30 Jan to 28 Feb 2027.",
        advt_number="17 of 2026",
        apply_end_date="2027-02-28",
        official_url="https://jkssb.nic.in/Pdf/Advertisement_17OF2026_28122026.pdf",
    )

    msg = payload["message"]
    assert msg["topic"] == "site_jkssb_advertisement"
    assert "token" not in msg
    assert msg["android"]["priority"] == "high"
    assert msg["android"]["notification"]["channel_id"] == "suneha_advertisements"
    assert msg["android"]["notification"]["tag"] == "abc123def4567890"
    assert msg["data"] == {
        "notice_id": "abc123def4567890",
        "site_key": "jkssb",
        "category": "advertisement",
        "channel_id": "suneha_advertisements",
        "group_key": "suneha_jkssb_advertisement",
        "title": "JKSSB Advt 17/2026: 187 Posts",
        "body": "Apply online from 30 Jan to 28 Feb 2027.",
        "advt_number": "17 of 2026",
        "apply_end_date": "2027-02-28",
        "official_url": "https://jkssb.nic.in/Pdf/Advertisement_17OF2026_28122026.pdf",
    }


def test_build_fcm_token_payload_targets_single_device() -> None:
    payload = build_fcm_message_payload(
        notice_id="abc123def4567890",
        site_key="jkssb",
        category="selection_list",
        title="Final Selection List",
        body="Stock Assistant final selection list released.",
        token="fcm-device-token-xyz",
    )

    msg = payload["message"]
    assert msg["token"] == "fcm-device-token-xyz"
    assert "topic" not in msg
    assert msg["android"]["notification"]["channel_id"] == "suneha_results"
    assert msg["data"]["channel_id"] == "suneha_results"
    assert msg["data"]["group_key"] == "suneha_jkssb_selection_list"
