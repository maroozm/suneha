import {
  NoticeAuditResultsPayload,
  NoticeDto,
  NoticeRow,
  SourceRow,
  SyncStatusPayload,
  UpsertNoticePayload,
  VALID_CATEGORIES,
  WatcherStateRow,
} from "./types";
import { runHeadWatcher } from "./watcher";

export const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, If-None-Match",
  "Access-Control-Expose-Headers": "ETag",
};

export const PUBLIC_CACHE_CONTROL =
  "public, max-age=60, s-maxage=180, stale-while-revalidate=60";

export const PDF_CACHE_CONTROL =
  "public, max-age=3600, s-maxage=3600, must-revalidate";

const SYNC_RUN_RETENTION_DAYS = 14;
const DEFAULT_AUDIT_DAYS = 15;
const MAX_AUDIT_DAYS = 30;
const DEFAULT_AUDIT_LIMIT = 500;
const DEFAULT_REMOVE_CONFIRM_THRESHOLD = 2;
const KNOWN_NOTICES_LIMIT = 1000;
export const ALPHA_APK_R2_KEY = "releases/suneha-alpha-latest.apk";
const MAX_RELEASE_NOTES_CHARS = 600;

function isoDateDaysAgo(days: number, nowMs = Date.now()): string {
  const safeDays = Math.max(0, Math.floor(days));
  return new Date(nowMs - safeDays * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

function decodeBase64Utf8(encoded: string): string | null {
  try {
    const binary = atob(encoded.trim());
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return new TextDecoder().decode(bytes);
  } catch {
    return null;
  }
}

function jsonResponse(
  data: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {}
): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...extraHeaders,
    },
  });
}

export async function computeWeakEtag(body: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(body));
  const bytes = new Uint8Array(digest).subarray(0, 12);
  let hex = "";
  for (const byte of bytes) {
    hex += byte.toString(16).padStart(2, "0");
  }
  return `W/"${hex}"`;
}

export function etagMatches(ifNoneMatchHeader: string | null, etag: string): boolean {
  if (!ifNoneMatchHeader) return false;
  const normalize = (value: string) => value.trim().replace(/^W\//i, "");
  const target = normalize(etag);
  return ifNoneMatchHeader
    .split(",")
    .map((part) => part.trim())
    .some((candidate) => candidate === "*" || normalize(candidate) === target);
}

async function cachedJsonResponse(
  request: Request,
  data: unknown,
  cacheControl = PUBLIC_CACHE_CONTROL
): Promise<Response> {
  const body = JSON.stringify(data);
  const etag = await computeWeakEtag(body);
  const sharedHeaders: Record<string, string> = {
    ...CORS_HEADERS,
    "Cache-Control": cacheControl,
    ETag: etag,
  };
  if (etagMatches(request.headers.get("If-None-Match"), etag)) {
    return new Response(null, { status: 304, headers: sharedHeaders });
  }
  return new Response(body, {
    status: 200,
    headers: {
      ...sharedHeaders,
      "Content-Type": "application/json; charset=utf-8",
    },
  });
}

export function safeJsonArray(raw: string | null | undefined): string[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.map(String) : [];
  } catch {
    return [];
  }
}

export function toNoticeDto(row: NoticeRow, origin: string): NoticeDto {
  const isRemoved = Boolean(row.removed_at);
  return {
    id: row.id,
    site_key: row.site_key,
    source_id: row.source_id,
    official_url: row.official_url,
    cached_pdf_url: !isRemoved && row.pdf_r2_key ? `${origin}/v1/notices/${row.id}/pdf` : null,
    raw_title: row.raw_title,
    category: row.category,
    advt_number: row.advt_number,
    issued_date: row.issued_date,
    apply_start_date: row.apply_start_date,
    apply_end_date: row.apply_end_date,
    event_date: row.event_date,
    total_posts: row.total_posts,
    fee_summary: row.fee_summary,
    departments: safeJsonArray(row.departments_json),
    qualifications: safeJsonArray(row.qualifications_json),
    cadres: safeJsonArray(row.cadres_json),
    notification_title: row.notification_title,
    one_line_summary: row.one_line_summary,
    detailed_summary: row.detailed_summary,
    highlights: safeJsonArray(row.highlights_json),
    ai_summarized: row.ai_summarized === 1,
    ai_model: row.ai_model,
    pdf_sha256: isRemoved ? null : row.pdf_sha256,
    pdf_size_bytes: row.pdf_size_bytes,
    pdf_page_count: row.pdf_page_count,
    pdf_is_scanned: row.pdf_is_scanned === 1,
    is_removed: isRemoved,
    removed_at: row.removed_at ?? null,
    discovered_at: row.discovered_at,
    updated_at: row.updated_at,
  };
}

