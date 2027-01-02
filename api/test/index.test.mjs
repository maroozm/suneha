import assert from "node:assert/strict";
import { describe, it } from "node:test";
import api, {
  PDF_CACHE_CONTROL,
  PUBLIC_CACHE_CONTROL,
  checkInternalAuth,
  computeWeakEtag,
  constantTimeEqual,
  etagMatches,
  safeJsonArray,
  toNoticeDto,
} from "../.test-dist/index.js";
import {
  BURST_MIN_COOLDOWN_SECONDS,
  DYNAMIC_CONTENT_LENGTH_MIN_DELTA,
  SAME_SNAPSHOT_COOLDOWN_SECONDS,
  buildHeadFingerprint,
  buildWatcherFetchTarget,
  evaluateHeadChange,
  extractCoejuDetParams,
  extractEffectiveContentLength,
  extractJkpscNidFromUrl,
  runHeadWatcher,
} from "../.test-dist/watcher.js";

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
  const objects = new Map();
  return {
    DB: db,
    PDFS: {
      async head(key) {
        const entry = objects.get(key);
        if (!entry) return null;
        return {
          key,
          size: entry.bytes.byteLength,
          httpEtag: `"etag-${key}"`,
          uploaded: entry.uploaded,
          customMetadata: entry.customMetadata,
        };
      },
      async get(key) {
        const entry = objects.get(key);
        if (!entry) return null;
        return {
          key,
          size: entry.bytes.byteLength,
          httpEtag: `"etag-${key}"`,
          uploaded: entry.uploaded,
          customMetadata: entry.customMetadata,
          body: new ReadableStream({
            start(controller) {
              controller.enqueue(entry.bytes);
              controller.close();
            },
          }),
        };
      },
      async put(key, body, options = {}) {
        const buf = await new Response(body).arrayBuffer();
        objects.set(key, {
          bytes: new Uint8Array(buf),
          customMetadata: options.customMetadata ?? {},
          httpMetadata: options.httpMetadata ?? {},
          uploaded: new Date("2027-01-01T17:00:00Z"),
        });
      },
      async delete(key) {
        objects.delete(key);
      },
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
    assert.equal(withPdf.pdf_sha256, "abc123");
    assert.equal(withPdf.is_removed, false);
    assert.equal(withPdf.removed_at, null);
    assert.equal(withPdf.ai_summarized, true);
    assert.equal(withPdf.pdf_is_scanned, false);
    assert.deepEqual(withPdf.departments, ["Home Department"]);

    const withoutPdf = toNoticeDto({ ...sampleNoticeRow, pdf_r2_key: null }, "https://api.example.com");
    assert.equal(withoutPdf.cached_pdf_url, null);

    const removed = toNoticeDto(
      { ...sampleNoticeRow, removed_at: "2027-01-01T12:00:00Z" },
      "https://api.example.com"
    );
    assert.equal(removed.is_removed, true);
    assert.equal(removed.removed_at, "2027-01-01T12:00:00Z");
    assert.equal(removed.cached_pdf_url, null);
    assert.equal(removed.pdf_sha256, null);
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

  it("GET /v1/notices supports comma-separated multi-site filtering", async () => {
    const db = createFakeDb({
      first: async () => ({ count: 2 }),
      all: async () => ({ results: [sampleNoticeRow] }),
    });
    const env = makeEnv(db);

    const resp = await worker.fetch(
      new Request("https://api.example.com/v1/notices?site=JKSSB,ku"),
      env
    );
    assert.equal(resp.status, 200);
    const listQuery = db.queries.find((q) => q.op === "all");
    assert.ok(listQuery);
    assert.match(listQuery.sql, /site_key IN \(\?, \?\)/);
    assert.deepEqual(listQuery.params.slice(0, 2), ["jkssb", "ku"]);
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

  it("POST /internal/notices/:id/claim-notify atomically prevents duplicate pushes", async () => {
    let notifiedAt = null;
    const db = createFakeDb({
      run: async (sql, params) => {
        if (sql.includes("WHERE id = ? AND notified_at IS NULL")) {
          if (notifiedAt === null) {
            notifiedAt = params[0];
            return { success: true, meta: { changes: 1 } };
          }
          return { success: true, meta: { changes: 0 } };
        }
        if (sql.includes("SET notified_at = NULL")) {
          notifiedAt = null;
          return { success: true, meta: { changes: 1 } };
        }
        return { success: true, meta: { changes: 1 } };
      },
    });
    const env = makeEnv(db);

    const firstClaim = await worker.fetch(
      new Request("https://api.example.com/internal/notices/notice-1/claim-notify", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ force: false }),
      }),
      env
    );
    assert.equal(firstClaim.status, 200);
    assert.equal((await firstClaim.json()).claimed, true);

    const duplicateClaim = await worker.fetch(
      new Request("https://api.example.com/internal/notices/notice-1/claim-notify", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ force: false }),
      }),
      env
    );
    assert.equal(duplicateClaim.status, 200);
    assert.equal((await duplicateClaim.json()).claimed, false);

    const release = await worker.fetch(
      new Request("https://api.example.com/internal/notices/notice-1/release-notify", {
        method: "POST",
        headers: { Authorization: "Bearer secret-key" },
      }),
      env
    );
    assert.equal(release.status, 200);

    const retryClaim = await worker.fetch(
      new Request("https://api.example.com/internal/notices/notice-1/claim-notify", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ force: false }),
      }),
      env
    );
    assert.equal((await retryClaim.json()).claimed, true);
  });
});

