import { SourceRow, WatcherStateRow } from "./types";

const WATCHER_USER_AGENT =
  "SunehaBot/0.1 (+https://github.com/maroozm/suneha; educational notice aggregator)";
export const WATCHER_STATE_KEY = "scrape_workflow_dispatch";
export const SOURCE_WATCHER_KEY_PREFIX = "source:";
// Deduplicate identical remote HEAD snapshots while an in-flight runner finishes syncing D1.
export const SAME_SNAPSHOT_COOLDOWN_SECONDS = 300; // 5 minutes
// When a portal updates a second time during a burst (fingerprint changed), allow immediate next-tick dispatch.
export const BURST_MIN_COOLDOWN_SECONDS = 60; // 1 minute
export const DEFAULT_DISPATCH_LIMIT = "15";
// Dynamic ASP.NET portals (e.g. jkpsc.nic.in) omit Last-Modified/ETag and drift by a few bytes per request;
// require a real HTML row delta (>= 120 bytes) before treating homepage Content-Length alone as changed.
export const DYNAMIC_CONTENT_LENGTH_MIN_DELTA = 120;
export const JKPSC_LOOKAHEAD_STEPS = 4;
export const COEJU_LOOKAHEAD_STEPS = 2;
export const INDIA_GEOFENCED_SITES: ReadonlySet<string> = new Set(["jkpsc"]);
// Allow >= 25s so dual-stack Cloudflare edge fetches can fall back from broken .nic.in IPv6 AAAA records to IPv4.
const HEAD_TIMEOUT_MS = 25_000;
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

export function extractEffectiveContentLength(headers: Headers): number | null {
  return (
    parseContentLength(headers.get("x-upstream-content-length")) ??
    parseContentLength(headers.get("content-length"))
  );
}

export function buildWatcherFetchTarget(
  targetUrl: string,
  siteKey: string,
  baseHeaders: Record<string, string>,
  env: Pick<Env, "INDIA_RELAY_URL" | "INDIA_RELAY_KEY">
): { fetchUrl: string; headers: Record<string, string> } {
  const relayUrl = env.INDIA_RELAY_URL?.trim();
  const relayKey = env.INDIA_RELAY_KEY?.trim();
  if (
    relayUrl &&
    relayKey &&
    INDIA_GEOFENCED_SITES.has(siteKey.trim().toLowerCase())
  ) {
    const separator = relayUrl.includes("?") ? "&" : "?";
    return {
      fetchUrl: `${relayUrl}${separator}url=${encodeURIComponent(targetUrl)}`,
      headers: {
        ...baseHeaders,
        Authorization: `Bearer ${relayKey}`,
      },
    };
  }
  return { fetchUrl: targetUrl, headers: baseHeaders };
}

export function buildHeadFingerprint(
  evaluation: Pick<
    HeadChangeEvaluation,
    "remoteLastModified" | "remoteEtag" | "remoteContentLength"
  >
): string {
  return [
    `lm=${evaluation.remoteLastModified ?? ""}`,
    `etag=${evaluation.remoteEtag ?? ""}`,
    `len=${evaluation.remoteContentLength ?? ""}`,
  ].join("|");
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
  const remoteContentLength = extractEffectiveContentLength(headers);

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
    const isDynamicHtml =
      !remoteLastModified &&
      !source.last_modified_header &&
      !remoteEtag &&
      !source.last_etag;
    const byteDelta = Math.abs(remoteContentLength - source.last_content_length);
    if (isDynamicHtml && byteDelta < DYNAMIC_CONTENT_LENGTH_MIN_DELTA) {
      return {
        changed: false,
        reason: "unchanged_dynamic_jitter",
        remoteLastModified,
        remoteEtag,
        remoteContentLength,
        shouldBackfillContentLength: false,
      };
    }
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
  site_key: string;
  status: number | null;
  changed: boolean;
  reason: string;
  remote_last_modified?: string | null;
  remote_content_length?: number | null;
  error?: string;
}

