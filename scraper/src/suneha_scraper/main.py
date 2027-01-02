from __future__ import annotations

import argparse
import logging
import os
import sys
import time
from datetime import UTC, datetime, timedelta
from pathlib import Path

import httpx

from suneha_scraper.adapters import get_adapters, site_requires_indian_ip
from suneha_scraper.adapters.jkssb import filter_notices_since
from suneha_scraper.api_client import AuditNoticeItem, SunehaApiClient
from suneha_scraper.config import (
    ScraperConfig,
    normalize_cutoff_date,
    resolve_effective_pdf_cutoff,
    should_cache_pdf,
)
from suneha_scraper.http_client import (
    create_http_client,
    download_pdf,
    fetch_page,
    head_pdf_metadata,
    probe_pdf_liveness,
)
from suneha_scraper.models import ScrapedNotice
from suneha_scraper.notifier import FcmNotifier
from suneha_scraper.pdf_utils import inspect_pdf
from suneha_scraper.summarizer import GeminiSummarizer, build_fallback_summary

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)
logger = logging.getLogger("suneha_scraper")


def _r2_key_for(site_key: str, notice_id: str, issued_date: str | None) -> str:
    year = (
        issued_date[:4]
        if issued_date and len(issued_date) >= 4
        else datetime.now(UTC).strftime("%Y")
    )
    return f"{site_key}/{year}/{notice_id}.pdf"


def run_dry_run(
    config: ScraperConfig,
    source_ids: list[str] | None,
    limit: int,
    do_download: bool,
    do_summarize: bool,
    since_date: str | None = None,
    cache_pdfs_after: str | None = None,
) -> int:
    adapters = get_adapters(source_ids)
    today_iso = datetime.now(UTC).strftime("%Y-%m-%d")
    effective_cutoff = (
        normalize_cutoff_date(cache_pdfs_after)
        if cache_pdfs_after is not None
        else resolve_effective_pdf_cutoff(
            config.pdf_cache_after_date,
            config.pdf_retention_days,
            today_iso,
        )
    )
    effective_since = (
        normalize_cutoff_date(since_date)
        if since_date is not None
        else config.min_notice_date
    )

    summarizer = (
        GeminiSummarizer(
            config.gemini_api_key,
            config.gemini_model,
            call_delay_seconds=config.gemini_call_delay_seconds,
        )
        if (do_summarize and config.gemini_api_key)
        else None
    )
    if do_summarize and not summarizer:
        logger.warning("GEMINI_API_KEY not set — falling back to deterministic summaries.")

    with (
        create_http_client(config.http_timeout_seconds) as default_http,
        create_http_client(
            config.http_timeout_seconds,
            proxy_url=config.india_http_proxy,
            relay_url=config.india_relay_url,
            relay_key=config.india_relay_key,
        ) as india_http,
    ):
        for adapter in adapters:
            http = india_http if adapter.requires_indian_ip else default_http
            if since_date is not None or limit > adapter.max_scan_items:
                adapter.max_scan_items = max(
                    adapter.max_scan_items,
                    limit + 50,
                    800 if since_date else 0,
                )
            logger.info("Fetching %s (%s)...", adapter.source_id, adapter.url)
            page = fetch_page(http, adapter.url)
            assert page.html is not None
            items = adapter.parse(page.html)
            items = adapter.enrich_and_discover(
                http=http,
                parsed_items=items,
                known_ids=set(),
                since_date=effective_since,
                backfill_sequential=bool(since_date is not None),
            )
            if effective_since:
                items = filter_notices_since(items, effective_since)
            logger.info(
                "%s: parsed %d notices (since=%s, pdf_cache_after=%s, Last-Modified: %s)",
                adapter.source_id,
                len(items),
                effective_since or "none",
                effective_cutoff or "none",
                page.last_modified,
            )
            for idx, item in enumerate(items[:limit], start=1):
                will_cache = should_cache_pdf(item.hint_date, effective_cutoff, today_iso)
                print(
                    f"  [{idx}] id={item.id} cat={item.hint_category} "
                    f"date={item.hint_date} cache_pdf={will_cache} | {item.raw_title[:85]}"
                )
                print(f"      url={item.official_url}")
                if (do_download or do_summarize) and will_cache:
                    dl = download_pdf(http, item.official_url, max_bytes=config.max_pdf_bytes)
                    pdf = inspect_pdf(dl.data, last_modified=dl.last_modified)
                    print(
                        f"      pdf: {pdf.size_bytes // 1024} KB, {pdf.page_count} pages, "
                        f"scanned={pdf.is_scanned}, sha256={pdf.sha256[:12]}"
                    )
                    if summarizer:
                        summary, used_ai = summarizer.summarize(item, pdf)
                        print(
                            f"      ai={used_ai} model={summarizer.last_used_model} "
                            f"title={summary.notification_title}"
                        )
                        print(f"      summary={summary.one_line_summary}")
                        print(
                            f"      dates: issued={summary.issued_date} "
                            f"apply={summary.apply_start_date}..{summary.apply_end_date} "
                            f"event={summary.event_date} "
                            f"posts={summary.total_posts}"
                        )
                    time.sleep(config.request_delay_seconds)
                elif do_summarize and not will_cache:
                    summary = build_fallback_summary(item, pdf=None)
                    print(f"      metadata-only fallback title={summary.notification_title}")
    return 0


