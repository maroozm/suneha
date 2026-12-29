import assert from "node:assert/strict";
import { describe, it } from "node:test";
import api, {
  PUBLIC_CACHE_CONTROL,
  checkInternalAuth,
  computeWeakEtag,
  constantTimeEqual,
  etagMatches,
  safeJsonArray,
  toNoticeDto,
} from "../.test-dist/index.js";

const worker = api.default;

function createFakeDb(handlers = {}) {
  const queries = [];

  function makeStatement(sql, params = []) {
    return {
      bind(...nextParams) {
        return makeStatement(sql, nextParams);
      },
      async all() {
        queries.push({ op: "all", sql, params });
        if (handlers.all) return handlers.all(sql, params);
        return { results: [] };
      },
      async first() {
        queries.push({ op: "first", sql, params });
        if (handlers.first) return handlers.first(sql, params);
        return null;
      },
      async run() {
        queries.push({ op: "run", sql, params });
        if (handlers.run) return handlers.run(sql, params);
        return { success: true };
      },
    };
  }

  return {
    queries,
    prepare(sql) {
      return makeStatement(sql);
    },
  };
}

function makeEnv(db, ingestApiKey = "secret-key") {
  return {
    DB: db,
    PDFS: {
      async get() {
        return null;
      },
      async put() {},
      async delete() {},
    },
    INGEST_API_KEY: ingestApiKey,
  };
}

const sampleNoticeRow = {
  id: "notice-1",
  site_key: "jkssb",
  source_id: "jkssb_whatsnew",
  official_url: "https://jkssb.nic.in/Pdf/Notice1.pdf",
  raw_title: "Advertisement Notice No. 01 of 2027",
  category: "advertisement",
  advt_number: "01 of 2027",
  issued_date: "2026-12-28",
  apply_start_date: "2027-01-01",
  apply_end_date: "2027-01-31",
  event_date: null,
  total_posts: 150,
  fee_summary: "Rs. 600",
  departments_json: '["Home Department"]',
  qualifications_json: '["Graduation"]',
  cadres_json: '["UT"]',
  notification_title: "JKSSB Advt 01/2027 — 150 Posts",
  one_line_summary: "150 posts • Graduation • Apply by 31 Jan 2027",
  detailed_summary: "Detailed summary text",
  highlights_json: '["150 vacancies"]',
  ai_summarized: 1,
  ai_model: "gemini-2.5-flash-lite",
  pdf_r2_key: "jkssb/notice-1.pdf",
  pdf_sha256: "abc123",
  pdf_last_modified: null,
  pdf_size_bytes: 20480,
  pdf_page_count: 3,
  pdf_is_scanned: 0,
  notified_at: null,
  discovered_at: "2026-12-29T10:00:00Z",
  updated_at: "2026-12-29T10:00:00Z",
};