interface ChangedSourceCandidate {
  id: string;
  site_key: string;
  reason: string;
  fingerprint: string;
  stateKey: string;
  previousState: WatcherStateRow | null;
}

interface JkpscLookaheadHit {
  highestNewNid: number;
  pdfBytes: number;
}

export function extractJkpscNidFromUrl(url: string): number | null {
  const match = url.match(/[?&]nid=(\d+)\b/i);
  if (!match?.[1]) return null;
  const parsed = Number.parseInt(match[1], 10);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null;
}

export function extractCoejuDetParams(
  url: string
): { type: number; id: number } | null {
  const match = url.match(/det\.aspx\?(?:[^#]*&)?type=(\d+)&id=(\d+)\b/i);
  if (!match?.[1] || !match?.[2]) return null;
  const type = Number.parseInt(match[1], 10);
  const id = Number.parseInt(match[2], 10);
  if (!Number.isSafeInteger(type) || !Number.isSafeInteger(id) || id <= 0) {
    return null;
  }
  return { type, id };
}

interface CoejuLookaheadHit {
  type1Max: number | null;
  type2Max: number | null;
  label: string;
}

async function probeCoejuNextIds(env: Env): Promise<CoejuLookaheadHit | null> {
  const { results } = await env.DB.prepare(
    `SELECT official_url
     FROM notices
     WHERE site_key = 'ju' AND official_url LIKE '%coeju.com/det.aspx%'
     ORDER BY discovered_at DESC
     LIMIT 60`
  )
    .all<{ official_url: string }>()
    .catch(() => ({ results: [] as Array<{ official_url: string }> }));

  const maxByType = new Map<number, number>();
  for (const row of results) {
    const parsed = extractCoejuDetParams(row.official_url);
    if (!parsed) continue;
    const prev = maxByType.get(parsed.type) ?? 0;
    if (parsed.id > prev) {
      maxByType.set(parsed.type, parsed.id);
    }
  }

  const probeJobs: Array<{ type: number; id: number }> = [];
  for (const noticeType of [1, 2]) {
    const maxKnown = maxByType.get(noticeType) ?? 0;
    if (maxKnown <= 0) continue;
    for (let step = 1; step <= COEJU_LOOKAHEAD_STEPS; step++) {
      probeJobs.push({ type: noticeType, id: maxKnown + step });
    }
  }
  if (probeJobs.length === 0) return null;

  const hits = (
    await Promise.all(
      probeJobs.map(async ({ type, id }) => {
        const rawUrl = `https://www.coeju.com/det.aspx?type=${type}&id=${id}`;
        const { fetchUrl, headers } = buildWatcherFetchTarget(
          rawUrl,
          "ju",
          {
            "User-Agent": WATCHER_USER_AGENT,
            "Cache-Control": "no-cache",
          },
          env
        );
        try {
          const resp = await fetch(fetchUrl, {
            method: "GET",
            headers,
            redirect: "follow",
            signal: AbortSignal.timeout(HEAD_TIMEOUT_MS),
            cf: { cacheTtl: 0 },
          });
          if (resp.status !== 200) {
            await resp.body?.cancel();
            return null;
          }
          const html = await resp.text();
          if (html.includes('id="Button1"') || html.includes('name="Button1"')) {
            return { type, id };
          }
          return null;
        } catch {
          return null;
        }
      })
    )
  ).filter((item): item is { type: number; id: number } => item !== null);

  if (hits.length === 0) return null;
  let type1Max: number | null = null;
  let type2Max: number | null = null;
  for (const hit of hits) {
    if (hit.type === 1) {
      type1Max = type1Max === null ? hit.id : Math.max(type1Max, hit.id);
    } else if (hit.type === 2) {
      type2Max = type2Max === null ? hit.id : Math.max(type2Max, hit.id);
    }
  }
  const parts: string[] = [];
  if (type1Max !== null) parts.push(`t1_${type1Max}`);
  if (type2Max !== null) parts.push(`t2_${type2Max}`);
  return {
    type1Max,
    type2Max,
    label: parts.join("_"),
  };
}

async function probeJkpscNextNids(env: Env): Promise<JkpscLookaheadHit | null> {
  const { results } = await env.DB.prepare(
    `SELECT official_url
     FROM notices
     WHERE site_key = 'jkpsc' AND official_url LIKE '%nid=%'
     ORDER BY length(official_url) DESC, official_url DESC
     LIMIT 25`
  )
    .all<{ official_url: string }>()
    .catch(() => ({ results: [] as Array<{ official_url: string }> }));

  let maxKnownNid = 0;
  for (const row of results) {
    const nid = extractJkpscNidFromUrl(row.official_url);
    if (nid !== null && nid > maxKnownNid) {
      maxKnownNid = nid;
    }
  }
  if (maxKnownNid <= 0) {
    return null;
  }

  const probes = await Promise.all(
    Array.from({ length: JKPSC_LOOKAHEAD_STEPS }, (_, idx) => {
      const candidateNid = maxKnownNid + idx + 1;
      const rawProbeUrl = `https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=${candidateNid}&type=n`;
      const { fetchUrl, headers } = buildWatcherFetchTarget(
        rawProbeUrl,
        "jkpsc",
        {
          "User-Agent": WATCHER_USER_AGENT,
          "Cache-Control": "no-cache",
        },
        env
      );
      return fetch(fetchUrl, {
        method: "HEAD",
        headers,
        redirect: "follow",
        signal: AbortSignal.timeout(HEAD_TIMEOUT_MS),
        cf: { cacheTtl: 0 },
      })
        .then(async (resp) => {
          await resp.body?.cancel();
          if (resp.status !== 200) return null;
          const len = extractEffectiveContentLength(resp.headers) ?? 0;
          const cd = resp.headers.get("content-disposition") ?? "";
          if (len > 0 || cd.toLowerCase().includes("filename")) {
            return { nid: candidateNid, pdfBytes: len };
          }
          return null;
        })
        .catch(() => null);
    })
  );

  const hits = probes.filter((item): item is { nid: number; pdfBytes: number } => item !== null);
  if (hits.length === 0) return null;
  hits.sort((a, b) => b.nid - a.nid);
  return {
    highestNewNid: hits[0]!.nid,
    pdfBytes: hits[0]!.pdfBytes,
  };
}

async function probeSourceHead(
  env: Env,
  source: SourceRow,
  cron: string,
  now: string
): Promise<{
  summary: SourceCheckSummary;
  changedCandidate: Omit<ChangedSourceCandidate, "stateKey" | "previousState"> | null;
}> {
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
    const { fetchUrl, headers } = buildWatcherFetchTarget(
      source.source_url,
      source.site_key,
      reqHeaders,
      env
    );
    const resp = await fetch(fetchUrl, {
      method: "HEAD",
      headers,
      redirect: "follow",
      signal: AbortSignal.timeout(HEAD_TIMEOUT_MS),
      cf: { cacheTtl: 0 },
    });
    await resp.body?.cancel();

    if (resp.status !== 200 && resp.status !== 304) {
      console.error(
        JSON.stringify({
          event: "head_watcher_unexpected_status",
          cron,
          source_id: source.id,
          site_key: source.site_key,
          url: source.source_url,
          status: resp.status,
        })
      );
      return {
        summary: {
          source_id: source.id,
          site_key: source.site_key,
          status: resp.status,
          changed: false,
          reason: `http_${resp.status}`,
        },
        changedCandidate: null,
      };
    }

    const evaluation = evaluateHeadChange(source, resp.status, resp.headers);
    let changed = evaluation.changed;
    let reason = evaluation.reason;
    let fingerprint = buildHeadFingerprint(evaluation);

    // Dynamic chunked portals (e.g. coeju.com) emit no Last-Modified, ETag, or Content-Length
    // on HEAD; avoid infinite 'initial_sync' loops once synced and rely on deterministic ID lookahead.
    if (
      changed &&
      reason === "initial_sync" &&
      evaluation.remoteLastModified === null &&
      evaluation.remoteEtag === null &&
      evaluation.remoteContentLength === null &&
      source.last_checked_at !== null
    ) {
      changed = false;
      reason = "no_head_metadata";
    }

    if (source.site_key === "jkpsc") {
      const lookahead = await probeJkpscNextNids(env);
      if (lookahead !== null) {
        changed = true;
        reason = `jkpsc_new_nid_${lookahead.highestNewNid}`;
        fingerprint = `nid=${lookahead.highestNewNid}|len=${lookahead.pdfBytes}`;
      }
    } else if (
      source.site_key === "ju" &&
      (source.id === "ju_coe_exams" || source.source_url.toLowerCase().includes("coeju.com"))
    ) {
      const coejuLookahead = await probeCoejuNextIds(env);
      if (coejuLookahead !== null) {
        changed = true;
        reason = `coeju_new_${coejuLookahead.label}`;
        fingerprint = `coeju=${coejuLookahead.label}`;
      }
    }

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

    return {
      summary: {
        source_id: source.id,
        site_key: source.site_key,
        status: resp.status,
        changed,
        reason,
        remote_last_modified: evaluation.remoteLastModified,
        remote_content_length: evaluation.remoteContentLength,
      },
      changedCandidate: changed
        ? {
            id: source.id,
            site_key: source.site_key,
            reason,
            fingerprint,
          }
        : null,
    };
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    console.error(
      JSON.stringify({
        event: "head_watcher_fetch_error",
        cron,
        source_id: source.id,
        site_key: source.site_key,
        url: source.source_url,
        error: message,
      })
    );
    return {
      summary: {
        source_id: source.id,
        site_key: source.site_key,
        status: null,
        changed: false,
        reason: "fetch_error",
        error: message,
      },
      changedCandidate: null,
    };
  }
}

async function claimSourceDispatch(
  env: Env,
  candidate: Omit<ChangedSourceCandidate, "stateKey" | "previousState">,
  now: string
): Promise<ChangedSourceCandidate | null> {
  const stateKey = `${SOURCE_WATCHER_KEY_PREFIX}${candidate.id}`;
  await env.DB.prepare(
    `INSERT OR IGNORE INTO watcher_state (key, updated_at) VALUES (?, ?)`
  )
    .bind(stateKey, now)
    .run();

  const previousState = await env.DB.prepare(
    `SELECT key, last_dispatched_at, last_dispatch_reason, last_dispatch_status, updated_at
     FROM watcher_state
     WHERE key = ?`
  )
    .bind(stateKey)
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
         OR (
           COALESCE(last_dispatch_reason, '') = ?
           AND (julianday(?) - julianday(last_dispatched_at)) * 86400 >= ?
         )
         OR (
           COALESCE(last_dispatch_reason, '') != ?
           AND (julianday(?) - julianday(last_dispatched_at)) * 86400 >= ?
         )
       )`
  )
    .bind(
      now,
      candidate.fingerprint,
      now,
      stateKey,
      candidate.fingerprint,
      now,
      SAME_SNAPSHOT_COOLDOWN_SECONDS,
      candidate.fingerprint,
      now,
      BURST_MIN_COOLDOWN_SECONDS
    )
    .run();

  if ((claimResult.meta?.changes ?? 0) === 0) {
    return null;
  }

  return {
    ...candidate,
    stateKey,
    previousState,
  };
}

async function postWorkflowDispatch(
  dispatchUrl: string,
  token: string,
  ref: string,
  siteKey: string,
  sourceIdsCsv: string
): Promise<Response> {
  const headers: Record<string, string> = {
    Authorization: `Bearer ${token}`,
    Accept: "application/vnd.github+json",
    "X-GitHub-Api-Version": "2022-11-28",
    "User-Agent": WATCHER_USER_AGENT,
    "Content-Type": "application/json",
  };

  const targetedResp = await fetch(dispatchUrl, {
    method: "POST",
    headers,
    body: JSON.stringify({
      ref,
      inputs: {
        limit: DEFAULT_DISPATCH_LIMIT,
        site: siteKey,
        sources: sourceIdsCsv,
      },
    }),
    signal: AbortSignal.timeout(GITHUB_TIMEOUT_MS),
  });

  if (targetedResp.status !== 422) {
    return targetedResp;
  }

  // Graceful rollout fallback if workflow_dispatch on target branch has not yet added `site`/`sources`.
  await targetedResp.body?.cancel();
  return fetch(dispatchUrl, {
    method: "POST",
    headers,
    body: JSON.stringify({
      ref,
      inputs: {
        limit: DEFAULT_DISPATCH_LIMIT,
      },
    }),
    signal: AbortSignal.timeout(GITHUB_TIMEOUT_MS),
  });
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

  // Probe all enabled government portals concurrently so slow sites never delay fast ones.
  const probeResults = await Promise.all(
    sources.map((source) => probeSourceHead(env, source, cron, now))
  );

  const summaries = probeResults.map((item) => item.summary);
  const rawChanged = probeResults
    .map((item) => item.changedCandidate)
    .filter((item): item is NonNullable<typeof item> => item !== null);

  if (rawChanged.length === 0) {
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

  const allChangesLabel = rawChanged.map((item) => `${item.id}:${item.reason}`).join(",");

  if (!env.GITHUB_DISPATCH_TOKEN) {
    console.error(
      JSON.stringify({
        event: "head_watcher_dispatch_skipped",
        reason: "missing_github_dispatch_token",
        changes: allChangesLabel,
        sources: summaries,
      })
    );
    return;
  }

  const claimedSources: ChangedSourceCandidate[] = [];
  const cooledDownIds: string[] = [];

  for (const candidate of rawChanged) {
    const claimed = await claimSourceDispatch(env, candidate, now);
    if (claimed) {
      claimedSources.push(claimed);
    } else {
      cooledDownIds.push(candidate.id);
    }
  }

  if (claimedSources.length === 0) {
    console.log(
      JSON.stringify({
        event: "head_watcher_dispatch_cooldown",
        cron,
        changes: allChangesLabel,
        cooled_down_sources: cooledDownIds,
        same_snapshot_cooldown_seconds: SAME_SNAPSHOT_COOLDOWN_SECONDS,
        burst_min_cooldown_seconds: BURST_MIN_COOLDOWN_SECONDS,
        sources: summaries,
      })
    );
    return;
  }

  // Group claimed sources by site_key so independent portals run in parallel on GitHub Actions
  // while sibling feeds of the same portal (e.g. jkssb_whatsnew + jkssb_advertisements) share one run.
  const bySite = new Map<string, ChangedSourceCandidate[]>();
  for (const item of claimedSources) {
    const bucket = bySite.get(item.site_key) ?? [];
    bucket.push(item);
    bySite.set(item.site_key, bucket);
  }

  const repo = env.GITHUB_REPO || "maroozm/suneha";
  const workflowFile = env.GITHUB_WORKFLOW_FILE || "scrape.yml";
  const ref = env.GITHUB_WORKFLOW_REF || "main";
  const dispatchUrl = `https://api.github.com/repos/${repo}/actions/workflows/${workflowFile}/dispatches`;

  await env.DB.prepare(
    `INSERT OR IGNORE INTO watcher_state (key, updated_at) VALUES (?, ?)`
  )
    .bind(WATCHER_STATE_KEY, now)
    .run();

  await Promise.all(
    Array.from(bySite.entries()).map(async ([siteKey, siteCandidates]) => {
      const sourceIdsCsv = siteCandidates.map((c) => c.id).join(",");
      const siteReason = siteCandidates.map((c) => `${c.id}:${c.reason}`).join(",");

      try {
        const resp = await postWorkflowDispatch(
          dispatchUrl,
          env.GITHUB_DISPATCH_TOKEN!,
          ref,
          siteKey,
          sourceIdsCsv
        );

        const finishedAt = new Date().toISOString();
        if (resp.ok) {
          await resp.body?.cancel();
          for (const candidate of siteCandidates) {
            await env.DB.prepare(
              `UPDATE watcher_state SET last_dispatch_status = ?, updated_at = ? WHERE key = ?`
            )
              .bind(resp.status, finishedAt, candidate.stateKey)
              .run();
          }
          await env.DB.prepare(
            `UPDATE watcher_state
             SET last_dispatched_at = ?,
                 last_dispatch_reason = ?,
                 last_dispatch_status = ?,
                 updated_at = ?
             WHERE key = ?`
          )
            .bind(finishedAt, siteReason, resp.status, finishedAt, WATCHER_STATE_KEY)
            .run();

          console.log(
            JSON.stringify({
              event: "head_watcher_dispatched",
              cron,
              repo,
              workflow: workflowFile,
              ref,
              site_key: siteKey,
              target_sources: sourceIdsCsv,
              status: resp.status,
              changes: siteReason,
              cooled_down_sources: cooledDownIds,
            })
          );
          return;
        }

        const errorBody = (await resp.text()).slice(0, 500);
        for (const candidate of siteCandidates) {
          if (resp.status >= 500) {
            // Transient GitHub outage: roll back per-source cooldown so the next 3-min tick retries.
            await env.DB.prepare(
              `UPDATE watcher_state
               SET last_dispatched_at = ?,
                   last_dispatch_reason = ?,
                   last_dispatch_status = ?,
                   updated_at = ?
               WHERE key = ?`
            )
              .bind(
                candidate.previousState?.last_dispatched_at ?? null,
                candidate.previousState?.last_dispatch_reason ?? null,
                resp.status,
                finishedAt,
                candidate.stateKey
              )
              .run();
          } else {
            await env.DB.prepare(
              `UPDATE watcher_state SET last_dispatch_status = ?, updated_at = ? WHERE key = ?`
            )
              .bind(resp.status, finishedAt, candidate.stateKey)
              .run();
          }
        }

        await env.DB.prepare(
          `UPDATE watcher_state
           SET last_dispatch_reason = ?, last_dispatch_status = ?, updated_at = ?
           WHERE key = ?`
        )
          .bind(siteReason, resp.status, finishedAt, WATCHER_STATE_KEY)
          .run();

        console.error(
          JSON.stringify({
            event: "head_watcher_dispatch_failed",
            cron,
            repo,
            workflow: workflowFile,
            site_key: siteKey,
            target_sources: sourceIdsCsv,
            status: resp.status,
            changes: siteReason,
            response: errorBody,
          })
        );
      } catch (err) {
        const message = err instanceof Error ? err.message : String(err);
        const failedAt = new Date().toISOString();
        for (const candidate of siteCandidates) {
          await env.DB.prepare(
            `UPDATE watcher_state
             SET last_dispatched_at = ?,
                 last_dispatch_reason = ?,
                 last_dispatch_status = ?,
                 updated_at = ?
             WHERE key = ?`
          )
            .bind(
              candidate.previousState?.last_dispatched_at ?? null,
              candidate.previousState?.last_dispatch_reason ?? null,
              0,
              failedAt,
              candidate.stateKey
            )
            .run();
        }

        console.error(
          JSON.stringify({
            event: "head_watcher_dispatch_error",
            cron,
            repo,
            workflow: workflowFile,
            site_key: siteKey,
            target_sources: sourceIdsCsv,
            changes: siteReason,
            error: message,
          })
        );
      }
    })
  );
}
