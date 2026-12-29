from __future__ import annotations

import json
import logging

import httpx
from google.auth.transport.requests import Request as GoogleAuthRequest
from google.oauth2 import service_account

from suneha_scraper.models import CATEGORY_TO_ANDROID_CHANNEL, NoticeSummary, ScrapedNotice

logger = logging.getLogger(__name__)

FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"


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

    def send_notice(self, notice: ScrapedNotice, summary: NoticeSummary) -> bool:
        """Broadcast to topic `site_<site_key>_<category>` with Android grouping metadata."""
        topic = f"site_{notice.site_key}_{summary.category}"
        channel_id = CATEGORY_TO_ANDROID_CHANNEL.get(summary.category, "suneha_general")
        group_key = f"suneha_{notice.site_key}_{summary.category}"

        payload = {
            "message": {
                "topic": topic,
                "notification": {
                    "title": summary.notification_title,
                    "body": summary.one_line_summary,
                },
                "android": {
                    "priority": "high",
                    "notification": {
                        "channel_id": channel_id,
                        "tag": notice.id,
                    },
                },
                "data": {
                    "notice_id": notice.id,
                    "site_key": notice.site_key,
                    "category": summary.category,
                    "channel_id": channel_id,
                    "group_key": group_key,
                    "title": summary.notification_title,
                    "body": summary.one_line_summary,
                    "advt_number": summary.advt_number or "",
                    "apply_end_date": summary.apply_end_date or "",
                    "official_url": notice.official_url,
                },
            }
        }

        try:
            resp = httpx.post(
                self._endpoint,
                json=payload,
                headers={"Authorization": f"Bearer {self._access_token()}"},
                timeout=15.0,
            )
            resp.raise_for_status()
            logger.info("Sent FCM push for %s to topic '%s'", notice.id, topic)
            return True
        except httpx.HTTPError as exc:
            logger.error("FCM send failed for %s: %s", notice.id, exc)
            return False