describe("api helpers", () => {
  it("safeJsonArray parses valid arrays and falls back safely", () => {
    assert.deepEqual(safeJsonArray('["a", 2]'), ["a", "2"]);
    assert.deepEqual(safeJsonArray("{}"), []);
    assert.deepEqual(safeJsonArray("not-json"), []);
    assert.deepEqual(safeJsonArray(null), []);
  });

  it("toNoticeDto maps rows and derives cached_pdf_url only when R2 key exists", () => {
    const withPdf = toNoticeDto(sampleNoticeRow, "https://api.example.com");
    assert.equal(withPdf.cached_pdf_url, "https://api.example.com/v1/notices/notice-1/pdf");
    assert.equal(withPdf.ai_summarized, true);
    assert.equal(withPdf.pdf_is_scanned, false);
    assert.deepEqual(withPdf.departments, ["Home Department"]);

    const withoutPdf = toNoticeDto({ ...sampleNoticeRow, pdf_r2_key: null }, "https://api.example.com");
    assert.equal(withoutPdf.cached_pdf_url, null);
  });

  it("computeWeakEtag and etagMatches support weak comparison and lists", async () => {
    const etag = await computeWeakEtag('{"ok":true}');
    assert.match(etag, /^W\/"[0-9a-f]{24}"$/);
    assert.equal(etagMatches(etag, etag), true);
    assert.equal(etagMatches(etag.slice(2), etag), true);
    assert.equal(etagMatches(`"other", ${etag}`, etag), true);
    assert.equal(etagMatches("*", etag), true);
    assert.equal(etagMatches('"other"', etag), false);
    assert.equal(etagMatches(null, etag), false);
  });

  it("constantTimeEqual and checkInternalAuth enforce bearer token", async () => {
    assert.equal(await constantTimeEqual("abc", "abc"), true);
    assert.equal(await constantTimeEqual("abc", "abd"), false);
    assert.equal(await constantTimeEqual("abc", "abcd"), false);

    const db = createFakeDb();
    const missingConfig = await checkInternalAuth(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew"),
      makeEnv(db, "")
    );
    assert.equal(missingConfig?.status, 500);

    const unauthorized = await checkInternalAuth(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew", {
        headers: { Authorization: "Bearer wrong" },
      }),
      makeEnv(db, "secret-key")
    );
    assert.equal(unauthorized?.status, 401);

    const authorized = await checkInternalAuth(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew", {
        headers: { Authorization: "Bearer secret-key" },
      }),
      makeEnv(db, "secret-key")
    );
    assert.equal(authorized, null);
  });
});

describe("public edge caching routes", () => {
  it("GET /v1/sources sets Cache-Control, weak ETag, and returns 304 on match", async () => {
    const db = createFakeDb({
      all: async () => ({
        results: [
          {
            id: "jkssb_whatsnew",
            site_key: "jkssb",
            display_name: "JKSSB — What's New",
            source_url: "https://jkssb.nic.in/Whatsnew.html",
            last_checked_at: null,
            last_changed_at: null,
            enabled: 1,
          },
        ],
      }),
    });
    const env = makeEnv(db);

    const first = await worker.fetch(new Request("https://api.example.com/v1/sources"), env);
    assert.equal(first.status, 200);
    assert.equal(first.headers.get("Cache-Control"), PUBLIC_CACHE_CONTROL);
    const etag = first.headers.get("ETag");
    assert.ok(etag?.startsWith('W/"'));
    const body = await first.json();
    assert.equal(body.sources.length, 1);

    const second = await worker.fetch(
      new Request("https://api.example.com/v1/sources", {
        headers: { "If-None-Match": etag },
      }),
      env
    );
    assert.equal(second.status, 304);
    assert.equal(second.headers.get("Cache-Control"), PUBLIC_CACHE_CONTROL);
    assert.equal(second.headers.get("ETag"), etag);
    assert.equal(await second.text(), "");
  });

  it("GET /v1/notices clamps pagination, applies filters, and supports 304", async () => {
    const db = createFakeDb({
      first: async () => ({ count: 1 }),
      all: async () => ({ results: [sampleNoticeRow] }),
    });
    const env = makeEnv(db);

    const req = new Request(
      "https://api.example.com/v1/notices?site=jkssb&category=advertisement,date_extension&q=police&active_only=true&limit=999&offset=-5"
    );
    const resp = await worker.fetch(req, env);
    assert.equal(resp.status, 200);
    assert.equal(resp.headers.get("Cache-Control"), PUBLIC_CACHE_CONTROL);
    const etag = resp.headers.get("ETag");
    assert.ok(etag?.startsWith('W/"'));

    const payload = await resp.json();
    assert.equal(payload.pagination.limit, 50);
    assert.equal(payload.pagination.offset, 0);
    assert.equal(payload.items[0].id, "notice-1");

    const listQuery = db.queries.find((q) => q.op === "all");
    assert.ok(listQuery);
    assert.match(listQuery.sql, /site_key = \?/);
    assert.match(listQuery.sql, /category IN \(\?, \?\)/);
    assert.match(listQuery.sql, /apply_end_date >= date\('now'\)/);
    assert.equal(listQuery.params.at(-2), 50);
    assert.equal(listQuery.params.at(-1), 0);

    const notModified = await worker.fetch(
      new Request(req.url, { headers: { "If-None-Match": etag } }),
      env
    );
    assert.equal(notModified.status, 304);
  });

  it("GET /v1/notices/:id caches hits and does not cache 404s", async () => {
    const db = createFakeDb({
      first: async (_sql, params) => (params[0] === "notice-1" ? sampleNoticeRow : null),
    });
    const env = makeEnv(db);

    const hit = await worker.fetch(new Request("https://api.example.com/v1/notices/notice-1"), env);
    assert.equal(hit.status, 200);
    assert.equal(hit.headers.get("Cache-Control"), PUBLIC_CACHE_CONTROL);
    const etag = hit.headers.get("ETag");
    assert.ok(etag?.startsWith('W/"'));

    const revalidated = await worker.fetch(
      new Request("https://api.example.com/v1/notices/notice-1", {
        headers: { "If-None-Match": etag },
      }),
      env
    );
    assert.equal(revalidated.status, 304);

    const miss = await worker.fetch(new Request("https://api.example.com/v1/notices/missing"), env);
    assert.equal(miss.status, 404);
    assert.equal(miss.headers.get("Cache-Control"), null);
  });
});

