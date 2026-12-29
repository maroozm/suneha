package `in`.suneha.app.data

import android.content.Context
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.OfficialSource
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

class NoticeRepository(
    private val context: Context,
    private val api: SunehaApi = SunehaApi(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val feedCacheFile: File get() = File(context.filesDir, "notices_cache.json")
    private val sourcesCacheFile: File get() = File(context.filesDir, "sources_cache.json")
    private val pdfDir: File get() = File(context.filesDir, "pdfs").apply { mkdirs() }

    suspend fun loadCachedNotices(): List<NoticeItem> = withContext(Dispatchers.IO) {
        if (!feedCacheFile.exists()) return@withContext emptyList()
        runCatching {
            json.decodeFromString<List<NoticeItem>>(feedCacheFile.readText())
        }.getOrDefault(emptyList())
    }

    suspend fun refreshNotices(): List<NoticeItem> = withContext(Dispatchers.IO) {
        val resp = api.fetchNotices(limit = 50, offset = 0)
        runCatching {
            feedCacheFile.writeText(json.encodeToString(resp.items))
        }
        resp.items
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
            sourcesCacheFile.writeText(json.encodeToString(resp.sources))
        }
        resp.sources
    }

    fun getCachedPdfFile(noticeId: String): File? {
        val file = File(pdfDir, "$noticeId.pdf")
        return if (file.exists() && file.length() > 100) file else null
    }

    suspend fun getOrDownloadPdf(notice: NoticeItem): File {
        getCachedPdfFile(notice.id)?.let { return it }
        val url = notice.cachedPdfUrl ?: notice.officialUrl
        val target = File(pdfDir, "${notice.id}.pdf")
        return api.downloadPdf(url, target)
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
}
