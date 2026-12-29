# Suneha Backend Architecture & API Contract

## 1. Design Goals

- **Zero fixed monthly cost** at launch: GitHub Actions (public repo) + Cloudflare Workers Free + Cloudflare D1 Free + Cloudflare R2 Free + Gemini API Free Tier + Firebase Cloud Messaging (Spark).
- **Resilient against `.nic.in` quirks**:
  - Conditional polling (`HEAD` / `If-Modified-Since`) before downloading `Whatsnew.html` (~1.9 MB).
  - Percent-encodes raw spaces in PDF filenames (observed in real JKSSB HTML).
  - Deduplicates notices across `Whatsnew.html` and `Advertisement.html` using deterministic IDs derived from canonical PDF URLs + SHA-256 content hashes (catching silent PDF overwrites).
  - Multimodal PDF summarization via Gemini Flash handles both pure-digital advertisements and scanned/noisy-OCR selection lists.
- **Multi-portal ready**: Adding a new site (JKPSC, SKUAST, SSC, University of Kashmir/Jammu) only requires implementing a new `SourceAdapter` subclass and registering a row in `sources`.

---

## 2. Public REST API (for Android App)

Base URL: `https://suneha-api.<account>.workers.dev`

### `GET /v1/health`
Returns service health and latest sync timestamps per source.

### `GET /v1/sources`
Returns all configured official portals and their source URLs (used to populate the Android app's **Official Sources & Disclaimer** screen and filter chips).

### `GET /v1/notices`
Paginated list of notices ordered by `discovered_at DESC` (or `issued_date DESC`).

Query parameters:
- `site` — filter by portal key (e.g. `jkssb`)
- `category` — comma-separated categories (`advertisement`, `selection_list`, `waiting_list`, `exam_update`, `admit_card`, `answer_key`, `dv_notice`, `date_extension`, `syllabus`, `result`, `general`)
- `q` — case-insensitive search across title, summary, departments, qualifications, and advt number
- `active_only` — `true` returns only notices with `apply_end_date >= today`
- `limit` — default `20`, max `50`
- `offset` — integer offset for pagination

### `GET /v1/notices/:id`
Returns full notice record including `detailed_summary`, structured `highlights`, `departments`, `qualifications`, `cadres`, `official_url`, and `cached_pdf_url`.

### `GET /v1/notices/:id/pdf`
Streams the cached PDF directly from the private Cloudflare R2 bucket with:
- `Content-Type: application/pdf`
- `Cache-Control: public, max-age=31536000, immutable`
- `ETag` matching `pdf_sha256`

---

## 3. Internal Scraper API (Authenticated)

Protected by `Authorization: Bearer <INGEST_API_KEY>`.

- `GET /internal/sources/:sourceId` — returns `last_modified_header`, `last_etag`, and known notices map (`id -> { official_url, pdf_sha256, notified_at }`) for deduplication.
- `PUT /internal/pdfs/:key+` — streams raw PDF bytes directly into R2.
- `POST /internal/notices` — idempotent upsert of a notice record.
- `POST /internal/notices/:id/notified` — marks `notified_at` after FCM push succeeds.
- `POST /internal/sources/:sourceId/sync-status` — updates source sync metadata and inserts an audit row into `sync_runs`.

---

## 4. FCM Push Notification Contract (for Android App)

Notifications are sent as **data + notification** messages via FCM HTTP v1 to deterministic topics:

- Global portal topic: `site_<site_key>` (e.g. `site_jkssb`)
- Category-scoped topics: `site_<site_key>_<category>` (e.g. `site_jkssb_advertisement`, `site_jkssb_selection_list`, `site_jkssb_exam_update`)

Data payload fields:
```json
{
  "notice_id": "a1b2c3d4e5f6g7h8",
  "site_key": "jkssb",
  "category": "advertisement",
  "channel_id": "suneha_advertisements",
  "group_key": "suneha_jkssb_advertisement",
  "title": "JKSSB Advt 17/2026 — 187 J&K Police Constable Posts",
  "body": "Telecom (179) & Photographer (8) • 10+2 Science • Apply: 30 Jan–28 Feb 2027",
  "advt_number": "17 of 2026",
  "apply_end_date": "2027-02-28",
  "official_url": "https://jkssb.nic.in/Pdf/Advertisement_17OF2026_28122026.pdf"
}
```

Android clients should subscribe to user-selected category topics (`site_jkssb_<category>`) rather than the catch-all topic so students only get buzzed for categories they care about.

---

## 5. Google Play Store Compliance Checklist (Before Android Launch)

1. **No official impersonation:** App name (`Suneha`), package ID, and icon must not mimic JKSSB or any government seal/emblem.
2. **Prominent disclaimer:** Display *"Suneha is not affiliated with or endorsed by JKSSB or any government entity"* near the top of the Play Store listing **and** inside the app (onboarding + About screen).
3. **Explicit source attribution:** Show clickable official URLs (`https://jkssb.nic.in/Whatsnew.html`, `https://jkssb.nic.in/Advertisement.html`) in the Play Store description and link every notice to its `official_url`.
4. **AI summary caveat:** Display *"AI-generated summary — verify exact dates & eligibility in the official PDF"* on every detail view.
