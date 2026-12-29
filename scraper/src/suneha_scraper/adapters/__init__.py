from __future__ import annotations

from suneha_scraper.adapters.base import SourceAdapter
from suneha_scraper.adapters.jkssb import JkssbAdvertisementsAdapter, JkssbWhatsNewAdapter

ADAPTER_REGISTRY: dict[str, type[SourceAdapter]] = {
    JkssbWhatsNewAdapter.source_id: JkssbWhatsNewAdapter,
    JkssbAdvertisementsAdapter.source_id: JkssbAdvertisementsAdapter,
}


def get_adapters(source_ids: list[str] | None = None) -> list[SourceAdapter]:
    if not source_ids:
        return [cls() for cls in ADAPTER_REGISTRY.values()]
    adapters: list[SourceAdapter] = []
    for sid in source_ids:
        if sid not in ADAPTER_REGISTRY:
            valid = ", ".join(sorted(ADAPTER_REGISTRY))
            raise ValueError(f"Unknown source '{sid}'. Available sources: {valid}")
        adapters.append(ADAPTER_REGISTRY[sid]())
    return adapters
