from __future__ import annotations

from abc import ABC, abstractmethod

import httpx

from suneha_scraper.models import ScrapedNotice


class SourceAdapter(ABC):
    """Base contract for portal scrapers. Add new websites by subclassing this."""

    source_id: str
    site_key: str
    url: str
    max_scan_items: int = 40
    requires_indian_ip: bool = False

    def resolve_live_url(self, http: httpx.Client) -> str:
        """Return the live listing URL to fetch (allows year-rollover feeds to follow nav links)."""
        return self.url

    @abstractmethod
    def parse(self, html: str) -> list[ScrapedNotice]:
        """Parse fetched HTML and return notices in newest-first order."""

    def enrich_and_discover(
        self,
        http: httpx.Client,
        parsed_items: list[ScrapedNotice],
        known_ids: set[str],
        since_date: str | None,
        backfill_sequential: bool = False,
    ) -> list[ScrapedNotice]:
        """Optional hook to enrich undated items or probe sequential archive IDs via HTTP HEAD."""
        return parsed_items