def run_sync(
    config: ScraperConfig,
    source_ids: list[str] | None,
    seed: bool,
    limit: int | None,
    force: bool,
    send_notifications: bool,
    since_date: str | None = None,
    cache_pdfs_after: str | None = None,
    prune_pdfs_through: str | None = None,
) -> int:
    adapters = get_adapters(source_ids)
    api = SunehaApiClient(config.api_url, config.ingest_key, timeout=config.http_timeout_seconds)
    today_iso = datetime.now(UTC).strftime("%Y-%m-%d")
    effective_cutoff = (
        normalize_cutoff_date(cache_pdfs_after)
        if cache_pdfs_after is not None
        else resolve_effective_pdf_cutoff(
            config.pdf_cache_after_date,
            config.pdf_retention_days,
            today_iso,
        )
    )
    effective_since = (
        normalize_cutoff_date(since_date)
        if since_date is not None
        else config.min_notice_date
    )

    summarizer = (
        GeminiSummarizer(
            config.gemini_api_key,
            config.gemini_model,
            call_delay_seconds=config.gemini_call_delay_seconds,
        )
        if config.gemini_api_key
        else None
    )
    notifier = (
        FcmNotifier(config.fcm_service_account_json)
        if (send_notifications and not seed and config.fcm_service_account_json)
        else None
    )

    if not summarizer:
        logger.warning("GEMINI_API_KEY not set — storing deterministic fallback summaries.")
    if not seed and send_notifications and not notifier:
        logger.info("FCM_SERVICE_ACCOUNT_JSON not configured — skipping push notifications.")
    logger.info(
        "PDF caching policy: only cache PDFs strictly after %s (min_notice_date=%s)",
        effective_cutoff or "ALL_DATES",
        effective_since or "none",
    )

    max_per_source = (
        limit
        if limit is not None
        else (600 if since_date is not None else config.max_new_per_run)
    )
    ignore_conditional_headers = bool(force or since_date is not None)
    exit_code = 0

    try:
        if prune_pdfs_through:
            cutoff_to_prune = normalize_cutoff_date(prune_pdfs_through)
            if cutoff_to_prune:
                try:
                    prune_res = api.prune_cached_pdfs(cutoff_to_prune)
                    logger.info(
                        "Pruned %s cached R2 PDF(s) on or before %s",
                        prune_res.get("pruned", 0),
                        cutoff_to_prune,
                    )
                except Exception as exc:
                    logger.warning("Could not run /internal/pdfs/prune (%s) — continuing sync.", exc)

        # Track IDs processed in earlier sources during this run so overlapping feeds
        # (e.g. Whatsnew.html and Advertisement.html) don't re-summarize the same notice twice.
        processed_in_run: set[str] = set()
        in_github_actions = os.getenv("GITHUB_ACTIONS", "").lower() == "true"
        has_india_route = bool(
            (config.india_relay_url and config.india_relay_key) or config.india_http_proxy
        )

        with (
            create_http_client(config.http_timeout_seconds) as default_http,
            create_http_client(
                config.http_timeout_seconds,
                proxy_url=config.india_http_proxy,
                relay_url=config.india_relay_url,
                relay_key=config.india_relay_key,
                connect_timeout_seconds=8.0
                if (in_github_actions and not has_india_route)
                else 20.0,
            ) as india_http,
        ):
            for adapter in adapters:
                http = india_http if adapter.requires_indian_ip else default_http
                unproxied_gh_geofence = bool(
                    adapter.requires_indian_ip
                    and in_github_actions
                    and not has_india_route
                )
                if since_date is not None or max_per_source > adapter.max_scan_items:
                    adapter.max_scan_items = max(
                        adapter.max_scan_items,
                        max_per_source + 50,
                        800 if since_date is not None else 0,
                    )
                started_at = datetime.now(UTC).isoformat().replace("+00:00", "Z")
                try:
                    state = api.get_source_state(adapter.source_id)
                    if not source_ids and not state.enabled:
                        logger.info(
                            "%s: disabled in D1 (enabled=0) — skipping scheduled sync.",
                            adapter.source_id,
                        )
                        continue
                    try:
                        page = fetch_page(
                            http,
                            adapter.url,
                            last_modified=None
                            if ignore_conditional_headers
                            else state.last_modified_header,
                            etag=None if ignore_conditional_headers else state.last_etag,
                            retries=1 if unproxied_gh_geofence else 3,
                        )
                    except RuntimeError as fetch_exc:
                        if unproxied_gh_geofence:
                            logger.warning(
                                "%s: unreachable from non-Indian GitHub Actions runner (%s). "
                                "Set INDIA_HTTP_PROXY secret or run from an Indian host/runner — skipping without failing run.",
                                adapter.source_id,
                                fetch_exc,
                            )
                            continue
                        raise

                    if page.not_modified:
                        logger.info("%s: 304 Not Modified — skipping.", adapter.source_id)
                        api.record_sync_status(
                            source_id=adapter.source_id,
                            started_at=started_at,
                            status="not_modified",
                            last_modified_header=page.last_modified,
                            last_etag=page.etag,
                            last_content_length=page.content_length,
                        )
                        continue

                    assert page.html is not None
                    raw_items = adapter.parse(page.html)
                    if not raw_items:
                        raise RuntimeError(
                            f"Parser returned 0 items for {adapter.url} — possible layout change."
                        )
                    raw_items = adapter.enrich_and_discover(
                        http=http,
                        parsed_items=raw_items,
                        known_ids=set(state.known_by_id.keys()),
                        since_date=effective_since,
                        backfill_sequential=bool(
                            since_date is not None or len(state.known_by_id) == 0
                        ),
                    )
                    items = (
                        filter_notices_since(raw_items, effective_since)
                        if effective_since
                        else raw_items
                    )

                    items_new = 0
                    items_updated = 0
                    processed = 0
                    metadata_only_queue: list[tuple[ScrapedNotice, bool]] = []

                    for idx, item in enumerate(items):
                        if processed + len(metadata_only_queue) >= max_per_source:
                            logger.info(
                                "%s: reached max_per_source=%d, deferring remaining items to next run.",
                                adapter.source_id,
                                max_per_source,
                            )
                            break

                        if item.id in processed_in_run:
                            continue

                        existing = state.known_by_id.get(item.id)
                        want_pdf_cache = should_cache_pdf(
                            item.hint_date, effective_cutoff, today_iso
                        )

                        # Path A: Pre-cutoff / historical notice -> metadata + official portal link only
                        if not want_pdf_cache:
                            needs_resummarize = bool(
                                existing is not None
                                and not existing.ai_summarized
                                and summarizer
                                and force
                            )
                            needs_pdf_uncache = bool(
                                existing is not None
                                and existing.has_cached_pdf
                                and prune_pdfs_through
                            )
                            needs_restore = bool(
                                existing is not None and existing.removed_at is not None
                            )
                            if existing is not None and not (
                                needs_resummarize or needs_pdf_uncache or needs_restore
                            ):
                                continue
                            metadata_only_queue.append((item, existing is not None))
                            processed_in_run.add(item.id)
                            continue

                        # Path B: Post-cutoff notice (> effective cutoff) -> full PDF download + R2 cache
                        is_update = False
                        needs_restore = bool(
                            existing is not None and existing.removed_at is not None
                        )
                        needs_resummarize = bool(
                            existing is not None
                            and (
                                needs_restore
                                or ((not existing.ai_summarized or not existing.has_cached_pdf) and force)
                            )
                        )

                        if existing is not None and not needs_resummarize:
                            # Only check the top 10 existing items for silent PDF overwrites,
                            # and only when a prior PDF Last-Modified baseline was recorded
                            # (avoids re-downloading backfilled or 14-day R2-pruned notices).
                            if idx >= 10 or not existing.pdf_last_modified:
                                continue
                            remote_lm, _ = head_pdf_metadata(http, item.official_url)
                            if not remote_lm or remote_lm == existing.pdf_last_modified:
                                continue
                            is_update = True
                            logger.info(
                                "%s: detected changed PDF Last-Modified (%s -> %s) for %s",
                                adapter.source_id,
                                existing.pdf_last_modified,
                                remote_lm,
                                item.official_url,
                            )

                        dl = download_pdf(http, item.official_url, max_bytes=config.max_pdf_bytes)
                        pdf = inspect_pdf(dl.data, last_modified=dl.last_modified)

                        if (
                            existing is not None
                            and existing.pdf_sha256 == pdf.sha256
                            and existing.has_cached_pdf
                            and not needs_resummarize
                        ):
                            logger.info(
                                "%s: SHA-256 unchanged for %s; skipping.",
                                adapter.source_id,
                                item.id,
                            )
                            continue
                        if needs_resummarize:
                            is_update = True

                        if summarizer:
                            summary, ai_used = summarizer.summarize(item, pdf)
                        else:
                            summary, ai_used = build_fallback_summary(item, pdf), False

                        resolved_date = summary.issued_date or item.hint_date
                        if should_cache_pdf(resolved_date, effective_cutoff, today_iso):
                            r2_key: str | None = _r2_key_for(
                                item.site_key, item.id, resolved_date
                            )
                            if (
                                existing is None
                                or not existing.has_cached_pdf
                                or existing.pdf_sha256 != pdf.sha256
                            ):
                                assert r2_key is not None
                                api.upload_pdf(r2_key, pdf.data, pdf.sha256, item.official_url)
                            pdf_for_upsert = pdf
                            clear_pdf_flag = False
                        else:
                            r2_key = None
                            pdf_for_upsert = None
                            clear_pdf_flag = True

                        api.upsert_notice(
                            notice=item,
                            summary=summary,
                            pdf=pdf_for_upsert,
                            r2_key=r2_key,
                            ai_summarized=ai_used,
                            ai_model=summarizer.last_used_model
                            if (summarizer and ai_used)
                            else None,
                            mark_notified=seed,
                            clear_pdf=clear_pdf_flag,
                        )

                        processed_in_run.add(item.id)
                        if is_update:
                            items_updated += 1
                        else:
                            items_new += 1
                        processed += 1

                        if notifier and not seed:
                            if api.claim_notification(item.id, force=is_update):
                                if not notifier.send_notice(item, summary):
                                    api.release_notification(item.id)
                            else:
                                logger.info(
                                    "%s: notification for %s already claimed by another worker; skipping duplicate push.",
                                    adapter.source_id,
                                    item.id,
                                )

                        time.sleep(config.request_delay_seconds)

                    # Flush queued metadata-only historical notices in fast batches (no PDF downloads)
                    if metadata_only_queue:
                        only_notices = [pair[0] for pair in metadata_only_queue]
                        logger.info(
                            "%s: summarizing %d pre-cutoff notice(s) in metadata-only mode (no R2 PDF cache)...",
                            adapter.source_id,
                            len(only_notices),
                        )
                        if summarizer:
                            batch_summaries = summarizer.summarize_metadata_batch(only_notices)
                        else:
                            batch_summaries = {
                                n.id: (build_fallback_summary(n, pdf=None), None)
                                for n in only_notices
                            }

                        for item, was_existing in metadata_only_queue:
                            summary, model_used = batch_summaries[item.id]
                            is_historical_archive = bool(
                                (summary.issued_date or item.hint_date or today_iso) < today_iso
                            )
                            api.upsert_notice(
                                notice=item,
                                summary=summary,
                                pdf=None,
                                r2_key=None,
                                ai_summarized=model_used is not None,
                                ai_model=model_used,
                                mark_notified=bool(seed or is_historical_archive),
                                clear_pdf=bool(prune_pdfs_through),
                            )
                            if was_existing:
                                items_updated += 1
                            else:
                                items_new += 1
                            processed += 1

                            if notifier and not seed and not is_historical_archive:
                                if api.claim_notification(item.id, force=was_existing):
                                    if not notifier.send_notice(item, summary):
                                        api.release_notification(item.id)

                    api.record_sync_status(
                        source_id=adapter.source_id,
                        started_at=started_at,
                        status="ok",
                        last_modified_header=page.last_modified,
                        last_etag=page.etag,
                        last_content_length=page.content_length,
                        items_found=len(items),
                        items_new=items_new,
                        items_updated=items_updated,
                    )
                    logger.info(
                        "%s: sync ok (found=%d, new=%d, updated=%d)",
                        adapter.source_id,
                        len(items),
                        items_new,
                        items_updated,
                    )
                except Exception as exc:
                    exit_code = 1
                    logger.exception("%s: sync failed: %s", adapter.source_id, exc)
                    try:
                        api.record_sync_status(
                            source_id=adapter.source_id,
                            started_at=started_at,
                            status="error",
                            error_message=str(exc)[:500],
                        )
                    except Exception as report_exc:
                        logger.error("Failed to report sync error to API: %s", report_exc)
    finally:
        api.close()

    return exit_code


