from __future__ import annotations

from abc import ABC, abstractmethod

from suneha_scraper.models import ScrapedNotice


class SourceAdapter(ABC):
    """Base contract for portal scrapers. Add new websites by subclassing this."""

    source_id: str
    site_key: str
    url: str
    max_scan_items: int = 40

    @abstractmethod
    def parse(self, html: str) -> list[ScrapedNotice]:
        """Parse fetched HTML and return notices in newest-first order."""