describe("multi-website and burst HEAD watcher", () => {
  it("dispatches separate per-site workflows concurrently and does not let site A cooldown block site B or new bursts", async () => {
    assert.equal(SAME_SNAPSHOT_COOLDOWN_SECONDS, 300);
    assert.equal(BURST_MIN_COOLDOWN_SECONDS, 60);

    const sources = [
      {
        id: "jkssb_whatsnew",
        site_key: "jkssb",
        display_name: "JKSSB",
        source_url: "https://jkssb.example.gov/Whatsnew.html",
        last_modified_header: "Mon, 29 Dec 2026 10:00:00 GMT",
        last_etag: null,
        last_content_length: 1000,
        last_head_checked_at: null,
        last_checked_at: null,
        last_changed_at: null,
        consecutive_failures: 0,
        last_error: null,
        enabled: 1,
      },
      {
        id: "jkpsc_whatsnew",
        site_key: "jkpsc",
        display_name: "JKPSC",
        source_url: "https://jkpsc.example.gov/Whatsnew.html",
        last_modified_header: "Mon, 29 Dec 2026 10:00:00 GMT",
        last_etag: null,
        last_content_length: 2000,
        last_head_checked_at: null,
        last_checked_at: null,
        last_changed_at: null,
        consecutive_failures: 0,
        last_error: null,
        enabled: 1,
      },
    ];

    const stateRows = new Map();
    const db = createFakeDb({
      all: async (sql) => {
        if (sql.includes("FROM sources")) return { results: sources };
        return { results: [] };
      },
      first: async (sql, params) => {
        if (sql.includes("FROM watcher_state")) {
          return stateRows.get(params[0]) ?? null;
        }
        return null;
      },
      run: async (sql, params) => {
        if (sql.includes("INSERT OR IGNORE INTO watcher_state")) {
          const [key, updatedAt] = params;
          if (!stateRows.has(key)) {
            stateRows.set(key, {
              key,
              last_dispatched_at: null,
              last_dispatch_reason: null,
              last_dispatch_status: null,
              updated_at: updatedAt,
            });
          }
          return { success: true, meta: { changes: 1 } };
        }
        if (sql.includes("UPDATE watcher_state") && sql.includes("AND (")) {
          const [
            nowIso,
            fingerprint,
            updatedAt,
            key,
            sameFp,
            nowSameIso,
            sameCooldownSec,
            diffFp,
            nowDiffIso,
            burstCooldownSec,
          ] = params;
          const row = stateRows.get(key);
          const elapsedSec = row?.last_dispatched_at
            ? (Date.parse(nowSameIso) - Date.parse(row.last_dispatched_at)) / 1000
            : Infinity;
          const prevFp = row?.last_dispatch_reason ?? "";
          const allowed =
            !row?.last_dispatched_at ||
            (prevFp === sameFp && elapsedSec >= sameCooldownSec) ||
            (prevFp !== diffFp && elapsedSec >= burstCooldownSec);
          if (!allowed) {
            return { success: true, meta: { changes: 0 } };
          }
          stateRows.set(key, {
            key,
            last_dispatched_at: nowIso,
            last_dispatch_reason: fingerprint,
            last_dispatch_status: null,
            updated_at: updatedAt,
          });
          return { success: true, meta: { changes: 1 } };
        }
        return { success: true, meta: { changes: 1 } };
      },
    });

    const originalFetch = globalThis.fetch;
    const dispatchedBodies = [];
    let jkssbLen = "1400";
    let jkpscChanged = false;

    globalThis.fetch = async (input, init) => {
      const url = typeof input === "string" ? input : input.url;
      if (url.includes("jkssb.example.gov")) {
        return new Response(null, {
          status: 200,
          headers: {
            "last-modified": "Tue, 30 Dec 2026 12:00:00 GMT",
            "content-length": jkssbLen,
          },
        });
      }
      if (url.includes("jkpsc.example.gov")) {
        return new Response(null, {
          status: jkpscChanged ? 200 : 304,
          headers: jkpscChanged
            ? {
                "last-modified": "Tue, 30 Dec 2026 12:01:00 GMT",
                "content-length": "2600",
              }
            : {},
        });
      }
      if (url.includes("api.github.com")) {
        dispatchedBodies.push(JSON.parse(init.body));
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch URL: ${url}`);
    };

    try {
      const env = {
        ...makeEnv(db),
        GITHUB_DISPATCH_TOKEN: "ghp_test",
        GITHUB_REPO: "maroozm/suneha",
        GITHUB_WORKFLOW_FILE: "scrape.yml",
        GITHUB_WORKFLOW_REF: "main",
      };

      // Tick 1: Only JKSSB changed -> dispatches site=jkssb
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 1);
      assert.deepEqual(dispatchedBodies[0].inputs, {
        limit: "15",
        site: "jkssb",
        sources: "jkssb_whatsnew",
      });

      // Tick 2 (immediately after, JKSSB still same snapshot 1400, JKPSC now changes!):
      // JKSSB is deduplicated by its 300s same-snapshot cooldown, while JKPSC dispatches immediately!
      jkpscChanged = true;
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 2);
      assert.deepEqual(dispatchedBodies[1].inputs, {
        limit: "15",
        site: "jkpsc",
        sources: "jkpsc_whatsnew",
      });

      // Tick 3 (2 minutes later: JKSSB uploads 3 more notices -> content-length changes 1400 -> 1950!):
      // Backdate JKSSB's last_dispatched_at by 120s (>= 60s burst floor, < 300s same-snapshot lock).
      const jkssbState = stateRows.get("source:jkssb_whatsnew");
      jkssbState.last_dispatched_at = new Date(Date.now() - 120_000).toISOString();
      jkssbLen = "1950";
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 3);
      assert.deepEqual(dispatchedBodies[2].inputs, {
        limit: "15",
        site: "jkssb",
        sources: "jkssb_whatsnew",
      });
    } finally {
      globalThis.fetch = originalFetch;
    }

    const ev = evaluateHeadChange(
      { last_modified_header: null, last_etag: null, last_content_length: 100 },
      200,
      new Headers({ "content-length": "250" })
    );
    assert.equal(ev.changed, true);
    assert.equal(buildHeadFingerprint(ev), "lm=|etag=|len=250");
  });

  it("ignores tiny dynamic ASP.NET Content-Length jitter while triggering instantly on new JKPSC lookahead nids", async () => {
    assert.equal(DYNAMIC_CONTENT_LENGTH_MIN_DELTA, 120);
    assert.equal(
      extractJkpscNidFromUrl("https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18060&type=n"),
      18060
    );

    // 2-byte ASP.NET counter drift (170041 -> 170043) on dynamic homepage must NOT false-trigger
    const jitterEval = evaluateHeadChange(
      { last_modified_header: null, last_etag: null, last_content_length: 170041 },
      200,
      new Headers({ "content-length": "170043" })
    );
    assert.equal(jitterEval.changed, false);
    assert.equal(jitterEval.reason, "unchanged_dynamic_jitter");

    const jkpscSource = {
      id: "jkpsc_whatsnew",
      site_key: "jkpsc",
      display_name: "JKPSC",
      source_url: "https://jkpsc.nic.in/",
      last_modified_header: null,
      last_etag: null,
      last_content_length: 170041,
      last_head_checked_at: null,
      last_checked_at: null,
      last_changed_at: null,
      consecutive_failures: 0,
      last_error: null,
      enabled: 1,
    };

    const stateRows = new Map();
    const db = createFakeDb({
      all: async (sql) => {
        if (sql.includes("FROM sources")) return { results: [jkpscSource] };
        if (sql.includes("FROM notices") && sql.includes("site_key = 'jkpsc'")) {
          return {
            results: [
              { official_url: "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18060&type=n" },
            ],
          };
        }
        return { results: [] };
      },
      first: async (sql, params) => {
        if (sql.includes("FROM watcher_state")) return stateRows.get(params[0]) ?? null;
        return null;
      },
      run: async (sql, params) => {
        if (sql.includes("INSERT OR IGNORE INTO watcher_state")) {
          const [key, updatedAt] = params;
          if (!stateRows.has(key)) {
            stateRows.set(key, {
              key,
              last_dispatched_at: null,
              last_dispatch_reason: null,
              last_dispatch_status: null,
              updated_at: updatedAt,
            });
          }
          return { success: true, meta: { changes: 1 } };
        }
        if (sql.includes("UPDATE watcher_state") && sql.includes("AND (")) {
          const [nowIso, fingerprint, updatedAt, key] = params;
          stateRows.set(key, {
            key,
            last_dispatched_at: nowIso,
            last_dispatch_reason: fingerprint,
            last_dispatch_status: null,
            updated_at: updatedAt,
          });
          return { success: true, meta: { changes: 1 } };
        }
        return { success: true, meta: { changes: 1 } };
      },
    });

    const originalFetch = globalThis.fetch;
    const dispatchedBodies = [];
    let publishedNid18062 = false;

    globalThis.fetch = async (input, init) => {
      const url = typeof input === "string" ? input : input.url;
      if (url === "https://jkpsc.nic.in/") {
        return new Response(null, {
          status: 200,
          headers: { "content-length": "170043" }, // +2 bytes jitter only
        });
      }
      if (url.includes("Downloader1.ashx")) {
        if (publishedNid18062 && url.includes("nid=18062")) {
          return new Response(null, {
            status: 200,
            headers: {
              "content-length": "512000",
              "content-disposition": "attachment;filename=KAS Prelim Schedule 31_12_2026.pdf",
            },
          });
        }
        return new Response(null, { status: 200, headers: { "content-length": "0" } });
      }
      if (url.includes("api.github.com")) {
        dispatchedBodies.push(JSON.parse(init.body));
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch URL: ${url}`);
    };

    try {
      const env = {
        ...makeEnv(db),
        GITHUB_DISPATCH_TOKEN: "ghp_test",
      };

      // Tick 1: Only +2 byte jitter and no new nid -> 0 dispatches!
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 0);

      // Tick 2: JKPSC publishes nid=18062 (skipping deleted draft 18061) -> dispatches immediately!
      publishedNid18062 = true;
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 1);
      assert.deepEqual(dispatchedBodies[0].inputs, {
        limit: "15",
        site: "jkpsc",
        sources: "jkpsc_whatsnew",
      });
    } finally {
      globalThis.fetch = originalFetch;
    }

    // Verify Mumbai relay URL & Bearer header rewriting for India-geofenced sites only
    const relayed = buildWatcherFetchTarget(
      "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18061&type=n",
      "jkpsc",
      { "User-Agent": "SunehaBot" },
      {
        INDIA_RELAY_URL: "https://suneha-india-relay.vercel.app/api/relay",
        INDIA_RELAY_KEY: "mumbai-secret",
      }
    );
    assert.equal(
      relayed.fetchUrl,
      "https://suneha-india-relay.vercel.app/api/relay?url=https%3A%2F%2Fjkpsc.nic.in%2FPdf%2FDownloader1.ashx%3Fnid%3D18061%26type%3Dn"
    );
    assert.equal(relayed.headers.Authorization, "Bearer mumbai-secret");

    const directJkssb = buildWatcherFetchTarget(
      "https://jkssb.nic.in/Whatsnew.html",
      "jkssb",
      { "User-Agent": "SunehaBot" },
      {
        INDIA_RELAY_URL: "https://suneha-india-relay.vercel.app/api/relay",
        INDIA_RELAY_KEY: "mumbai-secret",
      }
    );
    assert.equal(directJkssb.fetchUrl, "https://jkssb.nic.in/Whatsnew.html");
    assert.equal(directJkssb.headers.Authorization, undefined);

    assert.equal(
      extractEffectiveContentLength(
        new Headers({ "content-length": "0", "x-upstream-content-length": "1639214" })
      ),
      1639214
    );
  });

  it("avoids flapping on chunked coeju.com HEAD responses and dispatches on new det.aspx IDs", async () => {
    assert.deepEqual(
      extractCoejuDetParams("https://www.coeju.com/det.aspx?type=1&id=14461"),
      { type: 1, id: 14461 }
    );
    assert.deepEqual(
      extractCoejuDetParams("https://www.coeju.com/det.aspx?type=2&id=5056"),
      { type: 2, id: 5056 }
    );
    assert.equal(extractCoejuDetParams("https://www.coeju.com/onlinerrportal.pdf"), null);

    const coejuSource = {
      id: "ju_coe_exams",
      site_key: "ju",
      display_name: "University of Jammu — Controller of Examinations (COEJU)",
      source_url: "https://www.coeju.com/",
      last_modified_header: null,
      last_etag: null,
      last_content_length: null,
      last_head_checked_at: "2027-01-01T10:00:00Z",
      last_checked_at: "2027-01-01T10:00:00Z",
      last_changed_at: "2027-01-01T10:00:00Z",
      consecutive_failures: 0,
      last_error: null,
      enabled: 1,
    };

    const stateRows = new Map();
    const db = createFakeDb({
      all: async (sql) => {
        if (sql.includes("FROM sources")) return { results: [coejuSource] };
        if (sql.includes("FROM notices") && sql.includes("site_key = 'ju'")) {
          return {
            results: [
              { official_url: "https://www.coeju.com/det.aspx?type=1&id=14461" },
              { official_url: "https://www.coeju.com/det.aspx?type=2&id=5056" },
            ],
          };
        }
        return { results: [] };
      },
      first: async (sql, params) => {
        if (sql.includes("FROM watcher_state")) return stateRows.get(params[0]) ?? null;
        return null;
      },
      run: async (sql, params) => {
        if (sql.includes("INSERT OR IGNORE INTO watcher_state")) {
          const [key, updatedAt] = params;
          if (!stateRows.has(key)) {
            stateRows.set(key, {
              key,
              last_dispatched_at: null,
              last_dispatch_reason: null,
              last_dispatch_status: null,
              updated_at: updatedAt,
            });
          }
          return { success: true, meta: { changes: 1 } };
        }
        if (sql.includes("UPDATE watcher_state") && sql.includes("AND (")) {
          const [nowIso, fingerprint, updatedAt, key] = params;
          stateRows.set(key, {
            key,
            last_dispatched_at: nowIso,
            last_dispatch_reason: fingerprint,
            last_dispatch_status: null,
            updated_at: updatedAt,
          });
          return { success: true, meta: { changes: 1 } };
        }
        return { success: true, meta: { changes: 1 } };
      },
    });

    const originalFetch = globalThis.fetch;
    const dispatchedBodies = [];
    let publishedType1Id14462 = false;

    globalThis.fetch = async (input, init) => {
      const url = typeof input === "string" ? input : input.url;
      if (url === "https://www.coeju.com/") {
        return new Response(null, { status: 200 }); // chunked: no LM, ETag, or CL
      }
      if (url.includes("coeju.com/det.aspx")) {
        if (publishedType1Id14462 && url.includes("type=1&id=14462")) {
          return new Response('<form id="form1"><input id="Button1" value="DOWNLOAD" /></form>', {
            status: 200,
          });
        }
        return new Response('<form id="form1"><span id="lbldata"></span></form>', {
          status: 200,
        });
      }
      if (url.includes("api.github.com")) {
        dispatchedBodies.push(JSON.parse(init.body));
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch URL: ${url}`);
    };

    try {
      const env = { ...makeEnv(db), GITHUB_DISPATCH_TOKEN: "ghp_test" };
      // Tick 1: chunked HEAD with no metadata and no new det.aspx IDs -> 0 dispatches!
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 0);

      // Tick 2: COEJU publishes type=1&id=14462 -> dispatches immediately for ju_coe_exams!
      publishedType1Id14462 = true;
      await runHeadWatcher(env, "*/3 * * * *");
      assert.equal(dispatchedBodies.length, 1);
      assert.deepEqual(dispatchedBodies[0].inputs, {
        limit: "15",
        site: "ju",
        sources: "ju_coe_exams",
      });
    } finally {
      globalThis.fetch = originalFetch;
    }
  });
});

describe("alpha in-app APK updater routes", () => {
  it("returns available=false when no alpha APK exists, then publishes and streams verified APK", async () => {
    const db = createFakeDb();
    const env = makeEnv(db, "secret-key");

    // 1. Before any upload
    const emptyCheck = await worker.fetch(
      new Request("https://api.example.com/v1/app-update"),
      env
    );
    assert.equal(emptyCheck.status, 200);
    assert.deepEqual(await emptyCheck.json(), {
      available: false,
      channel: "alpha",
    });

    const missingApk = await worker.fetch(
      new Request("https://api.example.com/v1/app-update/apk"),
      env
    );
    assert.equal(missingApk.status, 404);

    // 2. Unauthorized upload rejected
    const unauth = await worker.fetch(
      new Request("https://api.example.com/internal/app-update/apk", {
        method: "PUT",
        body: "fake-apk",
      }),
      env
    );
    assert.equal(unauth.status, 401);

    // 3. Valid authenticated upload with UTF-8 base64 release notes
    const apkBytes = new TextEncoder().encode("PK\x03\x04dummy-suneha-alpha-apk-binary");
    const sha256 = "a".repeat(64);
    const notes = "Clean inbox & website filtering\n• Instant OTA alpha updater";
    const notesB64 = Buffer.from(notes, "utf8").toString("base64");

    const uploadResp = await worker.fetch(
      new Request("https://api.example.com/internal/app-update/apk", {
        method: "PUT",
        headers: {
          Authorization: "Bearer secret-key",
          "X-Version-Code": "129",
          "X-Version-Name": "0.1.0-alpha.29",
          "X-Commit-Sha": "a0786e7",
          "X-APK-SHA256": sha256,
          "X-Release-Notes-Base64": notesB64,
        },
        body: apkBytes,
      }),
      env
    );
    assert.equal(uploadResp.status, 200);
    const uploadJson = await uploadResp.json();
    assert.equal(uploadJson.ok, true);
    assert.equal(uploadJson.version_code, 129);

    // 4. Public update check returns metadata + versioned download URL
    const checkResp = await worker.fetch(
      new Request("https://api.example.com/v1/app-update"),
      env
    );
    assert.equal(checkResp.status, 200);
    const meta = await checkResp.json();
    assert.equal(meta.available, true);
    assert.equal(meta.version_code, 129);
    assert.equal(meta.version_name, "0.1.0-alpha.29");
    assert.equal(meta.commit_sha, "a0786e7");
    assert.equal(meta.release_notes, notes);
    assert.equal(meta.apk_size_bytes, apkBytes.byteLength);
    assert.equal(meta.apk_sha256, sha256);
    assert.equal(
      meta.apk_url,
      "https://api.example.com/v1/app-update/apk?v=129-a0786e7"
    );

    // 5. Public APK download streams exact bytes & headers
    const downloadResp = await worker.fetch(new Request(meta.apk_url), env);
    assert.equal(downloadResp.status, 200);
    assert.equal(
      downloadResp.headers.get("Content-Type"),
      "application/vnd.android.package-archive"
    );
    assert.equal(
      downloadResp.headers.get("Content-Disposition"),
      'attachment; filename="JKettilah-0.1.0-alpha.29.apk"'
    );
    assert.equal(
      downloadResp.headers.get("Content-Length"),
      String(apkBytes.byteLength)
    );
    assert.equal(downloadResp.headers.get("X-APK-SHA256"), sha256);
    const downloaded = new Uint8Array(await downloadResp.arrayBuffer());
    assert.deepEqual(downloaded, apkBytes);
  });
});

describe("PDF lifecycle guards, revalidation cache headers, and 24h liveness audit", () => {
  it("GET /v1/notices/:id/pdf uses revalidatable Cache-Control and blocks removed notices", async () => {
    const noticeRows = new Map([
      [
        "live-1",
        {
          id: "live-1",
          pdf_r2_key: "jkssb/2027/live-1.pdf",
          pdf_sha256: "deadbeef",
          official_url: "https://jkssb.nic.in/Pdf/live-1.pdf",
          removed_at: null,
        },
      ],
      [
        "removed-1",
        {
          id: "removed-1",
          pdf_r2_key: "jkssb/2027/removed-1.pdf",
          pdf_sha256: "cafebabe",
          official_url: "https://jkssb.nic.in/Pdf/removed-1.pdf",
          removed_at: "2027-01-01T10:00:00Z",
        },
      ],
    ]);
    const db = createFakeDb({
      first: async (_sql, params) => noticeRows.get(params[0]) ?? null,
    });
    const env = makeEnv(db);
    await env.PDFS.put("jkssb/2027/live-1.pdf", new TextEncoder().encode("%PDF-1.7 live"));
    await env.PDFS.put("jkssb/2027/removed-1.pdf", new TextEncoder().encode("%PDF-1.7 gone"));

    const liveResp = await worker.fetch(
      new Request("https://api.example.com/v1/notices/live-1/pdf"),
      env
    );
    assert.equal(liveResp.status, 200);
    assert.equal(liveResp.headers.get("Cache-Control"), PDF_CACHE_CONTROL);
    assert.ok(!liveResp.headers.get("Cache-Control")?.includes("immutable"));
    assert.equal(liveResp.headers.get("ETag"), '"deadbeef"');

    const removedResp = await worker.fetch(
      new Request("https://api.example.com/v1/notices/removed-1/pdf"),
      env
    );
    assert.equal(removedResp.status, 404);
  });

  it("GET /internal/notices/recent-audit scopes active notices to the requested window", async () => {
    const db = createFakeDb({
      all: async () => ({
        results: [
          {
            id: "recent-1",
            site_key: "jkssb",
            source_id: "jkssb_whatsnew",
            official_url: "https://jkssb.nic.in/Pdf/recent-1.pdf",
            issued_date: "2027-01-01",
            discovered_at: "2027-01-01T08:00:00Z",
            pdf_r2_key: "jkssb/2027/recent-1.pdf",
            missing_checks: 0,
            last_verified_at: null,
          },
        ],
      }),
    });
    const env = makeEnv(db);

    const resp = await worker.fetch(
      new Request("https://api.example.com/internal/notices/recent-audit?days=15&site=JKSSB", {
        headers: { Authorization: "Bearer secret-key" },
      }),
      env
    );
    assert.equal(resp.status, 200);
    const body = await resp.json();
    assert.equal(body.days, 15);
    assert.equal(body.count, 1);

    const auditQuery = db.queries.find((q) => q.op === "all");
    assert.ok(auditQuery);
    assert.match(auditQuery.sql, /removed_at IS NULL/);
    assert.match(auditQuery.sql, /site_key = \?/);
    assert.equal(auditQuery.params[1], "jkssb");
  });

  it("POST /internal/notices/audit-results drops R2 on strike 1 and marks removed on strike 2", async () => {
    const rows = new Map([
      [
        "n-miss",
        {
          id: "n-miss",
          pdf_r2_key: "jkssb/2027/n-miss.pdf",
          missing_checks: 0,
          removed_at: null,
        },
      ],
      [
        "n-alive",
        {
          id: "n-alive",
          pdf_r2_key: "jkssb/2027/n-alive.pdf",
          missing_checks: 1,
          removed_at: null,
        },
      ],
    ]);

    const db = createFakeDb({
      first: async (_sql, params) => {
        const r = rows.get(params[0]);
        return r ? { ...r } : null;
      },
      run: async (sql, params) => {
        if (sql.includes("SET missing_checks = 0")) {
          const r = rows.get(params[1]);
          if (r && !r.removed_at) {
            r.missing_checks = 0;
            return { success: true, meta: { changes: 1 } };
          }
          return { success: true, meta: { changes: 0 } };
        }
        if (sql.includes("SET removed_at = ?")) {
          const [removedAt, nextMissing, , , id] = params;
          const r = rows.get(id);
          if (r) {
            r.removed_at = removedAt;
            r.pdf_r2_key = null;
            r.missing_checks = nextMissing;
          }
          return { success: true, meta: { changes: 1 } };
        }
        if (sql.includes("SET pdf_r2_key = NULL") && sql.includes("missing_checks = ?")) {
          const [nextMissing, , , id] = params;
          const r = rows.get(id);
          if (r) {
            r.pdf_r2_key = null;
            r.missing_checks = nextMissing;
          }
          return { success: true, meta: { changes: 1 } };
        }
        return { success: true, meta: { changes: 1 } };
      },
    });
    const env = makeEnv(db);
    await env.PDFS.put("jkssb/2027/n-miss.pdf", new TextEncoder().encode("%PDF-1.7"));
    await env.PDFS.put("jkssb/2027/n-alive.pdf", new TextEncoder().encode("%PDF-1.7"));

    // Day 1: strike 1 on n-miss (R2 deleted immediately, still visible), alive resets n-alive, error ignored
    const day1Resp = await worker.fetch(
      new Request("https://api.example.com/internal/notices/audit-results", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          confirm_threshold: 2,
          results: [
            { id: "n-miss", status: "missing" },
            { id: "n-alive", status: "alive" },
            { id: "n-timeout", status: "error" },
          ],
        }),
      }),
      env
    );
    assert.equal(day1Resp.status, 200);
    const day1 = await day1Resp.json();
    assert.equal(day1.alive, 1);
    assert.equal(day1.missing_pending, 1);
    assert.equal(day1.confirmed_removed, 0);
    assert.equal(day1.r2_deleted, 1);
    assert.equal(day1.errors, 1);
    assert.equal(await env.PDFS.head("jkssb/2027/n-miss.pdf"), null);
    assert.ok(await env.PDFS.head("jkssb/2027/n-alive.pdf"));
    assert.equal(rows.get("n-miss").removed_at, null);
    assert.equal(rows.get("n-miss").missing_checks, 1);
    assert.equal(rows.get("n-alive").missing_checks, 0);

    // Day 2: strike 2 on n-miss confirms removal
    const day2Resp = await worker.fetch(
      new Request("https://api.example.com/internal/notices/audit-results", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          confirm_threshold: 2,
          results: [{ id: "n-miss", status: "missing" }],
        }),
      }),
      env
    );
    assert.equal(day2Resp.status, 200);
    const day2 = await day2Resp.json();
    assert.equal(day2.confirmed_removed, 1);
    assert.ok(rows.get("n-miss").removed_at);
    assert.equal(rows.get("n-miss").missing_checks, 2);
  });

  it("POST /internal/pdfs/prune supports retention_days and preserves PDF metadata columns", async () => {
    const db = createFakeDb({
      all: async () => ({
        results: [{ id: "old-1", pdf_r2_key: "jkssb/2026/old-1.pdf" }],
      }),
    });
    const env = makeEnv(db);
    await env.PDFS.put("jkssb/2026/old-1.pdf", new TextEncoder().encode("%PDF-1.7"));

    const resp = await worker.fetch(
      new Request("https://api.example.com/internal/pdfs/prune", {
        method: "POST",
        headers: {
          Authorization: "Bearer secret-key",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ retention_days: 14 }),
      }),
      env
    );
    assert.equal(resp.status, 200);
    const body = await resp.json();
    assert.equal(body.ok, true);
    assert.equal(body.pruned, 1);
    assert.match(body.on_or_before, /^\d{4}-\d{2}-\d{2}$/);
    assert.equal(await env.PDFS.head("jkssb/2026/old-1.pdf"), null);

    const updateQuery = db.queries.find(
      (q) => q.op === "run" && q.sql.includes("UPDATE notices")
    );
    assert.ok(updateQuery);
    assert.match(updateQuery.sql, /pdf_r2_key = NULL/);
    assert.ok(!updateQuery.sql.includes("pdf_size_bytes = NULL"));
    assert.ok(!updateQuery.sql.includes("pdf_page_count = NULL"));
    assert.ok(!updateQuery.sql.includes("pdf_sha256 = NULL"));
  });
});
