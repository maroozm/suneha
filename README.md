# Suneha (सुनेहा)

**Suneha** (*Dogri for "message / tidings"*) is an open, multi-portal notification & PDF-caching platform for students in Jammu & Kashmir — starting with **JKSSB** (`jkssb.nic.in`) and designed to expand cleanly to JKPSC, university portals, and national exam boards.

> **Disclaimer:** Suneha is an independent community project and is **not** affiliated with, endorsed by, or representing JKSSB or any government entity. All official documents originate from public government portals (e.g., `https://jkssb.nic.in`).

---

## Architecture

```
jkssb.nic.in (Whatsnew + Advertisement)
        │  HEAD / If-Modified-Since (every 15 min via GitHub Actions)
        ▼
┌─────────────────────────────────────────┐
│  scraper/ (Python + uv)                 │
│  1. Modular SourceAdapter parses HTML   │
│  2. Downloads new/changed PDFs (SHA256) │
│  3. Gemini Flash structured JSON summary│
│  4. Uploads PDF + metadata to Worker    │
│  5. Sends FCM topic push notification   │
└───────────────┬─────────────────────────┘
                │ HTTPS + Bearer INGEST_API_KEY
                ▼
┌─────────────────────────────────────────┐
│  api/ (Cloudflare Worker + Hono)        │
│  • Private R2 bucket (cached PDFs)      │
│  • D1 SQLite (notices, tags, sync logs) │
│  • Public REST API (/v1/notices, /pdf)  │
└───────────────┬─────────────────────────┘
                │
                ▼
       android/ (planned)
```

---

## Repository Layout

- `api/` — Cloudflare Worker (TypeScript + Hono), D1 SQL migrations, and private R2 PDF streaming.
- `scraper/` — Python (`uv`) modular scraper, Gemini API structured PDF summarizer, and FCM push notifier.
- `.github/workflows/` — Scheduled cron scraper (`scrape.yml`) and CI (`ci.yml`).
- `docs/architecture.md` — Full API contract, FCM topic design, and Google Play compliance checklist.
- `android/` — *(Upcoming)* Kotlin + Jetpack Compose Android client.

---

## Quick Start

### 1. Deploy the Cloudflare Backend (`api/`)

```bash
cd api
npm install
npx wrangler login

# Create D1 database and R2 bucket (one-time)
npx wrangler d1 create suneha-db
npx wrangler r2 bucket create suneha-pdfs
```

Copy the `database_id` printed by `wrangler d1 create` into `api/wrangler.toml`, then apply migrations and set your ingest key:

```bash
npx wrangler d1 migrations apply suneha-db --remote
npx wrangler secret put INGEST_API_KEY
npm run deploy
```

### 2. Run the Scraper Locally (`scraper/`)

```bash
cd scraper
uv sync --extra dev

# Test fetching & parsing jkssb.nic.in without any API keys:
uv run suneha-scraper dry-run --limit 5

# Seed initial notices into Cloudflare D1/R2 (no push notifications sent):
cp .env.example .env
# Fill in SUNEHA_API_URL, SUNEHA_INGEST_KEY, GEMINI_API_KEY
uv run suneha-scraper sync --seed --limit 10

# Regular sync (caches new PDFs, summarizes, sends FCM notifications):
uv run suneha-scraper sync
```

### 3. Enable Automated Polling (GitHub Actions)

Add these **Repository Secrets** in GitHub → *Settings → Secrets and variables → Actions*:

| Secret | Required? | Purpose |
| :--- | :--- | :--- |
| `SUNEHA_API_URL` | Yes | Deployed Worker URL (e.g. `https://suneha-api.<subdomain>.workers.dev`) |
| `SUNEHA_INGEST_KEY` | Yes | Same secret configured via `wrangler secret put INGEST_API_KEY` |
| `GEMINI_API_KEY` | Recommended | Google AI Studio free-tier API key for PDF summarization |
| `FCM_SERVICE_ACCOUNT_JSON` | Optional (until Android is live) | Firebase service account JSON for FCM HTTP v1 topic notifications |

Then trigger **Scrape & Sync** manually once with `seed=true` from the Actions tab to backfill the latest notices without spamming notifications. After that, the cron runs automatically every 15 minutes.
