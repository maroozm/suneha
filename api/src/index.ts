import { Hono } from "hono";
import { cors } from "hono/cors";
import {
  Env,
  NoticeDto,
  NoticeRow,
  SourceRow,
  SyncStatusPayload,
  UpsertNoticePayload,
  VALID_CATEGORIES,
} from "./types";

const app = new Hono<{ Bindings: Env }>();

app.use(
  "/v1/*",
  cors({
    origin: "*",
    allowMethods: ["GET", "HEAD", "OPTIONS"],
    allowHeaders: ["Content-Type", "If-None-Match"],
  })
);

function safeJsonArray(raw: string | null | undefined): string[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.map(String) : [];
  } catch {
    return [];
  }
}

function toNoticeDto(row: NoticeRow, origin: string): NoticeDto {
  return {
    id: row.id,
    site_key: row.site_key,
    source_id: row.source_id,
    official_url: row.official_url,
    cached_pdf_url: row.pdf_r2_key ? `${origin}/v1/notices/${row.id}/pdf` : null,
    raw_title: row.raw_title,
    category: row.category,
    advt_number: row.advt_number,
    issued_date: row.issued_date,
    apply_start_date: row.apply_start_date,
    apply_end_date: row.apply_end_date,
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
    pdf_size_bytes: row.pdf_size_bytes,
    pdf_page_count: row.pdf_page_count,
    pdf_is_scanned: row.pdf_is_scanned === 1,
    discovered_at: row.discovered_at,
    updated_at: row.updated_at,
  };
}

async function constantTimeEqual(a: string, b: string): Promise<boolean> {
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

// Protect all /internal/* endpoints with Bearer INGEST_API_KEY
app.use("/internal/*", async (c, next) => {
  const expected = c.env.INGEST_API_KEY;
  if (!expected) {
    return c.json({ error: "INGEST_API_KEY is not configured" }, 500);
  }
  const authHeader = c.req.header("Authorization") ?? "";
  const match = authHeader.match(/^Bearer\s+(.+)$/i);
  if (!match?.[1] || !(await constantTimeEqual(match[1], expected))) {
    return c.json({ error: "Unauthorized" }, 401);
  }
  await next();
});

// ---------------------------------------------------------------------------
// Public API (/v1/*)
// ---------------------------------------------------------------------------

app.get("/", (c) =>
  c.json({
    service: "suneha-api",
    disclaimer:
      "Suneha is an independent app and is not affiliated with or endorsed by JKSSB or any government entity.",
    docs: "/v1/health",
  })
);

app.get("/v1/health", async (c) => {
  const { results } = await c.env.DB.prepare(
    `SELECT id, site_key, display_name, last_checked_at, last_changed_at, consecutive_failures
     FROM sources WHERE enabled = 1 ORDER BY id`
  ).all();

  const totalRow = await c.env.DB.prepare(
    `SELECT COUNT(*) AS count FROM notices`
  ).first<{ count: number }>();

  return c.json({
    status: "ok",
    total_notices: totalRow?.count ?? 0,
    sources: results,
    timestamp: new Date().toISOString(),
  });
});

app.get("/v1/sources", async (c) => {
  const { results } = await c.env.DB.prepare(
    `SELECT id, site_key, display_name, source_url, last_checked_at, last_changed_at, enabled
     FROM sources WHERE enabled = 1 ORDER BY site_key, id`
  ).all();

  return c.json({
    disclaimer:
      "Suneha aggregates publicly available notices for convenience and does not represent any government body. Always verify details against the linked official portals.",
    sources: results,
  });
});

app.get("/v1/notices", async (c) => {
  const origin = new URL(c.req.url).origin;
  const site = c.req.query("site")?.trim();
  const categoryParam = c.req.query("category")?.trim();
  const query = c.req.query("q")?.trim();
  const activeOnly = c.req.query("active_only") === "true";

  const rawLimit = Number.parseInt(c.req.query("limit") ?? "20", 10);
  const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 50) : 20;
  const rawOffset = Number.parseInt(c.req.query("offset") ?? "0", 10);
  const offset = Number.isFinite(rawOffset) ? Math.max(rawOffset, 0) : 0;

  const where: string[] = [];
  const params: (string | number)[] = [];

  if (site) {
    where.push("site_key = ?");
    params.push(site);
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
      `(raw_title LIKE ? OR notification_title LIKE ? OR one_line_summary LIKE ? OR departments_json LIKE ? OR qualifications_json LIKE ? OR advt_number LIKE ?)`
    );
    params.push(like, like, like, like, like, like);
  }

  if (activeOnly) {
    where.push(`apply_end_date IS NOT NULL AND apply_end_date >= date('now')`);
  }

  const whereClause = where.length > 0 ? `WHERE ${where.join(" AND ")}` : "";

  const countRow = await c.env.DB.prepare(
    `SELECT COUNT(*) AS count FROM notices ${whereClause}`
  )
    .bind(...params)
    .first<{ count: number }>();

  const total = countRow?.count ?? 0;

  const { results } = await c.env.DB.prepare(
    `SELECT * FROM notices ${whereClause}
     ORDER BY COALESCE(issued_date, substr(discovered_at, 1, 10)) DESC, discovered_at DESC
     LIMIT ? OFFSET ?`
  )
    .bind(...params, limit, offset)
    .all<NoticeRow>();

  return c.json({
    items: results.map((row) => toNoticeDto(row, origin)),
    pagination: {
      total,
      limit,
      offset,
      has_more: offset + results.length < total,
    },
  });
});

