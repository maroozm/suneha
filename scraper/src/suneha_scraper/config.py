from __future__ import annotations

import os
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

from dotenv import load_dotenv

DEFAULT_PDF_CACHE_AFTER_DATE = "2026-12-29"
DEFAULT_MIN_NOTICE_DATE = "2025-12-01"
DEFAULT_PDF_RETENTION_DAYS = 14
DEFAULT_NOTICE_AUDIT_DAYS = 15


def normalize_cutoff_date(raw: str | None) -> str | None:
    """Normalize a YYYY-MM-DD cutoff string; 'none'/'all'/'' disables the cutoff."""
    if raw is None:
        return None
    cleaned = raw.strip()
    if not cleaned or cleaned.lower() in {"none", "all", "off", "false"}:
        return None
    return cleaned[:10]


def is_cutoff_disabled(raw: str | None) -> bool:
    """Return True when the caller explicitly requested disabling PDF caching cutoffs."""
    if raw is None:
        return False
    return raw.strip().lower() in {"none", "all", "off", "false"}


def resolve_effective_pdf_cutoff(
    explicit_cutoff: str | None,
    retention_days: int = DEFAULT_PDF_RETENTION_DAYS,
    today_iso: str | None = None,
) -> str | None:
    """Compute the effective YYYY-MM-DD cutoff combining any static floor and rolling retention.

    Notices must be issued strictly after the returned date to have their PDF mirrored in R2.
    Passing 'none'/'all'/'off'/'false' as `explicit_cutoff` explicitly disables the cutoff.
    """
    if is_cutoff_disabled(explicit_cutoff):
        return None

    normalized_explicit = normalize_cutoff_date(explicit_cutoff)
    rolling_cutoff: str | None = None
    if retention_days > 0:
        today_str = (today_iso or datetime.now(UTC).strftime("%Y-%m-%d"))[:10]
        today_dt = datetime.strptime(today_str, "%Y-%m-%d")
        rolling_cutoff = (today_dt - timedelta(days=retention_days)).strftime("%Y-%m-%d")

    if normalized_explicit and rolling_cutoff:
        return max(normalized_explicit, rolling_cutoff)
    return rolling_cutoff or normalized_explicit


def should_cache_pdf(
    notice_date: str | None,
    cache_after_date: str | None,
    today_iso: str | None = None,
) -> bool:
    """Return True only if the notice date is strictly after `cache_after_date`."""
    cutoff = normalize_cutoff_date(cache_after_date)
    if cutoff is None:
        return True
    effective_date = (
        notice_date[:10]
        if notice_date and len(notice_date) >= 10
        else (today_iso or datetime.now(UTC).strftime("%Y-%m-%d"))
    )
    return effective_date > cutoff


@dataclass(frozen=True)
class ScraperConfig:
    api_url: str
    ingest_key: str
    gemini_api_key: str | None
    gemini_model: str
    gemini_call_delay_seconds: float
    fcm_service_account_json: str | None
    pdf_cache_after_date: str | None
    min_notice_date: str | None
    max_new_per_run: int
    max_pdf_bytes: int
    http_timeout_seconds: float
    request_delay_seconds: float
    pdf_retention_days: int = DEFAULT_PDF_RETENTION_DAYS
    notice_audit_days: int = DEFAULT_NOTICE_AUDIT_DAYS
    india_http_proxy: str | None = None
    india_relay_url: str | None = None
    india_relay_key: str | None = None

    @classmethod
    def from_env(cls) -> ScraperConfig:
        load_dotenv()
        max_pdf_mb = int(os.getenv("MAX_PDF_MB", "45"))
        raw_cutoff = os.getenv("PDF_CACHE_AFTER_DATE", DEFAULT_PDF_CACHE_AFTER_DATE)
        raw_min_date = os.getenv("MIN_NOTICE_DATE", DEFAULT_MIN_NOTICE_DATE)
        retention_days = max(0, int(os.getenv("PDF_RETENTION_DAYS", str(DEFAULT_PDF_RETENTION_DAYS))))
        audit_days = max(1, int(os.getenv("NOTICE_AUDIT_DAYS", str(DEFAULT_NOTICE_AUDIT_DAYS))))
        return cls(
            api_url=os.getenv("SUNEHA_API_URL", "").rstrip("/"),
            ingest_key=os.getenv("SUNEHA_INGEST_KEY", "").strip(),
            gemini_api_key=os.getenv("GEMINI_API_KEY", "").strip() or None,
            gemini_model=os.getenv("GEMINI_MODEL", "auto").strip() or "auto",
            gemini_call_delay_seconds=float(os.getenv("GEMINI_CALL_DELAY_SECONDS", "4.0")),
            fcm_service_account_json=os.getenv("FCM_SERVICE_ACCOUNT_JSON", "").strip() or None,
            pdf_cache_after_date=normalize_cutoff_date(raw_cutoff),
            min_notice_date=normalize_cutoff_date(raw_min_date),
            max_new_per_run=int(os.getenv("MAX_NEW_PER_RUN", "15")),
            max_pdf_bytes=max_pdf_mb * 1024 * 1024,
            http_timeout_seconds=float(os.getenv("HTTP_TIMEOUT_SECONDS", "30")),
            request_delay_seconds=float(os.getenv("REQUEST_DELAY_SECONDS", "0.5")),
            pdf_retention_days=retention_days,
            notice_audit_days=audit_days,
            india_http_proxy=os.getenv("INDIA_HTTP_PROXY", "").strip() or None,
            india_relay_url=os.getenv("INDIA_RELAY_URL", "").strip() or None,
            india_relay_key=os.getenv("INDIA_RELAY_KEY", "").strip() or None,
        )
