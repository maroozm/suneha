from __future__ import annotations

import json
import logging
from typing import Any

import httpx
from google.auth.transport.requests import Request as GoogleAuthRequest
from google.oauth2 import service_account

from suneha_scraper.models import CATEGORY_TO_ANDROID_CHANNEL, NoticeSummary, ScrapedNotice

logger = logging.getLogger(__name__)

FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"


def _build_push_title(notice: ScrapedNotice, summary: NoticeSummary) -> str:
    """Prefix clean notice titles with `<SITE_KEY> • ` for lock-screen push alerts."""
    clean_title = summary.notification_title.strip()
    clean_site = notice.site_key.strip()
    if not clean_site or clean_title.lower().startswith(clean_site.lower()):
        return clean_title
    return f"{clean_site.upper()} • {clean_title}"


def build_fcm_message_payload(
    *,
    notice_id: str,
    site_key: str,
    category: str,
    title: str,
    body: str,
    advt_number: str | None = None,
    apply_end_date: str | None = None,
    official_url: str = "",
    topic: str | None = None,
    token: str | None = None,
) -> dict[str, Any]:
    """Construct an FCM HTTP v1 payload compatible with SunehaMessagingService."""
    if not topic and not token:
        topic = f"site_{site_key}_{category}"

    channel_id = CATEGORY_TO_ANDROID_CHANNEL.get(category, "suneha_general")
    group_key = f"suneha_{site_key}_{category}"

    message: dict[str, Any] = {
        "notification": {
            "title": title,
            "body": body,
        },
        "android": {
            "priority": "high",
            "notification": {
                "channel_id": channel_id,
                "tag": notice_id,
            },
        },
        "data": {
            "notice_id": notice_id,
            "site_key": site_key,
            "category": category,
            "channel_id": channel_id,
            "group_key": group_key,
            "title": title,
            "body": body,
            "advt_number": advt_number or "",
            "apply_end_date": apply_end_date or "",
            "official_url": official_url,
        },
    }
    if token:
        message["token"] = token
    else:
        message["topic"] = topic
    return {"message": message}


class FcmNotifier:
    """Sends topic-based push notifications via FCM HTTP v1 API."""

    def __init__(self, service_account_json: str) -> None:
        info = json.loads(service_account_json)
        self._project_id: str = info["project_id"]
        self._credentials = service_account.Credentials.from_service_account_info(
            info,
            scopes=[FCM_SCOPE],
        )
        self._endpoint = f"https://fcm.googleapis.com/v1/projects/{self._project_id}/messages:send"

    def _access_token(self) -> str:
        if not self._credentials.valid or self._credentials.expired:
            self._credentials.refresh(GoogleAuthRequest())
        assert self._credentials.token is not None
        return self._credentials.token

    def _post_payload(self, payload: dict[str, Any], label: str) -> bool:
        try:
            resp = httpx.post(
                self._endpoint,
                json=payload,
                headers={"Authorization": f"Bearer {self._access_token()}"},
                timeout=15.0,
            )
            resp.raise_for_status()
            logger.info("Sent FCM push for %s", label)
            return True
        except httpx.HTTPError as exc:
            logger.error("FCM send failed for %s: %s", label, exc)
            return False

    def send_notice(self, notice: ScrapedNotice, summary: NoticeSummary) -> bool:
        """Broadcast to topic `site_<site_key>_<category>` with Android grouping metadata."""
        topic = f"site_{notice.site_key}_{summary.category}"
        payload = build_fcm_message_payload(
            notice_id=notice.id,
            site_key=notice.site_key,
            category=summary.category,
            title=_build_push_title(notice, summary),
            body=summary.one_line_summary,
            advt_number=summary.advt_number,
            apply_end_date=summary.apply_end_date,
            official_url=notice.official_url,
            topic=topic,
        )
        return self._post_payload(payload, f"{notice.id} to topic '{topic}'")

    def send_test_push(
        self,
        *,
        notice_id: str,
        title: str,
        body: str,
        category: str = "advertisement",
        site_key: str = "jkssb",
        official_url: str = "",
        topic: str | None = None,
        token: str | None = None,
    ) -> bool:
        """Send a single verification push to a topic or device token."""
        target = f"token '{token[:12]}...'" if token else f"topic '{topic or f'site_{site_key}_{category}'}'"
        payload = build_fcm_message_payload(
            notice_id=notice_id,
            site_key=site_key,
            category=category,
            title=title,
            body=body,
            official_url=official_url,
            topic=topic,
            token=token,
        )
        return self._post_payload(payload, f"test notice {notice_id} to {target}")
