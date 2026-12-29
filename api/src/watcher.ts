import { SourceRow, WatcherStateRow } from "./types";

const WATCHER_USER_AGENT =
  "SunehaBot/0.1 (+https://github.com/maroozm/suneha; educational notice aggregator)";
const WATCHER_STATE_KEY = "scrape_workflow_dispatch";
const DISPATCH_COOLDOWN_SECONDS = 600; // 10 minutes
const HEAD_TIMEOUT_MS = 10_000;
const GITHUB_TIMEOUT_MS = 10_000;

export interface HeadChangeEvaluation {
  changed: boolean;
  reason: string;
  remoteLastModified: string | null;
  remoteEtag: string | null;
  remoteContentLength: number | null;
  shouldBackfillContentLength: boolean;
}

function parseContentLength(raw: string | null): number | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const parsed = Number.parseInt(trimmed, 10);
  return Number.isSafeInteger(parsed) ? parsed : null;
}

/**
 * Compares HTTP HEAD response metadata against the stored D1 source snapshot.
 *
 * Uses strict timestamp comparison (`remoteTs > storedTs`) for Last-Modified
 * so minor origin-replica clock skew (older timestamps) never triggers false
 * workflow dispatches.
 */
export function evaluateHeadChange(
  source: Pick<
    SourceRow,
    "last_modified_header" | "last_etag" | "last_content_length"
  >,
  status: number,
  headers: Headers
): HeadChangeEvaluation {
  const remoteLastModified = headers.get("last-modified");
  const remoteEtag = headers.get("etag");
  const remoteContentLength = parseContentLength(headers.get("content-length"));

  if (status === 304) {
    return {
      changed: false,
      reason: "not_modified_304",
      remoteLastModified,
      remoteEtag,
      remoteContentLength,
      shouldBackfillContentLength: false,
    };
  }

  if (
    !source.last_modified_header &&
    !source.last_etag &&
    source.last_content_length === null
  ) {
    return {
      changed: true,
      reason: "initial_sync",
      remoteLastModified,
      remoteEtag,
      remoteContentLength,
      shouldBackfillContentLength: false,
    };
  }

  if (remoteEtag && source.last_etag && remoteEtag !== source.last_etag) {
    return {
      changed: true,
      reason: "etag_changed",
      remoteLastModified,
      remoteEtag,
      remoteContentLength,
      shouldBackfillContentLength: false,
    };
  }

  if (remoteLastModified) {
    if (!source.last_modified_header) {
      return {
        changed: true,
        reason: "last_modified_appeared",
        remoteLastModified,
        remoteEtag,
        remoteContentLength,
        shouldBackfillContentLength: false,
      };
    }
    if (remoteLastModified !== source.last_modified_header) {
      const remoteTs = Date.parse(remoteLastModified);
      const storedTs = Date.parse(source.last_modified_header);
      if (Number.isFinite(remoteTs) && Number.isFinite(storedTs)) {
        if (remoteTs > storedTs) {
          return {
            changed: true,
            reason: "last_modified_newer",
            remoteLastModified,
            remoteEtag,
            remoteContentLength,
            shouldBackfillContentLength: false,
          };
        }
      } else {
        return {
          changed: true,
          reason: "last_modified_changed",
          remoteLastModified,
          remoteEtag,
          remoteContentLength,
          shouldBackfillContentLength: false,
        };
      }
    }
  }

  if (
    remoteContentLength !== null &&
    source.last_content_length !== null &&
    remoteContentLength !== source.last_content_length
  ) {
    return {
      changed: true,
      reason: "content_length_changed",
      remoteLastModified,
      remoteEtag,
      remoteContentLength,
      shouldBackfillContentLength: false,
    };
  }

  return {
    changed: false,
    reason: "unchanged",
    remoteLastModified,
    remoteEtag,
    remoteContentLength,
    shouldBackfillContentLength:
      remoteContentLength !== null && source.last_content_length === null,
  };
}

interface SourceCheckSummary {
  source_id: string;
  status: number | null;
  changed: boolean;
  reason: string;
  remote_last_modified?: string | null;
  remote_content_length?: number | null;
  error?: string;
}