export async function constantTimeEqual(a: string, b: string): Promise<boolean> {
  const enc = new TextEncoder();
  const [hashA, hashB] = await Promise.all([
    crypto.subtle.digest("SHA-256", enc.encode(a)),
    crypto.subtle.digest("SHA-256", enc.encode(b)),
  ]);
  const bytesA = new Uint8Array(hashA);
  const bytesB = new Uint8Array(hashB);
  let diff = 0;
  for (let i = 0; i < bytesA.length; i++) {
    diff |= (bytesA[i] ?? 0) ^ (bytesB[i] ?? 0);
  }
  return diff === 0;
}

export async function checkInternalAuth(request: Request, env: Env): Promise<Response | null> {
  if (!env.INGEST_API_KEY) {
    return jsonResponse({ error: "INGEST_API_KEY is not configured" }, 500);
  }
  const auth = request.headers.get("Authorization") ?? "";
  const match = auth.match(/^Bearer\s+(.+)$/i);
  if (!match?.[1] || !(await constantTimeEqual(match[1], env.INGEST_API_KEY))) {
    return jsonResponse({ error: "Unauthorized" }, 401);
  }
  return null;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method;

    // Handle CORS preflight for /v1/*
    if (path.startsWith("/v1/") && method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    // -----------------------------------------------------------------------
    // Public API (/ and /v1/*)
    // -----------------------------------------------------------------------
    if (method === "GET" && path === "/") {
      return jsonResponse(
        {
          service: "suneha-api",
          disclaimer:
            "JKettilah is an independent app and is not affiliated with or endorsed by JKSSB, JKPSC, or any government entity.",
          docs: "/v1/health",
        },
        200,
        CORS_HEADERS
      );
    }

    if (method === "GET" && path === "/v1/health") {
      const { results } = await env.DB.prepare(
        `SELECT id, site_key, display_name, last_checked_at, last_head_checked_at, last_changed_at, consecutive_failures
         FROM sources WHERE enabled = 1 ORDER BY id`
      ).all();
      const totalRow = await env.DB.prepare(
        `SELECT COUNT(*) AS count FROM notices WHERE removed_at IS NULL`
      ).first<{ count: number }>();
      const watcherRow = await env.DB.prepare(
        `SELECT last_dispatched_at, last_dispatch_reason, last_dispatch_status, updated_at
         FROM watcher_state WHERE key = 'scrape_workflow_dispatch'`
      )
        .first<Omit<WatcherStateRow, "key">>()
        .catch(() => null);
      const watcherSources = await env.DB.prepare(
        `SELECT key, last_dispatched_at, last_dispatch_reason, last_dispatch_status, updated_at
         FROM watcher_state WHERE key LIKE 'source:%' ORDER BY key`
      )
        .all<WatcherStateRow>()
        .then((r) => r.results)
        .catch(() => []);

      return jsonResponse(
        {
          status: "ok",
          total_notices: totalRow?.count ?? 0,
          sources: results,
          watcher: watcherRow,
          watcher_sources: watcherSources,
          timestamp: new Date().toISOString(),
        },
        200,
        CORS_HEADERS
      );
    }

    if (method === "GET" && path === "/v1/sources") {
      const { results } = await env.DB.prepare(
        `SELECT id, site_key, display_name, source_url, last_checked_at, last_changed_at, enabled
         FROM sources WHERE enabled = 1 ORDER BY site_key, id`
      ).all();
      return cachedJsonResponse(request, {
        disclaimer:
          "JKettilah aggregates publicly available notices for convenience and does not represent any government body. Always verify details against the linked official portals.",
        sources: results,
      });
    }

    if (method === "GET" && path === "/v1/notices") {
      const site = url.searchParams.get("site")?.trim();
      const categoryParam = url.searchParams.get("category")?.trim();
      const query = url.searchParams.get("q")?.trim();
      const activeOnly = url.searchParams.get("active_only") === "true";

      const rawLimit = Number.parseInt(url.searchParams.get("limit") ?? "20", 10);
      const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 50) : 20;
      const rawOffset = Number.parseInt(url.searchParams.get("offset") ?? "0", 10);
      const offset = Number.isFinite(rawOffset) ? Math.max(rawOffset, 0) : 0;

      const where: string[] = ["removed_at IS NULL"];
      const params: (string | number)[] = [];

      if (site) {
        const sites = site
          .split(",")
          .map((s) => s.trim().toLowerCase())
          .filter((s) => s.length > 0);
        if (sites.length === 1) {
          where.push("site_key = ?");
          params.push(sites[0]!);
        } else if (sites.length > 1) {
          where.push(`site_key IN (${sites.map(() => "?").join(", ")})`);
          params.push(...sites);
        }
      }
      if (categoryParam) {
        const categories = categoryParam
          .split(",")
          .map((s) => s.trim())
          .filter((s) => s.length > 0);
        if (categories.length > 0) {
          where.push(`category IN (${categories.map(() => "?").join(", ")})`);
          params.push(...categories);
        }
      }
      if (query) {
        const like = `%${query}%`;
        where.push(
          `(raw_title LIKE ? OR notification_title LIKE ? OR one_line_summary LIKE ? OR departments_json LIKE ? OR qualifications_json LIKE ? OR cadres_json LIKE ? OR advt_number LIKE ?)`
        );
        params.push(like, like, like, like, like, like, like);
      }
      if (activeOnly) {
        where.push(`apply_end_date IS NOT NULL AND apply_end_date >= date('now')`);
      }

      const whereClause = where.length > 0 ? `WHERE ${where.join(" AND ")}` : "";
      const countRow = await env.DB.prepare(
        `SELECT COUNT(*) AS count FROM notices ${whereClause}`
      )
        .bind(...params)
        .first<{ count: number }>();

      const total = countRow?.count ?? 0;
      const { results } = await env.DB.prepare(
        `SELECT * FROM notices ${whereClause}
         ORDER BY COALESCE(issued_date, substr(discovered_at, 1, 10)) DESC, discovered_at DESC
         LIMIT ? OFFSET ?`
      )
        .bind(...params, limit, offset)
        .all<NoticeRow>();

      return cachedJsonResponse(request, {
        items: results.map((row) => toNoticeDto(row, url.origin)),
        pagination: {
          total,
          limit,
          offset,
          has_more: offset + results.length < total,
        },
      });
    }

    const pdfMatch = path.match(/^\/v1\/notices\/([^/]+)\/pdf$/);
    if ((method === "GET" || method === "HEAD") && pdfMatch?.[1]) {
      const id = decodeURIComponent(pdfMatch[1]);
      const row = await env.DB.prepare(
        `SELECT id, pdf_r2_key, pdf_sha256, official_url, removed_at FROM notices WHERE id = ?`
      )
        .bind(id)
        .first<{
          id: string;
          pdf_r2_key: string | null;
          pdf_sha256: string | null;
          official_url: string;
          removed_at: string | null;
        }>();

      if (!row || !row.pdf_r2_key || row.removed_at) {
        return jsonResponse({ error: "Cached PDF not found" }, 404, CORS_HEADERS);
      }

      const expectedEtag = row.pdf_sha256 ? `"${row.pdf_sha256}"` : null;
      if (expectedEtag && etagMatches(request.headers.get("If-None-Match"), expectedEtag)) {
        return new Response(null, {
          status: 304,
          headers: {
            ...CORS_HEADERS,
            "Cache-Control": PDF_CACHE_CONTROL,
            ETag: expectedEtag,
          },
        });
      }

      const object = await env.PDFS.get(row.pdf_r2_key);
      if (!object) {
        return jsonResponse({ error: "PDF object missing from storage" }, 404, CORS_HEADERS);
      }

      const headers = new Headers(CORS_HEADERS);
      headers.set("Content-Type", "application/pdf");
      headers.set("Cache-Control", PDF_CACHE_CONTROL);
      headers.set("Content-Disposition", `inline; filename="suneha-${row.id}.pdf"`);
      headers.set("X-Official-Source", row.official_url);
      headers.set("ETag", expectedEtag ?? object.httpEtag);
      return new Response(method === "HEAD" ? null : object.body, { status: 200, headers });
    }

    const detailMatch = path.match(/^\/v1\/notices\/([^/]+)$/);
    if (method === "GET" && detailMatch?.[1]) {
      const id = decodeURIComponent(detailMatch[1]);
      const row = await env.DB.prepare(`SELECT * FROM notices WHERE id = ?`)
        .bind(id)
        .first<NoticeRow>();
      if (!row) {
        return jsonResponse({ error: "Notice not found" }, 404, CORS_HEADERS);
      }
      return cachedJsonResponse(request, {
        item: toNoticeDto(row, url.origin),
        disclaimer:
          "AI-generated summary — always verify exact dates and eligibility in the official PDF.",
      });
    }

    if (method === "GET" && path === "/v1/app-update") {
      const head = await env.PDFS.head(ALPHA_APK_R2_KEY);
      const noCacheHeaders = {
        ...CORS_HEADERS,
        "Cache-Control": "no-store, max-age=0",
      };
      if (!head) {
        return jsonResponse(
          { available: false, channel: "alpha" },
          200,
          noCacheHeaders
        );
      }

      const meta = head.customMetadata ?? {};
      const versionCode = Number.parseInt(meta.version_code ?? "0", 10);
      const versionName = (meta.version_name ?? "").trim();
      const commitSha = (meta.commit_sha ?? "").trim();
      const releaseNotes = (meta.release_notes ?? "").trim();
      const sha256 = (meta.sha256 ?? "").trim().toLowerCase();
      const publishedAt = (
        meta.published_at ??
        (head.uploaded instanceof Date ? head.uploaded.toISOString() : "")
      ).trim();
      const sizeBytes =
        typeof head.size === "number" && head.size > 0
          ? head.size
          : Number.parseInt(meta.size_bytes ?? "0", 10) || 0;

      if (!Number.isFinite(versionCode) || versionCode <= 0 || !versionName) {
        return jsonResponse(
          { available: false, channel: "alpha" },
          200,
          noCacheHeaders
        );
      }

      const versionQuery = encodeURIComponent(
        `${versionCode}-${commitSha || versionName}`
      );
      return jsonResponse(
        {
          available: true,
          channel: "alpha",
          version_code: versionCode,
          version_name: versionName,
          commit_sha: commitSha,
          release_notes: releaseNotes,
          published_at: publishedAt,
          apk_size_bytes: sizeBytes,
          apk_sha256: sha256,
          apk_url: `${url.origin}/v1/app-update/apk?v=${versionQuery}`,
        },
        200,
        noCacheHeaders
      );
    }

    if ((method === "GET" || method === "HEAD") && path === "/v1/app-update/apk") {
      const headOrBody =
        method === "HEAD"
          ? await env.PDFS.head(ALPHA_APK_R2_KEY)
          : null;
      const bodyObj =
        method === "GET"
          ? await env.PDFS.get(ALPHA_APK_R2_KEY)
          : null;
      const object = headOrBody ?? bodyObj;
      if (!object) {
        return jsonResponse(
          { error: "Alpha APK has not been published yet" },
          404,
          CORS_HEADERS
        );
      }

      const meta = object.customMetadata ?? {};
      const safeVer = (meta.version_name ?? "alpha")
        .trim()
        .replace(/[^A-Za-z0-9._-]/g, "_") || "alpha";
      const sha256 = (meta.sha256 ?? "").trim().toLowerCase();

      const headers = new Headers(CORS_HEADERS);
      headers.set("Content-Type", "application/vnd.android.package-archive");
      headers.set(
        "Content-Disposition",
        `attachment; filename="JKettilah-${safeVer}.apk"`
      );
      headers.set(
        "Cache-Control",
        url.searchParams.has("v") ? "public, max-age=3600" : "no-store"
      );
      if (typeof object.size === "number" && object.size > 0) {
        headers.set("Content-Length", String(object.size));
      }
      if (sha256) {
        headers.set("X-APK-SHA256", sha256);
        headers.set("ETag", `"${sha256}"`);
      } else if (object.httpEtag) {
        headers.set("ETag", object.httpEtag);
      }

      return new Response(bodyObj ? bodyObj.body : null, { status: 200, headers });
    }

    // -----------------------------------------------------------------------
    // Internal Scraper API (/internal/*)
    // -----------------------------------------------------------------------
    if (path.startsWith("/internal/")) {
      const authError = await checkInternalAuth(request, env);
      if (authError) return authError;

      const sourceMatch = path.match(/^\/internal\/sources\/([^/]+)$/);
      if (method === "GET" && sourceMatch?.[1]) {
        const sourceId = decodeURIComponent(sourceMatch[1]);
        const source = await env.DB.prepare(`SELECT * FROM sources WHERE id = ?`)
          .bind(sourceId)
          .first<SourceRow>();
        if (!source) {
          return jsonResponse({ error: "Source not found" }, 404);
        }
        const { results } = await env.DB.prepare(
          `SELECT id, official_url, pdf_r2_key, pdf_sha256, pdf_last_modified, notified_at, ai_summarized, removed_at
           FROM notices WHERE site_key = ?
           ORDER BY discovered_at DESC
           LIMIT ?`
        )
          .bind(source.site_key, KNOWN_NOTICES_LIMIT)
          .all();
        return jsonResponse({ source, known_notices: results });
      }

      if (method === "GET" && path === "/internal/notices/recent-audit") {
        const rawDays = Number.parseInt(
          url.searchParams.get("days") ?? String(DEFAULT_AUDIT_DAYS),
          10
        );
        const days = Number.isFinite(rawDays)
          ? Math.min(Math.max(rawDays, 1), MAX_AUDIT_DAYS)
          : DEFAULT_AUDIT_DAYS;
        const rawLimit = Number.parseInt(
          url.searchParams.get("limit") ?? String(DEFAULT_AUDIT_LIMIT),
          10
        );
        const limit = Number.isFinite(rawLimit)
          ? Math.min(Math.max(rawLimit, 1), 1000)
          : DEFAULT_AUDIT_LIMIT;
        const cutoffDate = isoDateDaysAgo(days);
        const siteParam = url.searchParams.get("site")?.trim();

        const where: string[] = [
          "removed_at IS NULL",
          "COALESCE(issued_date, substr(discovered_at, 1, 10)) >= ?",
        ];
        const params: (string | number)[] = [cutoffDate];

        if (siteParam) {
          const sites = siteParam
            .split(",")
            .map((s) => s.trim().toLowerCase())
            .filter((s) => s.length > 0);
          if (sites.length === 1) {
            where.push("site_key = ?");
            params.push(sites[0]!);
          } else if (sites.length > 1) {
            where.push(`site_key IN (${sites.map(() => "?").join(", ")})`);
            params.push(...sites);
          }
        }

        const { results } = await env.DB.prepare(
          `SELECT id, site_key, source_id, official_url, issued_date, discovered_at,
                  pdf_r2_key, missing_checks, last_verified_at
           FROM notices
           WHERE ${where.join(" AND ")}
           ORDER BY COALESCE(issued_date, substr(discovered_at, 1, 10)) DESC, discovered_at DESC
           LIMIT ?`
        )
          .bind(...params, limit)
          .all();

        return jsonResponse({
          cutoff_date: cutoffDate,
          days,
          count: results.length,
          items: results,
        });
      }

      if (method === "POST" && path === "/internal/notices/audit-results") {
        const body = (await request.json().catch(() => ({}))) as Partial<NoticeAuditResultsPayload>;
        if (!Array.isArray(body.results)) {
          return jsonResponse({ error: "results array is required" }, 400);
        }
        const rawThreshold =
          typeof body.confirm_threshold === "number"
            ? Math.floor(body.confirm_threshold)
            : DEFAULT_REMOVE_CONFIRM_THRESHOLD;
        const confirmThreshold = Math.min(Math.max(rawThreshold, 1), 5);
        const now = new Date().toISOString();

        let alive = 0;
        let missingPending = 0;
        let confirmedRemoved = 0;
        let r2Deleted = 0;
        let errors = 0;

        for (const entry of body.results) {
          const noticeId = typeof entry?.id === "string" ? entry.id.trim() : "";
          const status = entry?.status;
          if (!noticeId) continue;

          if (status === "alive") {
            const res = await env.DB.prepare(
              `UPDATE notices
               SET missing_checks = 0,
                   last_verified_at = ?
               WHERE id = ? AND removed_at IS NULL`
            )
              .bind(now, noticeId)
              .run();
            if ((res.meta?.changes ?? 0) > 0) {
              alive += 1;
            }
          } else if (status === "missing") {
            const row = await env.DB.prepare(
              `SELECT id, pdf_r2_key, missing_checks, removed_at FROM notices WHERE id = ?`
            )
              .bind(noticeId)
              .first<{
                id: string;
                pdf_r2_key: string | null;
                missing_checks: number | null;
                removed_at: string | null;
              }>();

            if (!row || row.removed_at) continue;

            if (row.pdf_r2_key) {
              await env.PDFS.delete(row.pdf_r2_key).catch(() => undefined);
              r2Deleted += 1;
            }

            const nextMissing = (row.missing_checks ?? 0) + 1;
            if (nextMissing >= confirmThreshold) {
              await env.DB.prepare(
                `UPDATE notices
                 SET removed_at = ?,
                     pdf_r2_key = NULL,
                     pdf_last_modified = NULL,
                     missing_checks = ?,
                     last_verified_at = ?,
                     updated_at = ?
                 WHERE id = ?`
              )
                .bind(now, nextMissing, now, now, noticeId)
                .run();
              confirmedRemoved += 1;
            } else {
              // Strike 1: immediately drop the R2 mirror so withdrawn PDFs stop being served,
              // while keeping the notice visible until a second check confirms permanent deletion.
              await env.DB.prepare(
                `UPDATE notices
                 SET pdf_r2_key = NULL,
                     pdf_last_modified = NULL,
                     missing_checks = ?,
                     last_verified_at = ?,
                     updated_at = ?
                 WHERE id = ?`
              )
                .bind(nextMissing, now, now, noticeId)
                .run();
              missingPending += 1;
            }
          } else {
            errors += 1;
          }
        }

        return jsonResponse({
          ok: true,
          confirm_threshold: confirmThreshold,
          alive,
          missing_pending: missingPending,
          confirmed_removed: confirmedRemoved,
          r2_deleted: r2Deleted,
          errors,
        });
      }

      if (method === "POST" && path === "/internal/pdfs/prune") {
        const body = (await request.json().catch(() => ({}))) as {
          on_or_before?: string;
          retention_days?: number;
        };
        let cutoff = body.on_or_before?.trim();
        if (!cutoff && typeof body.retention_days === "number" && Number.isFinite(body.retention_days)) {
          const clampedDays = Math.min(Math.max(Math.floor(body.retention_days), 1), 365);
          cutoff = isoDateDaysAgo(clampedDays);
        }
        if (!cutoff || !/^\d{4}-\d{2}-\d{2}$/.test(cutoff)) {
          return jsonResponse(
            { error: "on_or_before (YYYY-MM-DD) or retention_days is required" },
            400
          );
        }
        const { results } = await env.DB.prepare(
          `SELECT id, pdf_r2_key FROM notices
           WHERE pdf_r2_key IS NOT NULL
             AND COALESCE(issued_date, substr(discovered_at, 1, 10)) <= ?`
        )
          .bind(cutoff)
          .all<{ id: string; pdf_r2_key: string }>();

        for (const row of results) {
          if (row.pdf_r2_key) {
            await env.PDFS.delete(row.pdf_r2_key).catch(() => undefined);
          }
        }

        if (results.length > 0) {
          const now = new Date().toISOString();
          await env.DB.prepare(
            `UPDATE notices
             SET pdf_r2_key = NULL,
                 pdf_last_modified = NULL,
                 updated_at = ?
             WHERE pdf_r2_key IS NOT NULL
               AND COALESCE(issued_date, substr(discovered_at, 1, 10)) <= ?`
          )
            .bind(now, cutoff)
            .run();
        }

        return jsonResponse({ ok: true, on_or_before: cutoff, pruned: results.length });
      }

      if (method === "PUT" && path.startsWith("/internal/pdfs/")) {
        const key = path.slice("/internal/pdfs/".length);
        if (!key || key.includes("..") || key.startsWith("/") || !key.endsWith(".pdf")) {
          return jsonResponse({ error: "Invalid PDF key" }, 400);
        }
        if (!request.body) {
          return jsonResponse({ error: "Empty request body" }, 400);
        }
        await env.PDFS.put(key, request.body, {
          httpMetadata: { contentType: "application/pdf" },
          customMetadata: {
            sha256: request.headers.get("X-PDF-SHA256") ?? "",
            official_url: request.headers.get("X-Official-URL") ?? "",
          },
        });
        return jsonResponse({ ok: true, key });
      }

      if (method === "PUT" && path === "/internal/app-update/apk") {
        if (!request.body) {
          return jsonResponse({ error: "Empty APK request body" }, 400);
        }
        const versionCode = Number.parseInt(
          request.headers.get("X-Version-Code")?.trim() ?? "",
          10
        );
        const versionName = (request.headers.get("X-Version-Name") ?? "").trim();
        if (!Number.isFinite(versionCode) || versionCode <= 0 || !versionName) {
          return jsonResponse(
            { error: "Valid X-Version-Code and X-Version-Name headers are required" },
            400
          );
        }

        const commitSha = (request.headers.get("X-Commit-Sha") ?? "")
          .trim()
          .slice(0, 40);
        const sha256 = (request.headers.get("X-APK-SHA256") ?? "")
          .trim()
          .toLowerCase();
        if (sha256 && !/^[0-9a-f]{64}$/.test(sha256)) {
          return jsonResponse(
            { error: "X-APK-SHA256 must be a 64-char hex digest" },
            400
          );
        }

        const notesB64 = request.headers.get("X-Release-Notes-Base64");
        const decodedNotes = notesB64 ? decodeBase64Utf8(notesB64) : null;
        const releaseNotes = (
          decodedNotes ??
          request.headers.get("X-Release-Notes") ??
          ""
        )
          .trim()
          .slice(0, MAX_RELEASE_NOTES_CHARS);
        const publishedAt = new Date().toISOString();

        await env.PDFS.put(ALPHA_APK_R2_KEY, request.body, {
          httpMetadata: { contentType: "application/vnd.android.package-archive" },
          customMetadata: {
            version_code: String(versionCode),
            version_name: versionName,
            commit_sha: commitSha,
            release_notes: releaseNotes,
            sha256,
            published_at: publishedAt,
          },
        });

        return jsonResponse({
          ok: true,
          key: ALPHA_APK_R2_KEY,
          version_code: versionCode,
          version_name: versionName,
          commit_sha: commitSha,
          published_at: publishedAt,
        });
      }

      if (method === "POST" && path === "/internal/notices") {
        const payload = (await request.json()) as UpsertNoticePayload;
        if (
          !payload.id ||
          !payload.site_key ||
          !payload.source_id ||
          !payload.official_url ||
          !payload.raw_title ||
          !payload.notification_title ||
          !payload.one_line_summary
        ) {
          return jsonResponse({ error: "Missing required fields" }, 400);
        }

        const category = (VALID_CATEGORIES as readonly string[]).includes(payload.category)
          ? payload.category
          : "general";
        const now = new Date().toISOString();
        const notifiedAt = payload.mark_notified ? now : null;
        const clearPdf = Boolean(payload.clear_pdf);

        if (clearPdf) {
          const existingPdf = await env.DB.prepare(
            `SELECT pdf_r2_key FROM notices WHERE id = ?`
          )
            .bind(payload.id)
            .first<{ pdf_r2_key: string | null }>();
          if (existingPdf?.pdf_r2_key) {
            await env.PDFS.delete(existingPdf.pdf_r2_key).catch(() => undefined);
          }
        }

        await env.DB.prepare(
          `INSERT INTO notices (
              id, site_key, source_id, official_url, raw_title, category,
              advt_number, issued_date, apply_start_date, apply_end_date, event_date,
              total_posts, fee_summary, departments_json, qualifications_json,
              cadres_json, notification_title, one_line_summary, detailed_summary,
              highlights_json, ai_summarized, ai_model, pdf_r2_key, pdf_sha256,
              pdf_last_modified, pdf_size_bytes, pdf_page_count, pdf_is_scanned,
              notified_at, discovered_at, updated_at
           ) VALUES (
              ?, ?, ?, ?, ?, ?,
              ?, ?, ?, ?, ?,
              ?, ?, ?, ?,
              ?, ?, ?, ?,
              ?, ?, ?, ?, ?,
              ?, ?, ?, ?,
              ?, ?, ?
           )
           ON CONFLICT(id) DO UPDATE SET
              raw_title = CASE
                  WHEN length(excluded.raw_title) > length(notices.raw_title)
                  THEN excluded.raw_title ELSE notices.raw_title
              END,
              category = excluded.category,
              advt_number = COALESCE(excluded.advt_number, notices.advt_number),
              issued_date = COALESCE(excluded.issued_date, notices.issued_date),
              apply_start_date = COALESCE(excluded.apply_start_date, notices.apply_start_date),
              apply_end_date = COALESCE(excluded.apply_end_date, notices.apply_end_date),
              event_date = COALESCE(excluded.event_date, notices.event_date),
              total_posts = COALESCE(excluded.total_posts, notices.total_posts),
              fee_summary = COALESCE(excluded.fee_summary, notices.fee_summary),
              departments_json = excluded.departments_json,
              qualifications_json = excluded.qualifications_json,
              cadres_json = excluded.cadres_json,
              notification_title = excluded.notification_title,
              one_line_summary = excluded.one_line_summary,
              detailed_summary = excluded.detailed_summary,
              highlights_json = excluded.highlights_json,
              ai_summarized = excluded.ai_summarized,
              ai_model = excluded.ai_model,
              pdf_r2_key = CASE WHEN ? THEN NULL ELSE COALESCE(excluded.pdf_r2_key, notices.pdf_r2_key) END,
              pdf_sha256 = COALESCE(excluded.pdf_sha256, notices.pdf_sha256),
              pdf_last_modified = CASE WHEN ? THEN NULL ELSE COALESCE(excluded.pdf_last_modified, notices.pdf_last_modified) END,
              pdf_size_bytes = COALESCE(excluded.pdf_size_bytes, notices.pdf_size_bytes),
              pdf_page_count = COALESCE(excluded.pdf_page_count, notices.pdf_page_count),
              pdf_is_scanned = CASE WHEN excluded.pdf_sha256 IS NOT NULL THEN excluded.pdf_is_scanned ELSE notices.pdf_is_scanned END,
              removed_at = NULL,
              missing_checks = 0,
              notified_at = COALESCE(notices.notified_at, excluded.notified_at),
              updated_at = excluded.updated_at`
        )
          .bind(
            payload.id,
            payload.site_key,
            payload.source_id,
            payload.official_url,
            payload.raw_title,
            category,
            payload.advt_number ?? null,
            payload.issued_date ?? null,
            payload.apply_start_date ?? null,
            payload.apply_end_date ?? null,
            payload.event_date ?? null,
            payload.total_posts ?? null,
            payload.fee_summary ?? null,
            JSON.stringify(payload.departments ?? []),
            JSON.stringify(payload.qualifications ?? []),
            JSON.stringify(payload.cadres ?? []),
            payload.notification_title,
            payload.one_line_summary,
            payload.detailed_summary ?? null,
            JSON.stringify(payload.highlights ?? []),
            payload.ai_summarized ? 1 : 0,
            payload.ai_model ?? null,
            clearPdf ? null : (payload.pdf_r2_key ?? null),
            payload.pdf_sha256 ?? null,
            clearPdf ? null : (payload.pdf_last_modified ?? null),
            payload.pdf_size_bytes ?? null,
            payload.pdf_page_count ?? null,
            payload.pdf_is_scanned ? 1 : 0,
            notifiedAt,
            now,
            now,
            clearPdf ? 1 : 0,
            clearPdf ? 1 : 0
          )
          .run();

        return jsonResponse({ ok: true, id: payload.id });
      }

      const claimNotifyMatch = path.match(/^\/internal\/notices\/([^/]+)\/claim-notify$/);
      if (method === "POST" && claimNotifyMatch?.[1]) {
        const id = decodeURIComponent(claimNotifyMatch[1]);
        const body = (await request.json().catch(() => ({}))) as { force?: boolean };
        const force = Boolean(body.force);
        const now = new Date().toISOString();

        const res = force
          ? await env.DB.prepare(
              `UPDATE notices SET notified_at = ?, updated_at = ? WHERE id = ?`
            )
              .bind(now, now, id)
              .run()
          : await env.DB.prepare(
              `UPDATE notices
               SET notified_at = ?, updated_at = ?
               WHERE id = ? AND notified_at IS NULL`
            )
              .bind(now, now, id)
              .run();

        const claimed = (res.meta?.changes ?? 0) > 0;
        return jsonResponse({ ok: true, id, claimed, notified_at: claimed ? now : null });
      }

      const releaseNotifyMatch = path.match(/^\/internal\/notices\/([^/]+)\/release-notify$/);
      if (method === "POST" && releaseNotifyMatch?.[1]) {
        const id = decodeURIComponent(releaseNotifyMatch[1]);
        const now = new Date().toISOString();
        await env.DB.prepare(
          `UPDATE notices SET notified_at = NULL, updated_at = ? WHERE id = ?`
        )
          .bind(now, id)
          .run();
        return jsonResponse({ ok: true, id });
      }

      const notifiedMatch = path.match(/^\/internal\/notices\/([^/]+)\/notified$/);
      if (method === "POST" && notifiedMatch?.[1]) {
        const id = decodeURIComponent(notifiedMatch[1]);
        const now = new Date().toISOString();
        await env.DB.prepare(
          `UPDATE notices SET notified_at = COALESCE(notified_at, ?), updated_at = ? WHERE id = ?`
        )
          .bind(now, now, id)
          .run();
        return jsonResponse({ ok: true, id, notified_at: now });
      }

      const statusMatch = path.match(/^\/internal\/sources\/([^/]+)\/sync-status$/);
      if (method === "POST" && statusMatch?.[1]) {
        const sourceId = decodeURIComponent(statusMatch[1]);
        const payload = (await request.json()) as SyncStatusPayload;
        const now = new Date().toISOString();

        if (payload.status === "error") {
          await env.DB.prepare(
            `UPDATE sources
             SET last_checked_at = ?,
                 consecutive_failures = consecutive_failures + 1,
                 last_error = ?
             WHERE id = ?`
          )
            .bind(now, payload.error_message ?? "Unknown error", sourceId)
            .run();
        } else {
          const changed = (payload.items_new ?? 0) > 0 || (payload.items_updated ?? 0) > 0;
          await env.DB.prepare(
            `UPDATE sources
             SET last_checked_at = ?,
                 last_modified_header = COALESCE(?, last_modified_header),
                 last_etag = COALESCE(?, last_etag),
                 last_content_length = COALESCE(?, last_content_length),
                 last_changed_at = CASE WHEN ? THEN ? ELSE last_changed_at END,
                 consecutive_failures = 0,
                 last_error = NULL
             WHERE id = ?`
          )
            .bind(
              now,
              payload.last_modified_header ?? null,
              payload.last_etag ?? null,
              payload.last_content_length ?? null,
              changed ? 1 : 0,
              now,
              sourceId
            )
            .run();
        }

        await env.DB.prepare(
          `INSERT INTO sync_runs (source_id, started_at, finished_at, status, items_found, items_new, items_updated, error_message)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
        )
          .bind(
            sourceId,
            payload.started_at,
            now,
            payload.status,
            payload.items_found ?? 0,
            payload.items_new ?? 0,
            payload.items_updated ?? 0,
            payload.error_message ?? null
          )
          .run();

        const cutoffIso = new Date(
          Date.now() - SYNC_RUN_RETENTION_DAYS * 24 * 60 * 60 * 1000
        ).toISOString();
        await env.DB.prepare(
          `DELETE FROM sync_runs WHERE datetime(started_at) < datetime(?)`
        )
          .bind(cutoffIso)
          .run();

        return jsonResponse({ ok: true });
      }
    }

    return jsonResponse({ error: "Not found" }, 404, CORS_HEADERS);
  },

  async scheduled(
    controller: ScheduledController,
    env: Env,
    ctx: ExecutionContext
  ): Promise<void> {
    ctx.waitUntil(runHeadWatcher(env, controller.cron));
  },
} satisfies ExportedHandler<Env>;