def run_maintain(
    config: ScraperConfig,
    *,
    audit_days: int,
    prune_days: int,
    confirm_threshold: int = 2,
    site: str | None = None,
    skip_audit: bool = False,
    skip_prune: bool = False,
    dry_run: bool = False,
) -> int:
    """Run daily notice maintenance:
    1. Verify official PDFs for recent notices (<= audit_days) are still live on official portals.
    2. Prune R2 cached PDF binaries older than prune_days while keeping D1 summaries and links.
    """
    api = SunehaApiClient(config.api_url, config.ingest_key, timeout=config.http_timeout_seconds)
    in_github_actions = os.getenv("GITHUB_ACTIONS", "").lower() == "true"
    has_india_route = bool(
        (config.india_relay_url and config.india_relay_key) or config.india_http_proxy
    )
    exit_code = 0

    try:
        if not skip_audit:
            try:
                recent_items = api.get_recent_notices_for_audit(days=audit_days, site=site)
            except Exception as exc:
                logger.exception("Failed to fetch recent notices for liveness audit: %s", exc)
                return 1

            logger.info(
                "Auditing %d recent active notice(s) from the last %d day(s) (confirm_threshold=%d, dry_run=%s)...",
                len(recent_items),
                audit_days,
                confirm_threshold,
                dry_run,
            )

            by_site: dict[str, list[AuditNoticeItem]] = {}
            for item in recent_items:
                by_site.setdefault(item.site_key.lower(), []).append(item)

            audit_results: list[dict[str, str]] = []
            counts = {"alive": 0, "missing": 0, "error": 0, "skipped_geofence": 0}

            with (
                create_http_client(config.http_timeout_seconds) as default_http,
                create_http_client(
                    config.http_timeout_seconds,
                    proxy_url=config.india_http_proxy,
                    relay_url=config.india_relay_url,
                    relay_key=config.india_relay_key,
                    connect_timeout_seconds=8.0
                    if (in_github_actions and not has_india_route)
                    else 20.0,
                ) as india_http,
            ):
                for site_key, site_items in by_site.items():
                    needs_india = site_requires_indian_ip(site_key)
                    if needs_india and in_github_actions and not has_india_route:
                        logger.warning(
                            "Skipping liveness audit for %d %s notice(s): no India relay/proxy configured in GitHub Actions.",
                            len(site_items),
                            site_key,
                        )
                        counts["skipped_geofence"] += len(site_items)
                        continue

                    http = india_http if needs_india else default_http
                    for item in site_items:
                        verdict = probe_pdf_liveness(http, item.official_url, site_key=site_key)
                        counts[verdict] += 1
                        audit_results.append({"id": item.id, "status": verdict})
                        if verdict == "missing":
                            logger.warning(
                                "Audit MISSING [%s] id=%s (prior_missing=%d, r2=%s) url=%s",
                                site_key,
                                item.id,
                                item.missing_checks,
                                item.has_cached_pdf,
                                item.official_url,
                            )
                        elif dry_run:
                            logger.info(
                                "Audit %s [%s] id=%s url=%s",
                                verdict.upper(),
                                site_key,
                                item.id,
                                item.official_url,
                            )
                        if config.request_delay_seconds > 0:
                            time.sleep(min(config.request_delay_seconds, 0.35))

            logger.info(
                "Audit probes finished: alive=%d, missing=%d, error=%d, skipped_geofence=%d",
                counts["alive"],
                counts["missing"],
                counts["error"],
                counts["skipped_geofence"],
            )

            if audit_results and not dry_run:
                try:
                    submit_res = api.submit_audit_results(
                        audit_results,
                        confirm_threshold=confirm_threshold,
                    )
                    logger.info("Audit results saved: %s", submit_res)
                except Exception as exc:
                    logger.exception("Failed to submit audit results: %s", exc)
                    exit_code = 1

        if not skip_prune and prune_days > 0:
            prune_cutoff = (
                datetime.now(UTC).date() - timedelta(days=prune_days)
            ).isoformat()
            if dry_run:
                logger.info(
                    "Dry-run: would prune R2 cached PDFs issued on or before %s (%d-day retention).",
                    prune_cutoff,
                    prune_days,
                )
            else:
                try:
                    prune_res = api.prune_cached_pdfs(on_or_before=prune_cutoff)
                    logger.info(
                        "Pruned %s cached R2 PDF(s) on or before %s (%d-day retention).",
                        prune_res.get("pruned", 0),
                        prune_cutoff,
                        prune_days,
                    )
                except Exception as exc:
                    logger.exception("Failed to prune expired R2 PDFs: %s", exc)
                    exit_code = 1
    finally:
        api.close()

    return exit_code


