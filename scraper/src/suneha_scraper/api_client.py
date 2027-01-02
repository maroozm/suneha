from __future__ import annotations

from dataclasses import dataclass
from typing import Any

import httpx

from suneha_scraper.models import NoticeSummary, PdfInspection, ScrapedNotice


@dataclass(frozen=True)
class KnownNoticeState:
    id: str
    official_url: str
    has_cached_pdf: bool
    pdf_sha256: str | None
    pdf_last_modified: str | None
    notified_at: str | None
    ai_summarized: bool
    removed_at: str | None = None


@dataclass(frozen=True)
class AuditNoticeItem:
    id: str
    site_key: str
    source_id: str
    official_url: str
    issued_date: str | None
    discovered_at: str | None
    has_cached_pdf: bool
    missing_checks: int
    last_verified_at: str | None


@dataclass(frozen=True)
class SourceSyncState:
    source_id: str
    site_key: str
    last_modified_header: str | None
    last_etag: str | None
    known_by_id: dict[str, KnownNoticeState]
    enabled: bool = True


class SunehaApiClient:
    """Authenticated client for the Cloudflare Worker /internal/* ingest API."""

    def __init__(self, base_url: str, ingest_key: str, timeout: float = 30.0) -> None:
        if not base_url or not ingest_key:
            raise ValueError("SUNEHA_API_URL and SUNEHA_INGEST_KEY must be set for sync mode.")
        self._base_url = base_url.rstrip("/")
        self._client = httpx.Client(
            base_url=self._base_url,
            timeout=httpx.Timeout(timeout, connect=15.0),
            headers={"Authorization": f"Bearer {ingest_key}"},
        )

    def close(self) -> None:
        self._client.close()

    def get_source_state(self, source_id: str) -> SourceSyncState:
        resp = self._client.get(f"/internal/sources/{source_id}")
        resp.raise_for_status()
        data = resp.json()
        src = data["source"]
        known: dict[str, KnownNoticeState] = {}
        for row in data.get("known_notices", []):
            known[row["id"]] = KnownNoticeState(
                id=row["id"],
                official_url=row["official_url"],
                has_cached_pdf=bool(row.get("pdf_r2_key")),
                pdf_sha256=row.get("pdf_sha256"),
                pdf_last_modified=row.get("pdf_last_modified"),
                notified_at=row.get("notified_at"),
                ai_summarized=bool(row.get("ai_summarized")),
                removed_at=row.get("removed_at"),
            )
        raw_enabled = src.get("enabled")
        return SourceSyncState(
            source_id=src["id"],
            site_key=src["site_key"],
            last_modified_header=src.get("last_modified_header"),
            last_etag=src.get("last_etag"),
            known_by_id=known,
            enabled=True if raw_enabled is None else bool(raw_enabled),
        )

    def upload_pdf(
        self,
        r2_key: str,
        pdf_bytes: bytes,
        sha256: str,
        official_url: str,
    ) -> None:
        resp = self._client.put(
            f"/internal/pdfs/{r2_key}",
            content=pdf_bytes,
            headers={
                "Content-Type": "application/pdf",
                "X-PDF-SHA256": sha256,
                "X-Official-URL": official_url,
            },
            timeout=httpx.Timeout(90.0, connect=15.0),
        )
        resp.raise_for_status()

    def upsert_notice(
        self,
        notice: ScrapedNotice,
        summary: NoticeSummary,
        pdf: PdfInspection | None = None,
        r2_key: str | None = None,
        ai_summarized: bool = False,
        ai_model: str | None = None,
        mark_notified: bool = False,
        clear_pdf: bool = False,
    ) -> None:
        payload: dict[str, Any] = {
            "id": notice.id,
            "site_key": notice.site_key,
            "source_id": notice.source_id,
            "official_url": notice.official_url,
            "raw_title": notice.raw_title,
            "category": summary.category,
            "advt_number": summary.advt_number,
            "issued_date": summary.issued_date,
            "apply_start_date": summary.apply_start_date,
            "apply_end_date": summary.apply_end_date,
            "event_date": summary.event_date,
            "total_posts": summary.total_posts,
            "fee_summary": summary.fee_summary,
            "departments": summary.departments,
            "qualifications": summary.qualifications,
            "cadres": summary.cadres,
            "notification_title": summary.notification_title,
            "one_line_summary": summary.one_line_summary,
            "detailed_summary": summary.detailed_summary,
            "highlights": summary.highlights,
            "ai_summarized": ai_summarized,
            "ai_model": ai_model if ai_summarized else None,
            "pdf_r2_key": r2_key,
            "pdf_sha256": pdf.sha256 if pdf else None,
            "pdf_last_modified": pdf.last_modified if pdf else None,
            "pdf_size_bytes": pdf.size_bytes if pdf else None,
            "pdf_page_count": pdf.page_count if pdf else None,
            "pdf_is_scanned": pdf.is_scanned if pdf else False,
            "clear_pdf": clear_pdf,
            "mark_notified": mark_notified,
        }
        resp = self._client.post("/internal/notices", json=payload)
        resp.raise_for_status()

    def prune_cached_pdfs(
        self,
        on_or_before: str | None = None,
        *,
        retention_days: int | None = None,
    ) -> dict[str, Any]:
        payload: dict[str, Any] = {}
        if on_or_before:
            payload["on_or_before"] = on_or_before
        if retention_days is not None:
            payload["retention_days"] = retention_days
        resp = self._client.post(
            "/internal/pdfs/prune",
            json=payload,
            timeout=httpx.Timeout(90.0, connect=15.0),
        )
        resp.raise_for_status()
        return resp.json()

    def get_recent_notices_for_audit(
        self,
        days: int = 15,
        site: str | None = None,
        limit: int = 500,
    ) -> list[AuditNoticeItem]:
        params: dict[str, Any] = {"days": days, "limit": limit}
        if site:
            params["site"] = site
        resp = self._client.get("/internal/notices/recent-audit", params=params)
        resp.raise_for_status()
        data = resp.json()
        items: list[AuditNoticeItem] = []
        for row in data.get("items", []):
            items.append(
                AuditNoticeItem(
                    id=row["id"],
                    site_key=row["site_key"],
                    source_id=row["source_id"],
                    official_url=row["official_url"],
                    issued_date=row.get("issued_date"),
                    discovered_at=row.get("discovered_at"),
                    has_cached_pdf=bool(row.get("pdf_r2_key")),
                    missing_checks=int(row.get("missing_checks") or 0),
                    last_verified_at=row.get("last_verified_at"),
                )
            )
        return items

    def submit_audit_results(
        self,
        results: list[dict[str, str]],
        confirm_threshold: int = 2,
    ) -> dict[str, Any]:
        resp = self._client.post(
            "/internal/notices/audit-results",
            json={
                "results": results,
                "confirm_threshold": confirm_threshold,
            },
            timeout=httpx.Timeout(90.0, connect=15.0),
        )
        resp.raise_for_status()
        return resp.json()

    def claim_notification(self, notice_id: str, *, force: bool = False) -> bool:
        """Atomically claim notification delivery in D1 so concurrent runs never double-push."""
        resp = self._client.post(
            f"/internal/notices/{notice_id}/claim-notify",
            json={"force": force},
        )
        if resp.status_code == 404:
            # Backward-compatible fallback against older Worker versions before deploy
            self.mark_notified(notice_id)
            return True
        resp.raise_for_status()
        return bool(resp.json().get("claimed", False))

    def release_notification(self, notice_id: str) -> None:
        """Release a claimed notification slot if FCM delivery failed so the next run retries."""
        resp = self._client.post(f"/internal/notices/{notice_id}/release-notify")
        if resp.status_code == 404:
            return
        resp.raise_for_status()

    def mark_notified(self, notice_id: str) -> None:
        resp = self._client.post(f"/internal/notices/{notice_id}/notified")
        resp.raise_for_status()

    def record_sync_status(
        self,
        source_id: str,
        started_at: str,
        status: str,
        last_modified_header: str | None = None,
        last_etag: str | None = None,
        last_content_length: int | None = None,
        items_found: int = 0,
        items_new: int = 0,
        items_updated: int = 0,
        error_message: str | None = None,
    ) -> None:
        payload = {
            "started_at": started_at,
            "status": status,
            "last_modified_header": last_modified_header,
            "last_etag": last_etag,
            "last_content_length": last_content_length,
            "items_found": items_found,
            "items_new": items_new,
            "items_updated": items_updated,
            "error_message": error_message,
        }
        resp = self._client.post(f"/internal/sources/{source_id}/sync-status", json=payload)
        resp.raise_for_status()