app.get("/v1/notices/:id", async (c) => {
  const origin = new URL(c.req.url).origin;
  const id = c.req.param("id");
  const row = await c.env.DB.prepare(`SELECT * FROM notices WHERE id = ?`)
    .bind(id)
    .first<NoticeRow>();

  if (!row) {
    return c.json({ error: "Notice not found" }, 404);
  }

  return c.json({
    item: toNoticeDto(row, origin),
    disclaimer: "AI-generated summary — always verify exact dates and eligibility in the official PDF.",
  });
});

app.get("/v1/notices/:id/pdf", async (c) => {
  const id = c.req.param("id");
  const row = await c.env.DB.prepare(
    `SELECT id, pdf_r2_key, pdf_sha256, official_url FROM notices WHERE id = ?`
  )
    .bind(id)
    .first<{
      id: string;
      pdf_r2_key: string | null;
      pdf_sha256: string | null;
      official_url: string;
    }>();

  if (!row || !row.pdf_r2_key) {
    return c.json({ error: "Cached PDF not found" }, 404);
  }

  const expectedEtag = row.pdf_sha256 ? `"${row.pdf_sha256}"` : null;
  if (expectedEtag && c.req.header("If-None-Match") === expectedEtag) {
    return c.body(null, 304);
  }

  const object = await c.env.PDFS.get(row.pdf_r2_key);
  if (!object) {
    return c.json({ error: "PDF object missing from storage" }, 404);
  }

  const headers = new Headers();
  headers.set("Content-Type", "application/pdf");
  headers.set("Cache-Control", "public, max-age=31536000, immutable");
  headers.set("Content-Disposition", `inline; filename="suneha-${row.id}.pdf"`);
  headers.set("X-Official-Source", row.official_url);
  if (expectedEtag) {
    headers.set("ETag", expectedEtag);
  } else {
    headers.set("ETag", object.httpEtag);
  }

  return new Response(object.body, { status: 200, headers });
});

// ---------------------------------------------------------------------------
// Internal Scraper API (/internal/*)
// ---------------------------------------------------------------------------

app.get("/internal/sources/:sourceId", async (c) => {
  const sourceId = c.req.param("sourceId");
  const source = await c.env.DB.prepare(`SELECT * FROM sources WHERE id = ?`)
    .bind(sourceId)
    .first<SourceRow>();

  if (!source) {
    return c.json({ error: "Source not found" }, 404);
  }

  // Return all known notices for the same site_key so overlapping feeds
  // (e.g. jkssb_whatsnew and jkssb_advertisements) deduplicate cleanly.
  const { results } = await c.env.DB.prepare(
    `SELECT id, official_url, pdf_sha256, pdf_last_modified, notified_at, ai_summarized
     FROM notices WHERE site_key = ?`
  )
    .bind(source.site_key)
    .all<{
      id: string;
      official_url: string;
      pdf_sha256: string | null;
      pdf_last_modified: string | null;
      notified_at: string | null;
      ai_summarized: number;
    }>();

  return c.json({
    source,
    known_notices: results,
  });
});

