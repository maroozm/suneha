package `in`.suneha.app.data.network

import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.model.NoticeDetailResponse
import `in`.suneha.app.data.model.NoticesResponse
import `in`.suneha.app.data.model.SourcesResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class SunehaApi(
    private val baseUrl: String = BuildConfig.API_BASE_URL,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun fetchNotices(
        limit: Int = 50,
        offset: Int = 0,
        site: String? = null,
        category: String? = null,
        query: String? = null,
    ): NoticesResponse = withContext(Dispatchers.IO) {
        val urlBuilder = "$baseUrl/v1/notices".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
        if (!site.isNullOrBlank()) urlBuilder.addQueryParameter("site", site)
        if (!category.isNullOrBlank()) urlBuilder.addQueryParameter("category", category)
        if (!query.isNullOrBlank()) urlBuilder.addQueryParameter("q", query)

        val req = Request.Builder().url(urlBuilder.build()).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("API error ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("Empty API response")
            json.decodeFromString<NoticesResponse>(body)
        }
    }

    suspend fun fetchNoticeDetail(id: String): NoticeDetailResponse = withContext(Dispatchers.IO) {
        val url = "$baseUrl/v1/notices".toHttpUrl().newBuilder()
            .addPathSegment(id)
            .build()
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("API error ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("Empty API response")
            json.decodeFromString<NoticeDetailResponse>(body)
        }
    }

    suspend fun fetchSources(): SourcesResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$baseUrl/v1/sources").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("API error ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("Empty API response")
            json.decodeFromString<SourcesResponse>(body)
        }
    }

    suspend fun downloadPdf(pdfUrl: String, destination: File): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.part")
        val req = Request.Builder().url(pdfUrl).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("PDF download failed (${resp.code})")
            val body = resp.body ?: throw IOException("Empty PDF response")
            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        if (destination.exists()) destination.delete()
        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
        destination
    }
}