def run_test_push(
    config: ScraperConfig,
    service_account_path: str | None,
    notice_id: str | None,
    category: str | None,
    title: str | None,
    body: str | None,
    topic: str | None,
    token: str | None,
) -> int:
    sa_json = config.fcm_service_account_json
    if service_account_path:
        sa_json = Path(service_account_path).read_text(encoding="utf-8")
    if not sa_json:
        logger.error(
            "FCM credentials missing: set FCM_SERVICE_ACCOUNT_JSON or pass --service-account."
        )
        return 1

    resolved_id = notice_id
    resolved_category = category or "advertisement"
    resolved_title = title
    resolved_body = body
    official_url = ""

    if not resolved_id or not resolved_title or not resolved_body:
        api_base = (config.api_url or "https://suneha-api.syimtxoxo.workers.dev").rstrip("/")
        try:
            url = (
                f"{api_base}/v1/notices/{resolved_id}"
                if resolved_id
                else f"{api_base}/v1/notices?limit=1"
            )
            resp = httpx.get(url, timeout=15.0)
            resp.raise_for_status()
            payload = resp.json()
            item = payload.get("item") if resolved_id else (payload.get("items") or [None])[0]
            if item:
                resolved_id = resolved_id or item["id"]
                resolved_category = category or item.get("category") or "advertisement"
                resolved_title = resolved_title or f"[Test] {item['notification_title']}"
                resolved_body = resolved_body or item["one_line_summary"]
                official_url = item.get("official_url") or ""
        except Exception as exc:
            logger.warning("Could not fetch latest notice from %s: %s", api_base, exc)

    resolved_id = resolved_id or "test-notice"
    resolved_title = resolved_title or "[Test] Suneha FCM Push Active"
    resolved_body = resolved_body or "Tap to verify deep-linking straight into Suneha DetailScreen."

    notifier = FcmNotifier(sa_json)
    ok = notifier.send_test_push(
        notice_id=resolved_id,
        title=resolved_title,
        body=resolved_body,
        category=resolved_category,
        official_url=official_url,
        topic=topic,
        token=token,
    )
    return 0 if ok else 1