describe("internal housekeeping routes", () => {
  it("GET /internal/sources/:sourceId bounds known_notices to latest 1000 rows", async () => {
    const db = createFakeDb({
      first: async () => ({
        id: "jkssb_whatsnew",
        site_key: "jkssb",
        display_name: "JKSSB",
        source_url: "https://jkssb.nic.in/Whatsnew.html",
        last_modified_header: null,
        last_etag: null,
        last_checked_at: null,
        last_changed_at: null,
        consecutive_failures: 0,
        last_error: null,
        enabled: 1,
      }),
      all: async () => ({ results: [{ id: "notice-1" }] }),
    });
    const env = makeEnv(db);

    const denied = await worker.fetch(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew"),
      env
    );
    assert.equal(denied.status, 401);

    const resp = await worker.fetch(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew", {
        headers: { Authorization: "Bearer secret-key" },
      }),
      env
    );
    assert.equal(resp.status, 200);
    const knownQuery = db.queries.find((q) => q.op === "all");
    assert.ok(knownQuery);
    assert.match(knownQuery.sql, /ORDER BY discovered_at DESC\s+LIMIT \?/);
    assert.deepEqual(knownQuery.params, ["jkssb", 1000]);
  });

  it("POST /internal/sources/:sourceId/sync-status prunes sync_runs older than 14 days", async () => {
    const db = createFakeDb();
    const env = makeEnv(db);
    const before = Date.now();

    const resp = await worker.fetch(
      new Request("https://api.example.com/internal/sources/jkssb_whatsnew/sync-status", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          started_at: new Date().toISOString(),
          status: "ok",
          items_found: 5,
          items_new: 1,
        }),
      }),
      env
    );
    const after = Date.now();
    assert.equal(resp.status, 200);

    const pruneQuery = db.queries.find((q) => q.op === "run" && q.sql.includes("DELETE FROM sync_runs"));
    assert.ok(pruneQuery);
    assert.match(pruneQuery.sql, /datetime\(started_at\) < datetime\(\?\)/);
    const cutoffMs = Date.parse(pruneQuery.params[0]);
    const fourteenDaysMs = 14 * 24 * 60 * 60 * 1000;
    assert.ok(cutoffMs >= before - fourteenDaysMs - 1000);
    assert.ok(cutoffMs <= after - fourteenDaysMs + 1000);
  });
});
