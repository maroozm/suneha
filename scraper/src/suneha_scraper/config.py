from __future__ import annotations

import os
from dataclasses import dataclass

from dotenv import load_dotenv


@dataclass(frozen=True)
class ScraperConfig:
    api_url: str
    ingest_key: str
    gemini_api_key: str | None
    gemini_model: str
    gemini_call_delay_seconds: float
    fcm_service_account_json: str | None
    max_new_per_run: int
    max_pdf_bytes: int
    http_timeout_seconds: float
    request_delay_seconds: float

    @classmethod
    def from_env(cls) -> ScraperConfig:
        load_dotenv()
        max_pdf_mb = int(os.getenv("MAX_PDF_MB", "45"))
        return cls(
            api_url=os.getenv("SUNEHA_API_URL", "").rstrip("/"),
            ingest_key=os.getenv("SUNEHA_INGEST_KEY", "").strip(),
            gemini_api_key=os.getenv("GEMINI_API_KEY", "").strip() or None,
            gemini_model=os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip(),
            gemini_call_delay_seconds=float(os.getenv("GEMINI_CALL_DELAY_SECONDS", "4.0")),
            fcm_service_account_json=os.getenv("FCM_SERVICE_ACCOUNT_JSON", "").strip() or None,
            max_new_per_run=int(os.getenv("MAX_NEW_PER_RUN", "10")),
            max_pdf_bytes=max_pdf_mb * 1024 * 1024,
            http_timeout_seconds=float(os.getenv("HTTP_TIMEOUT_SECONDS", "30")),
            request_delay_seconds=float(os.getenv("REQUEST_DELAY_SECONDS", "0.5")),
        )
