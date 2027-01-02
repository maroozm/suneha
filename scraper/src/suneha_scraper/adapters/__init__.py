from __future__ import annotations

import logging

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkhed import JkhedNotificationsAdapter, JkhedOrdersAdapter
from suneha_scraper.adapters.jkpsc import JkpscHomepageAdapter
from suneha_scraper.adapters.jksed import (
    JksedCircularsAdapter,
    JksedHomeFlashAdapter,
    JksedNotificationsAdapter,
    JksedOrdersAdapter,
)
from suneha_scraper.adapters.jkssb import JkssbAdvertisementsAdapter, JkssbWhatsNewAdapter

logger = logging.getLogger(__name__)

ADAPTER_REGISTRY: dict[str, type[SourceAdapter]] = {
    JkssbWhatsNewAdapter.source_id: JkssbWhatsNewAdapter,
    JkssbAdvertisementsAdapter.source_id: JkssbAdvertisementsAdapter,
    JkpscHomepageAdapter.source_id: JkpscHomepageAdapter,
    JkhedNotificationsAdapter.source_id: JkhedNotificationsAdapter,
    JkhedOrdersAdapter.source_id: JkhedOrdersAdapter,
    JksedOrdersAdapter.source_id: JksedOrdersAdapter,
    JksedNotificationsAdapter.source_id: JksedNotificationsAdapter,
    JksedCircularsAdapter.source_id: JksedCircularsAdapter,
    JksedHomeFlashAdapter.source_id: JksedHomeFlashAdapter,
}


def _normalize_source_ids(source_ids: list[str] | None) -> list[str]:
    if not source_ids:
        return []
    expanded: list[str] = []
    seen: set[str] = set()
    for raw in source_ids:
        for part in raw.split(","):
            cleaned = part.strip()
            if cleaned and cleaned not in seen:
                seen.add(cleaned)
                expanded.append(cleaned)
    return expanded


def get_adapters(source_ids: list[str] | None = None) -> list[SourceAdapter]:
    normalized = _normalize_source_ids(source_ids)
    if not normalized:
        return [cls() for cls in ADAPTER_REGISTRY.values()]

    adapters: list[SourceAdapter] = []
    unknown: list[str] = []
    for sid in normalized:
        cls = ADAPTER_REGISTRY.get(sid)
        if cls is None:
            unknown.append(sid)
            continue
        adapters.append(cls())

    if unknown and not adapters:
        valid = ", ".join(sorted(ADAPTER_REGISTRY))
        bad = ", ".join(unknown)
        raise ValueError(f"Unknown source '{bad}'. Available sources: {valid}")
    if unknown:
        logger.warning(
            "Skipping unregistered source_id(s): %s (continuing with %d valid adapter(s))",
            ", ".join(unknown),
            len(adapters),
        )
    return adapters


def site_requires_indian_ip(site_key: str) -> bool:
    """Return True if any registered adapter for `site_key` requires an Indian IP/relay."""
    normalized = site_key.strip().lower()
    if not normalized:
        return False
    return any(
        cls.site_key.lower() == normalized and bool(cls.requires_indian_ip)
        for cls in ADAPTER_REGISTRY.values()
    )
