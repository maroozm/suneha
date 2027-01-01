package `in`.suneha.app

import `in`.suneha.app.data.model.AppUpdateInfo
import `in`.suneha.app.data.model.NoticeDetailResponse
import `in`.suneha.app.data.model.NoticesResponse
import `in`.suneha.app.data.model.SourcesResponse
import `in`.suneha.app.data.model.isRemoteAlphaUpdateNewer
import `in`.suneha.app.data.network.hasPdfMagicHeader
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeModelsSerializationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Test
    fun decodesNoticesResponseIgnoringUnknownFields() {
        val raw = """
            {
              "items": [
                {
                  "id": "abc123",
                  "site_key": "jkssb",
                  "source_id": "jkssb_whatsnew",
                  "official_url": "https://jkssb.nic.in/Pdf/Test.pdf",
                  "cached_pdf_url": "https://api.suneha.in/v1/notices/abc123/pdf",
                  "raw_title": "Advertisement Notice No. 17 of 2026",
                  "category": "advertisement",
                  "advt_number": "17 of 2026",
                  "apply_end_date": "2027-02-28",
                  "total_posts": 187,
                  "departments": ["Police"],
                  "qualifications": ["10+2"],
                  "notification_title": "JKSSB Advt 17/2026",
                  "one_line_summary": "187 Police Constable posts",
                  "ai_summarized": true,
                  "pdf_is_scanned": false,
                  "future_field": "ignored"
                }
              ],
              "pagination": {
                "total": 1,
                "limit": 20,
                "offset": 0,
                "has_more": false
              }
            }
        """.trimIndent()

        val decoded = json.decodeFromString<NoticesResponse>(raw)
        assertEquals(1, decoded.items.size)
        val item = decoded.items.first()
        assertEquals("abc123", item.id)
        assertEquals("17 of 2026", item.advtNumber)
        assertEquals("2027-02-28", item.applyEndDate)
        assertEquals(187, item.totalPosts)
        assertTrue(item.aiSummarized)
        assertFalse(item.pdfIsScanned)
        assertEquals(listOf("Police"), item.departments)
        assertFalse(decoded.pagination.hasMore)

        val roundTrip = json.decodeFromString<NoticesResponse>(json.encodeToString(decoded))
        assertEquals(decoded, roundTrip)
    }

    @Test
    fun decodesNoticeDetailAndSourcesWithMissingOptionals() {
        val detailRaw = """
            {
              "item": {
                "id": "n2",
                "site_key": "jkssb",
                "source_id": "jkssb_advertisements",
                "official_url": "https://jkssb.nic.in/Pdf/n2.pdf",
                "raw_title": "Notice 2",
                "notification_title": "Notice 2",
                "one_line_summary": "Quick summary"
              }
            }
        """.trimIndent()
        val detail = json.decodeFromString<NoticeDetailResponse>(detailRaw)
        assertEquals("general", detail.item.category)
        assertNull(detail.item.cachedPdfUrl)
        assertEquals(emptyList<String>(), detail.item.highlights)
        assertEquals("", detail.disclaimer)

        val sourcesRaw = """
            {
              "disclaimer": "Independent app",
              "sources": [
                {
                  "id": "jkssb_whatsnew",
                  "site_key": "jkssb",
                  "display_name": "JKSSB — What's New",
                  "source_url": "https://jkssb.nic.in/Whatsnew.html"
                }
              ]
            }
        """.trimIndent()
        val sources = json.decodeFromString<SourcesResponse>(sourcesRaw)
        assertEquals("Independent app", sources.disclaimer)
        assertEquals("https://jkssb.nic.in/Whatsnew.html", sources.sources.first().sourceUrl)
    }

    @Test
    fun decodesAppUpdateInfoAndEvaluatesNewerAlphaBuildsSafely() {
        val unavailable = json.decodeFromString<AppUpdateInfo>("""{"available":false,"channel":"alpha"}""")
        assertFalse(unavailable.available)
        assertFalse(isRemoteAlphaUpdateNewer(unavailable, installedVersionCode = 128, installedCommitSha = "a0786e7"))

        val remoteRaw = """
            {
              "available": true,
              "channel": "alpha",
              "version_code": 130,
              "version_name": "0.1.0-alpha.30",
              "commit_sha": "f12ab34",
              "release_notes": "Added alpha in-app APK updater",
              "published_at": "2027-01-01T17:15:00Z",
              "apk_size_bytes": 20971520,
              "apk_sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "apk_url": "https://suneha-api.syimtxoxo.workers.dev/v1/app-update/apk?v=130-f12ab34"
            }
        """.trimIndent()
        val remote = json.decodeFromString<AppUpdateInfo>(remoteRaw)
        assertTrue(isRemoteAlphaUpdateNewer(remote, installedVersionCode = 129, installedCommitSha = "a0786e7"))
        // Same version & same commit -> up to date
        assertFalse(isRemoteAlphaUpdateNewer(remote, installedVersionCode = 130, installedCommitSha = "f12ab34"))
        // Same versionCode but hotfix commit -> newer
        assertTrue(isRemoteAlphaUpdateNewer(remote, installedVersionCode = 130, installedCommitSha = "a0786e7"))
        // Lower versionCode -> never downgrade
        assertFalse(isRemoteAlphaUpdateNewer(remote, installedVersionCode = 131, installedCommitSha = "9999999"))
    }

    @Test
    fun decodesRemovedNoticeFieldsAndValidatesPdfMagicHeader() {
        val removedRaw = """
            {
              "item": {
                "id": "gone-1",
                "site_key": "jkpsc",
                "source_id": "jkpsc_whatsnew",
                "official_url": "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18061&type=n",
                "cached_pdf_url": null,
                "raw_title": "Withdrawn Notice",
                "notification_title": "Withdrawn Notice",
                "one_line_summary": "No longer available",
                "pdf_sha256": null,
                "is_removed": true,
                "removed_at": "2027-01-01T21:15:00Z"
              }
            }
        """.trimIndent()
        val detail = json.decodeFromString<NoticeDetailResponse>(removedRaw)
        assertTrue(detail.item.isRemoved)
        assertEquals("2027-01-01T21:15:00Z", detail.item.removedAt)
        assertNull(detail.item.cachedPdfUrl)
        assertNull(detail.item.pdfSha256)

        assertTrue(hasPdfMagicHeader("%PDF-1.7\n1 0 obj".toByteArray()))
        assertTrue(hasPdfMagicHeader("  \r\n%PDF-1.4".toByteArray()))
        assertTrue(
            hasPdfMagicHeader(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "%PDF-1.5".toByteArray(),
            ),
        )
        assertFalse(hasPdfMagicHeader("<html><body>404 Not Found</body></html>".toByteArray()))
        assertFalse(hasPdfMagicHeader(ByteArray(0)))
        assertFalse(hasPdfMagicHeader("%PDF".toByteArray()))
    }
}