export async function runHeadWatcher(env: Env, cron: string): Promise<void> {
  const now = new Date().toISOString();
  const { results: sources } = await env.DB.prepare(
    `SELECT id, site_key, display_name, source_url, last_modified_header, last_etag,
            last_content_length, last_head_checked_at, last_checked_at, last_changed_at,
            consecutive_failures, last_error, enabled
     FROM sources
     WHERE enabled = 1
     ORDER BY id`
  ).all<SourceRow>();

  const summaries: SourceCheckSummary[] = [];
  const changedSources: Array<{ id: string; reason: string }> = [];

  for (const source of sources) {
    const reqHeaders: Record<string, string> = {
      "User-Agent": WATCHER_USER_AGENT,
      "Cache-Control": "no-cache",
    };
    if (source.last_modified_header) {
      reqHeaders["If-Modified-Since"] = source.last_modified_header;
    }
    if (source.last_etag) {
      reqHeaders["If-None-Match"] = source.last_etag;
    }

    try {
      const resp = await fetch(source.source_url, {
        method: "HEAD",
        headers: reqHeaders,
        redirect: "follow",
        signal: AbortSignal.timeout(HEAD_TIMEOUT_MS),
        cf: { cacheTtl: 0 },
      });
      await resp.body?.cancel();

      if (resp.status !== 200 && resp.status !== 304) {
        summaries.push({
          source_id: source.id,
          status: resp.status,
          changed: false,
          reason: `http_${resp.status}`,
        });
        console.error(
          JSON.stringify({
            event: "head_watcher_unexpected_status",
            cron,
            source_id: source.id,
            url: source.source_url,
            status: resp.status,
          })
        );
        continue;
      }

      const evaluation = evaluateHeadChange(source, resp.status, resp.headers);
      summaries.push({
        source_id: source.id,
        status: resp.status,
        changed: evaluation.changed,
        reason: evaluation.reason,
        remote_last_modified: evaluation.remoteLastModified,
        remote_content_length: evaluation.remoteContentLength,
      });

      if (evaluation.shouldBackfillContentLength && evaluation.remoteContentLength !== null) {
        await env.DB.prepare(
          `UPDATE sources
           SET last_head_checked_at = ?,
               last_content_length = COALESCE(last_content_length, ?)
           WHERE id = ?`
        )
          .bind(now, evaluation.remoteContentLength, source.id)
          .run();
      } else {
        await env.DB.prepare(
          `UPDATE sources SET last_head_checked_at = ? WHERE id = ?`
        )
          .bind(now, source.id)
          .run();
      }

      if (evaluation.changed) {
        changedSources.push({ id: source.id, reason: evaluation.reason });
      }
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      summaries.push({
        source_id: source.id,
        status: null,
        changed: false,
        reason: "fetch_error",
        error: message,
      });
      console.error(
        JSON.stringify({
          event: "head_watcher_fetch_error",
          cron,
          source_id: source.id,
          url: source.source_url,
          error: message,
        })
      );
    }
  }

  if (changedSources.length === 0) {
    console.log(
      JSON.stringify({
        event: "head_watcher_checked",
        cron,
        changed: false,
        sources: summaries,
      })
    );
    return;
  }

  const dispatchReason = changedSources
    .map((item) => `${item.id}:${item.reason}`)
    .join(",");

  if (!env.GITHUB_DISPATCH_TOKEN) {
    console.error(
      JSON.stringify({
        event: "head_watcher_dispatch_skipped",
        reason: "missing_github_dispatch_token",
        changes: dispatchReason,
        sources: summaries,
      })
    );
    return;
  }

  // Ensure the singleton watcher_state row exists before atomic cooldown claim.
  await env.DB.prepare(
    `INSERT OR IGNORE INTO watcher_state (key, updated_at) VALUES (?, ?)`
  )
    .bind(WATCHER_STATE_KEY, now)
    .run();

  const previousState = await env.DB.prepare(
    `SELECT key, last_dispatched_at, last_dispatch_reason, last_dispatch_status, updated_at
     FROM watcher_state
     WHERE key = ?`
  )
    .bind(WATCHER_STATE_KEY)
    .first<WatcherStateRow>();

  const claimResult = await env.DB.prepare(
    `UPDATE watcher_state
     SET last_dispatched_at = ?,
         last_dispatch_reason = ?,
         last_dispatch_status = NULL,
         updated_at = ?
     WHERE key = ?
       AND (
         last_dispatched_at IS NULL
         OR (julianday(?) - julianday(last_dispatched_at)) * 86400 >= ?
       )`
  )
    .bind(now, dispatchReason, now, WATCHER_STATE_KEY, now, DISPATCH_COOLDOWN_SECONDS)
    .run();

  if ((claimResult.meta?.changes ?? 0) === 0) {
    console.log(
      JSON.stringify({
        event: "head_watcher_dispatch_cooldown",
        cron,
        changes: dispatchReason,
        last_dispatched_at: previousState?.last_dispatched_at ?? null,
        cooldown_seconds: DISPATCH_COOLDOWN_SECONDS,
        sources: summaries,
      })
    );
    return;
  }

  const repo = env.GITHUB_REPO || "maroozm/suneha";
  const workflowFile = env.GITHUB_WORKFLOW_FILE || "scrape.yml";
  const ref = env.GITHUB_WORKFLOW_REF || "main";
  const dispatchUrl = `https://api.github.com/repos/${repo}/actions/workflows/${workflowFile}/dispatches`;

  try {
    const resp = await fetch(dispatchUrl, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${env.GITHUB_DISPATCH_TOKEN}`,
        Accept: "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": WATCHER_USER_AGENT,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        ref,
        inputs: {
          limit: "10",
        },
      }),
      signal: AbortSignal.timeout(GITHUB_TIMEOUT_MS),
    });

    if (resp.ok) {
      await resp.body?.cancel();
      await env.DB.prepare(
        `UPDATE watcher_state
         SET last_dispatch_status = ?, updated_at = ?
         WHERE key = ?`
      )
        .bind(resp.status, new Date().toISOString(), WATCHER_STATE_KEY)
        .run();

      console.log(
        JSON.stringify({
          event: "head_watcher_dispatched",
          cron,
          repo,
          workflow: workflowFile,
          ref,
          status: resp.status,
          changes: dispatchReason,
          sources: summaries,
        })
      );
      return;
    }

    const errorBody = (await resp.text()).slice(0, 500);
    if (resp.status >= 500) {
      // Transient GitHub server error: release cooldown so next 3-min tick can retry
      await env.DB.prepare(
        `UPDATE watcher_state
         SET last_dispatched_at = ?, last_dispatch_status = ?, updated_at = ?
         WHERE key = ?`
      )
        .bind(
          previousState?.last_dispatched_at ?? null,
          resp.status,
          new Date().toISOString(),
          WATCHER_STATE_KEY
        )
        .run();
    } else {
      await env.DB.prepare(
        `UPDATE watcher_state
         SET last_dispatch_status = ?, updated_at = ?
         WHERE key = ?`
      )
        .bind(resp.status, new Date().toISOString(), WATCHER_STATE_KEY)
        .run();
    }

    console.error(
      JSON.stringify({
        event: "head_watcher_dispatch_failed",
        cron,
        repo,
        workflow: workflowFile,
        status: resp.status,
        changes: dispatchReason,
        response: errorBody,
      })
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    await env.DB.prepare(
      `UPDATE watcher_state
       SET last_dispatched_at = ?, last_dispatch_status = ?, updated_at = ?
       WHERE key = ?`
    )
      .bind(
        previousState?.last_dispatched_at ?? null,
        0,
        new Date().toISOString(),
        WATCHER_STATE_KEY
      )
      .run();

    console.error(
      JSON.stringify({
        event: "head_watcher_dispatch_error",
        cron,
        repo,
        workflow: workflowFile,
        changes: dispatchReason,
        error: message,
      })
    );
  }
}
