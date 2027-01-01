package `in`.suneha.app.data

import android.content.Context
import `in`.suneha.app.data.model.AppUpdateInfo
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.NoticesResponse
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.network.PdfDownloadException
import `in`.suneha.app.data.network.SunehaApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class CacheStats(
    val pdfCount: Int,
    val totalBytes: Long,
)

enum class PdfOpenSource {
    LOCAL_DEVICE,
    SERVER_CACHE,
    OFFICIAL_PORTAL,
}

data class ResolvedPdfFile(
    val file: File,
    val source: PdfOpenSource,
)

class NoticeRepository(
    private val context: Context,
    private val api: SunehaApi = SunehaApi(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val feedCacheFile: File get() = File(context.filesDir, "notices_cache.json")
    private val savedNoticesFile: File get() = File(context.filesDir, "saved_notices.json")
    private val sourcesCacheFile: File get() = File(context.filesDir, "sources_cache.json")
    private val pdfDir: File get() = File(context.filesDir, "pdfs").apply { mkdirs() }

    private fun writeTextAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tempFile = File(target.parentFile, "${target.name}.tmp")
        tempFile.writeText(content)
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }
    }

    suspend fun loadCachedNotices(): List<NoticeItem> = withContext(Dispatchers.IO) {
        if (!feedCacheFile.exists()) return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<NoticeItem>>(feedCacheFile.readText()).distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    suspend fun loadSavedNotices(): List<NoticeItem> = withContext(Dispatchers.IO) {
        synchronized(savedFileLock) {
            if (!savedNoticesFile.exists()) return@withContext emptyList()
            runCatching {
                json.decodeFromString<List<NoticeItem>>(savedNoticesFile.readText()).distinctBy { it.id }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun saveSavedNotices(items: List<NoticeItem>) = withContext(Dispatchers.IO) {
        synchronized(savedFileLock) {
            runCatching {
                writeTextAtomically(savedNoticesFile, json.encodeToString(items.distinctBy { it.id }))
            }
        }
    }

    suspend fun fetchNoticesPage(
        limit: Int = PAGE_SIZE,
        offset: Int = 0,
        site: String? = null,
        category: String? = null,
        query: String? = null,
    ): NoticesResponse = withContext(Dispatchers.IO) {
        val resp = api.fetchNotices(
            limit = limit.coerceIn(1, PAGE_SIZE),
            offset = offset.coerceAtLeast(0),
            site = site,
            category = category,
            query = query,
        )
        resp.copy(items = resp.items.distinctBy { it.id })
    }

    suspend fun refreshNoticesPage(
        limit: Int = PAGE_SIZE,
        site: String? = null,
    ): NoticesResponse = withContext(Dispatchers.IO) {
        val resp = fetchNoticesPage(limit = limit, offset = 0, site = site)
        runCatching {
            writeTextAtomically(feedCacheFile, json.encodeToString(resp.items))
        }
        // Keep snapshots in saved_notices.json fresh when background sync updates notices.
        syncExistingSavedSnapshots(resp.items)
        resp
    }

    suspend fun clearFeedCache() = withContext(Dispatchers.IO) {
        runCatching {
            if (feedCacheFile.exists()) {
                feedCacheFile.delete()
            }
        }
    }

    suspend fun refreshNotices(site: String? = null): List<NoticeItem> =
        refreshNoticesPage(limit = PAGE_SIZE, site = site).items

    suspend fun fetchNoticeDetail(id: String): NoticeItem = withContext(Dispatchers.IO) {
        api.fetchNoticeDetail(id).item
    }

    private fun syncExistingSavedSnapshots(freshItems: List<NoticeItem>) {
        if (freshItems.isEmpty()) return
        synchronized(savedFileLock) {
            if (!savedNoticesFile.exists()) return
            runCatching {
                val current = json.decodeFromString<List<NoticeItem>>(savedNoticesFile.readText())
                if (current.isEmpty()) return
                val freshById = freshItems.associateBy { it.id }
                var changed = false
                val updated = current.map { existing ->
                    val fresh = freshById[existing.id]
                    if (fresh != null && fresh != existing) {
                        changed = true
                        if (fresh.isRemoved) {
                            deleteCachedPdf(fresh.id)
                        }
                        fresh
                    } else {
                        existing
                    }
                }
                if (changed) {
                    writeTextAtomically(savedNoticesFile, json.encodeToString(updated))
                }
            }
        }
    }

    suspend fun fetchNoticeById(noticeId: String): NoticeItem = withContext(Dispatchers.IO) {
        api.fetchNoticeDetail(noticeId).item
    }

    suspend fun loadCachedSources(): List<OfficialSource> = withContext(Dispatchers.IO) {
        if (!sourcesCacheFile.exists()) return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<OfficialSource>>(sourcesCacheFile.readText())
        }.getOrDefault(emptyList())
    }

    suspend fun refreshSources(): List<OfficialSource> = withContext(Dispatchers.IO) {
        val resp = api.fetchSources()
        runCatching {
            writeTextAtomically(sourcesCacheFile, json.encodeToString(resp.sources))
        }
        resp.sources
    }

    private fun shaFileFor(noticeId: String): File = File(pdfDir, "$noticeId.sha256")

    private fun readStoredSha256(noticeId: String): String? {
        val file = shaFileFor(noticeId)
        if (!file.exists()) return null
        return runCatching { file.readText().trim().lowercase().takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun writeStoredSha256(noticeId: String, sha256: String) {
        runCatching { writeTextAtomically(shaFileFor(noticeId), sha256.trim().lowercase()) }
    }

    fun deleteCachedPdf(noticeId: String) {
        runCatching { File(pdfDir, "$noticeId.pdf").delete() }
        runCatching { shaFileFor(noticeId).delete() }
    }

    fun getCachedPdfFile(noticeId: String, expectedSha256: String? = null): File? {
        val file = File(pdfDir, "$noticeId.pdf")
        if (!file.exists() || file.length() <= 100L) return null
        val cleanExpected = expectedSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (cleanExpected != null) {
            val storedSha = readStoredSha256(noticeId)
            if (storedSha != null && storedSha != cleanExpected) {
                return null
            }
        }
        return file
    }

    fun getCachedPdfIds(items: List<NoticeItem>): Set<String> =
        items
            .filter { !it.isRemoved && getCachedPdfFile(it.id, it.pdfSha256) != null }
            .map { it.id }
            .toSet()

    suspend fun getOrDownloadPdf(
        notice: NoticeItem,
        protectedIds: Set<String> = emptySet(),
    ): ResolvedPdfFile = withContext(Dispatchers.IO) {
        if (notice.isRemoved) {
            deleteCachedPdf(notice.id)
            throw PdfDownloadException(
                message = "This notice was removed from the official ${notice.sourceTag} portal.",
                canFallbackToBrowser = true,
            )
        }

        getCachedPdfFile(notice.id, notice.pdfSha256)?.let { existing ->
            runCatching { existing.setLastModified(System.currentTimeMillis()) }
            return@withContext ResolvedPdfFile(existing, PdfOpenSource.LOCAL_DEVICE)
        }

        // Remove any stale local copy before downloading fresh bytes
        deleteCachedPdf(notice.id)

        val target = File(pdfDir, "${notice.id}.pdf")
        val mirrorUrl = notice.cachedPdfUrl?.takeIf { it.isNotBlank() }

        if (mirrorUrl != null) {
            val mirrorResult = runCatching { api.downloadPdf(mirrorUrl, target) }
            mirrorResult.getOrNull()?.let { downloaded ->
                writeStoredSha256(notice.id, downloaded.sha256)
                pruneLocalPdfCacheIfNeeded(protectedIds + notice.id)
                return@withContext ResolvedPdfFile(downloaded.file, PdfOpenSource.SERVER_CACHE)
            }
            // If the temporary R2 copy was pruned, withdrawn, or unreachable,
            // fall through and fetch live from the official portal URL.
        }

        val officialUrl = notice.officialUrl.takeIf { it.isNotBlank() }
            ?: throw PdfDownloadException("Official PDF link is unavailable for this notice.")
        val officialDownloaded = api.downloadPdf(officialUrl, target)
        writeStoredSha256(notice.id, officialDownloaded.sha256)
        pruneLocalPdfCacheIfNeeded(protectedIds + notice.id)
        ResolvedPdfFile(officialDownloaded.file, PdfOpenSource.OFFICIAL_PORTAL)
    }

    internal fun pruneLocalPdfCacheIfNeeded(
        protectedIds: Set<String>,
        maxNonProtectedBytes: Long = MAX_LOCAL_PDF_CACHE_BYTES,
        maxNonProtectedCount: Int = MAX_LOCAL_PDF_CACHE_COUNT,
    ) {
        val pdfFiles = pdfDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".pdf") }
            ?: return
        val evictable = pdfFiles
            .filter { it.nameWithoutExtension !in protectedIds }
            .sortedBy { it.lastModified() }

        var totalBytes = evictable.sumOf { it.length() }
        var remainingCount = evictable.size

        for (candidate in evictable) {
            if (totalBytes <= maxNonProtectedBytes && remainingCount <= maxNonProtectedCount) {
                break
            }
            val size = candidate.length()
            deleteCachedPdf(candidate.nameWithoutExtension)
            totalBytes -= size
            remainingCount -= 1
        }
    }

    suspend fun getCacheStats(): CacheStats = withContext(Dispatchers.IO) {
        val files = pdfDir.listFiles()?.filter { it.isFile && it.name.endsWith(".pdf") } ?: emptyList()
        CacheStats(
            pdfCount = files.size,
            totalBytes = files.sumOf { it.length() },
        )
    }

    suspend fun clearPdfCache() = withContext(Dispatchers.IO) {
        pdfDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun fetchAppUpdate(): AppUpdateInfo = api.fetchAppUpdate()

    suspend fun downloadUpdateApk(
        update: AppUpdateInfo,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File = api.downloadApkWithProgress(
        apkUrl = update.apkUrl,
        destination = destination,
        expectedSha256 = update.apkSha256,
        onProgress = onProgress,
    )

    companion object {
        const val PAGE_SIZE = 50
        const val MAX_LOCAL_PDF_CACHE_BYTES = 120L * 1024L * 1024L
        const val MAX_LOCAL_PDF_CACHE_COUNT = 60
        private val savedFileLock = Any()
    }
}
