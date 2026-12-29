from __future__ import annotations

import argparse
import logging
import sys
import time
from datetime import UTC, datetime
from pathlib import Path

import httpx

from suneha_scraper.adapters import get_adapters
from suneha_scraper.api_client import SunehaApiClient
from suneha_scraper.config import ScraperConfig
from suneha_scraper.http_client import (
    create_http_client,
    download_pdf,
    fetch_page,
    head_pdf_metadata,
)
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
) -> int:
    adapters = get_adapters(source_ids)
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

    with create_http_client(config.http_timeout_seconds) as http:
        for adapter in adapters:
            logger.info("Fetching %s (%s)...", adapter.source_id, adapter.url)
            page = fetch_page(http, adapter.url)
            assert page.html is not None
            items = adapter.parse(page.html)
            logger.info(
                "%s: parsed %d notices (Last-Modified: %s)",
                adapter.source_id,
                len(items),
                page.last_modified,
            )
            for idx, item in enumerate(items[:limit], start=1):
                print(
                    f"  [{idx}] id={item.id} cat={item.hint_category} "
                    f"date={item.hint_date} | {item.raw_title[:90]}"
                )
                print(f"      url={item.official_url}")
                if do_download or do_summarize:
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
    return 0


def run_sync(
    config: ScraperConfig,
    source_ids: list[str] | None,
    seed: bool,
    limit: int | None,
    force: bool,
    send_notifications: bool,
) -> int:
    adapters = get_adapters(source_ids)
    api = SunehaApiClient(config.api_url, config.ingest_key, timeout=config.http_timeout_seconds)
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

    max_per_source = limit if limit is not None else config.max_new_per_run
    exit_code = 0

    try:
        with create_http_client(config.http_timeout_seconds) as http:
            for adapter in adapters:
                started_at = datetime.now(UTC).isoformat().replace("+00:00", "Z")
                try:
                    state = api.get_source_state(adapter.source_id)
                    page = fetch_page(
                        http,
                        adapter.url,
                        last_modified=None if force else state.last_modified_header,
                        etag=None if force else state.last_etag,
                    )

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
                    items = adapter.parse(page.html)
                    if not items:
                        raise RuntimeError(
                            f"Parser returned 0 items for {adapter.url} — possible layout change."
                        )

                    items_new = 0
                    items_updated = 0
                    processed = 0

                    for idx, item in enumerate(items):
                        if processed >= max_per_source:
                            logger.info(
                                "%s: reached max_per_source=%d, deferring remaining items to next run.",
                                adapter.source_id,
                                max_per_source,
                            )
                            break

                        existing = state.known_by_id.get(item.id)
                        is_update = False
                        needs_resummarize = bool(
                            existing is not None
                            and not existing.ai_summarized
                            and summarizer
                            and force
                        )

                        if existing is not None and not needs_resummarize:
                            # Only check the top 10 existing items for silent PDF overwrites
                            if idx >= 10:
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

                        r2_key = _r2_key_for(
                            item.site_key, item.id, summary.issued_date or item.hint_date
                        )
                        if existing is None or existing.pdf_sha256 != pdf.sha256:
                            api.upload_pdf(r2_key, pdf.data, pdf.sha256, item.official_url)
                        api.upsert_notice(
                            notice=item,
                            summary=summary,
                            pdf=pdf,
                            r2_key=r2_key,
                            ai_summarized=ai_used,
                            ai_model=summarizer.last_used_model
                            if (summarizer and ai_used)
                            else None,
                            mark_notified=seed,
                        )

                        if is_update:
                            items_updated += 1
                        else:
                            items_new += 1
                        processed += 1

                        if notifier and not seed:
                            if notifier.send_notice(item, summary):
                                api.mark_notified(item.id)

                        time.sleep(config.request_delay_seconds)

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
        code = run_dry_run(config, args.source, args.limit, args.download, args.summarize)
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
        code = run_sync(config, args.source, args.seed, args.limit, args.force, not args.no_notify)

    sys.exit(code)


if __name__ == "__main__":
    cli()