def cli(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="suneha-scraper", description="Suneha notice scraper CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    p_dry = sub.add_parser(
        "dry-run", help="Fetch and parse live sources without writing to Cloudflare"
    )
    p_dry.add_argument("--source", action="append", help="Specific source_id (repeatable)")
    p_dry.add_argument(
        "--limit", type=int, default=5, help="Max notices to print/download per source"
    )
    p_dry.add_argument("--download", action="store_true", help="Also download & inspect PDFs")
    p_dry.add_argument(
        "--summarize", action="store_true", help="Also download & summarize with Gemini"
    )
    p_dry.add_argument(
        "--since",
        default=None,
        help="Scan historical notices issued on or after YYYY-MM-DD (e.g. 2026-04-01)",
    )
    p_dry.add_argument(
        "--cache-pdfs-after",
        default=None,
        help="Only cache PDFs for notices strictly after YYYY-MM-DD (or 'none')",
    )

    p_sync = sub.add_parser("sync", help="Run full sync into Cloudflare R2 + D1 (+ FCM push)")
    p_sync.add_argument("--source", action="append", help="Specific source_id (repeatable)")
    p_sync.add_argument(
        "--seed", action="store_true", help="Backfill without sending push notifications"
    )
    p_sync.add_argument(
        "--limit", type=int, default=None, help="Override max new notices processed per source"
    )
    p_sync.add_argument(
        "--force", action="store_true", help="Ignore Last-Modified/ETag and force HTML parse"
    )
    p_sync.add_argument("--no-notify", action="store_true", help="Skip sending FCM notifications")
    p_sync.add_argument(
        "--since",
        default=None,
        help="Backfill historical notices issued on or after YYYY-MM-DD (e.g. 2026-04-01)",
    )
    p_sync.add_argument(
        "--cache-pdfs-after",
        default=None,
        help="Only cache PDFs in R2 for notices strictly after YYYY-MM-DD (default: PDF_CACHE_AFTER_DATE)",
    )
    p_sync.add_argument(
        "--prune-pdfs-through",
        default=None,
        help="Remove cached R2 PDFs on or before YYYY-MM-DD while keeping D1 metadata",
    )

    p_maintain = sub.add_parser(
        "maintain",
        help="Run daily maintenance: audit recent official PDFs for removal and prune expired R2 PDFs",
    )
    p_maintain.add_argument(
        "--audit-days",
        type=int,
        default=None,
        help="Check notices issued/discovered within the last N days (default: NOTICE_AUDIT_DAYS=15)",
    )
    p_maintain.add_argument(
        "--prune-days",
        type=int,
        default=None,
        help="Delete R2 cached PDF binaries older than N days while keeping D1 metadata (default: PDF_RETENTION_DAYS=14)",
    )
    p_maintain.add_argument(
        "--confirm-threshold",
        type=int,
        default=2,
        help="Consecutive missing checks required before marking a notice removed (default: 2)",
    )
    p_maintain.add_argument(
        "--site",
        default=None,
        help="Optional comma-separated site_key filter for the audit step (e.g. jkssb,jkpsc)",
    )
    p_maintain.add_argument(
        "--skip-audit",
        action="store_true",
        help="Skip the official PDF liveness audit step",
    )
    p_maintain.add_argument(
        "--skip-prune",
        action="store_true",
        help="Skip the R2 PDF expiry prune step",
    )
    p_maintain.add_argument(
        "--dry-run",
        action="store_true",
        help="Probe official PDFs and log results without mutating D1/R2",
    )

    p_test = sub.add_parser(
        "test-push", help="Send a real FCM verification push to a topic or device token"
    )
    p_test.add_argument(
        "--service-account",
        default=None,
        help="Path to Firebase service account JSON (overrides FCM_SERVICE_ACCOUNT_JSON)",
    )
    p_test.add_argument(
        "--notice-id", default=None, help="Notice ID for deep-link (defaults to latest)"
    )
    p_test.add_argument("--category", default=None, help="Category / Android channel override")
    p_test.add_argument("--title", default=None, help="Notification title override")
    p_test.add_argument("--body", default=None, help="Notification body override")
    p_test.add_argument(
        "--topic", default=None, help="Explicit FCM topic (default: site_jkssb_<category>)"
    )
    p_test.add_argument("--token", default=None, help="Send directly to a single device FCM token")

    args = parser.parse_args(argv)
    config = ScraperConfig.from_env()

    if args.command == "dry-run":
        code = run_dry_run(
            config,
            args.source,
            args.limit,
            args.download,
            args.summarize,
            since_date=args.since,
            cache_pdfs_after=args.cache_pdfs_after,
        )
    elif args.command == "maintain":
        code = run_maintain(
            config,
            audit_days=(
                args.audit_days if args.audit_days is not None else config.notice_audit_days
            ),
            prune_days=(
                args.prune_days if args.prune_days is not None else config.pdf_retention_days
            ),
            confirm_threshold=args.confirm_threshold,
            site=args.site,
            skip_audit=args.skip_audit,
            skip_prune=args.skip_prune,
            dry_run=args.dry_run,
        )
    elif args.command == "test-push":
        code = run_test_push(
            config,
            args.service_account,
            args.notice_id,
            args.category,
            args.title,
            args.body,
            args.topic,
            args.token,
        )
    else:
        code = run_sync(
            config,
            args.source,
            args.seed,
            args.limit,
            args.force,
            not args.no_notify,
            since_date=args.since,
            cache_pdfs_after=args.cache_pdfs_after,
            prune_pdfs_through=args.prune_pdfs_through,
        )

    sys.exit(code)


if __name__ == "__main__":
    cli()