app.put("/internal/pdfs/*", async (c) => {
  const key = c.req.path.replace(/^\/internal\/pdfs\//, "");
  if (!key || key.includes("..") || key.startsWith("/") || !key.endsWith(".pdf")) {
    return c.json({ error: "Invalid PDF key" }, 400);
  }
  const body = c.req.raw.body;
  if (!body) {
    return c.json({ error: "Empty request body" }, 400);
  }

  const sha256 = c.req.header("X-PDF-SHA256") ?? "";
  const officialUrl = c.req.header("X-Official-URL") ?? "";

  await c.env.PDFS.put(key, body, {
    httpMetadata: { contentType: "application/pdf" },
    customMetadata: {
      sha256,
      official_url: officialUrl,
    },
  });

  return c.json({ ok: true, key });
});

app.post("/internal/notices", async (c) => {
  const payload = await c.req.json<UpsertNoticePayload>();

  if (
    !payload.id ||
    !payload.site_key ||
    !payload.source_id ||
    !payload.official_url ||
    !payload.raw_title ||
    !payload.notification_title ||
    !payload.one_line_summary
  ) {
    return c.json({ error: "Missing required fields" }, 400);
  }

  const category = (VALID_CATEGORIES as readonly string[]).includes(payload.category)
    ? payload.category
    : "general";

  const now = new Date().toISOString();
  const notifiedAt = payload.mark_notified ? now : null;

  await c.env.DB.prepare(
    `INSERT INTO notices (
        id, site_key, source_id, official_url, raw_title, category,
        advt_number, issued_date, apply_start_date, apply_end_date,
        total_posts, fee_summary, departments_json, qualifications_json,
        cadres_json, notification_title, one_line_summary, detailed_summary,
        highlights_json, ai_summarized, ai_model, pdf_r2_key, pdf_sha256,
        pdf_last_modified, pdf_size_bytes, pdf_page_count, pdf_is_scanned,
        notified_at, discovered_at, updated_at
     ) VALUES (
        ?, ?, ?, ?, ?, ?,
        ?, ?, ?, ?,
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
        pdf_r2_key = COALESCE(excluded.pdf_r2_key, notices.pdf_r2_key),
        pdf_sha256 = COALESCE(excluded.pdf_sha256, notices.pdf_sha256),
        pdf_last_modified = COALESCE(excluded.pdf_last_modified, notices.pdf_last_modified),
        pdf_size_bytes = COALESCE(excluded.pdf_size_bytes, notices.pdf_size_bytes),
        pdf_page_count = COALESCE(excluded.pdf_page_count, notices.pdf_page_count),
        pdf_is_scanned = excluded.pdf_is_scanned,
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
      payload.pdf_r2_key ?? null,
      payload.pdf_sha256 ?? null,
      payload.pdf_last_modified ?? null,
      payload.pdf_size_bytes ?? null,
      payload.pdf_page_count ?? null,
      payload.pdf_is_scanned ? 1 : 0,
      notifiedAt,
      now,
      now
    )
    .run();

  return c.json({ ok: true, id: payload.id });
});

app.post("/internal/notices/:id/notified", async (c) => {
  const id = c.req.param("id");
  const now = new Date().toISOString();
  await c.env.DB.prepare(
    `UPDATE notices SET notified_at = COALESCE(notified_at, ?), updated_at = ? WHERE id = ?`
  )
    .bind(now, now, id)
    .run();

  return c.json({ ok: true, id, notified_at: now });
});

app.post("/internal/sources/:sourceId/sync-status", async (c) => {
  const sourceId = c.req.param("sourceId");
  const payload = await c.req.json<SyncStatusPayload>();
  const now = new Date().toISOString();

  if (payload.status === "error") {
    await c.env.DB.prepare(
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
    await c.env.DB.prepare(
      `UPDATE sources
       SET last_checked_at = ?,
           last_modified_header = COALESCE(?, last_modified_header),
           last_etag = COALESCE(?, last_etag),
           last_changed_at = CASE WHEN ? THEN ? ELSE last_changed_at END,
           consecutive_failures = 0,
           last_error = NULL
       WHERE id = ?`
    )
      .bind(
        now,
        payload.last_modified_header ?? null,
        payload.last_etag ?? null,
        changed ? 1 : 0,
        now,
        sourceId
      )
      .run();
  }

  await c.env.DB.prepare(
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

  return c.json({ ok: true });
});

export default app;
