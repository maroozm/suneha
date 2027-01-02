from __future__ import annotations

import logging

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkpsc import JkpscHomepageAdapter
from suneha_scraper.adapters.jkssb import JkssbAdvertisementsAdapter, JkssbWhatsNewAdapter
from suneha_scraper.adapters.ju import (
    JuAnnouncementsAdapter,
    JuCoeExamsAdapter,
    JuNonTeachingJobsAdapter,
    JuStudentNotificationsAdapter,
    JuTeachingJobsAdapter,
)

logger = logging.getLogger(__name__)

ADAPTER_REGISTRY: dict[str, type[SourceAdapter]] = {
    JkssbWhatsNewAdapter.source_id: JkssbWhatsNewAdapter,
    JkssbAdvertisementsAdapter.source_id: JkssbAdvertisementsAdapter,
    JkpscHomepageAdapter.source_id: JkpscHomepageAdapter,
    JuAnnouncementsAdapter.source_id: JuAnnouncementsAdapter,
    JuStudentNotificationsAdapter.source_id: JuStudentNotificationsAdapter,
    JuCoeExamsAdapter.source_id: JuCoeExamsAdapter,
    JuNonTeachingJobsAdapter.source_id: JuNonTeachingJobsAdapter,
    JuTeachingJobsAdapter.source_id: JuTeachingJobsAdapter,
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
