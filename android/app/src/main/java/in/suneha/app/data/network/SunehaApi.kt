package `in`.suneha.app.data.network

import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.model.AppUpdateInfo
import `in`.suneha.app.data.model.NoticeDetailResponse
import `in`.suneha.app.data.model.NoticesResponse
import `in`.suneha.app.data.model.SourcesResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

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

    suspend fun fetchAppUpdate(): AppUpdateInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$baseUrl/v1/app-update")
            .cacheControl(CacheControl.FORCE_NETWORK)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Update check failed (${resp.code})")
            val body = resp.body?.string() ?: throw IOException("Empty update response")
            json.decodeFromString<AppUpdateInfo>(body)
        }
    }

    suspend fun downloadApkWithProgress(
        apkUrl: String,
        destination: File,
        expectedSha256: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.part")
        if (tempFile.exists()) tempFile.delete()

        val apkClient = client.newBuilder()
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url(apkUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .get()
            .build()

        try {
            apkClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("APK download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IOException("Empty APK response")
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                val digest = MessageDigest.getInstance("SHA-256")
                val headerBytes = ByteArray(4)
                var headerRead = 0
                var downloaded = 0L
                var lastEmitNs = 0L

                onProgress(0L, totalBytes)

                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (headerRead < 4) {
                                val toCopy = minOf(4 - headerRead, read)
                                System.arraycopy(buffer, 0, headerBytes, headerRead, toCopy)
                                headerRead += toCopy
                            }
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read

                            val nowNs = System.nanoTime()
                            if (nowNs - lastEmitNs >= 60_000_000L) {
                                lastEmitNs = nowNs
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                onProgress(downloaded, maxOf(totalBytes, downloaded))

                val isZipHeader = headerRead == 4 &&
                    headerBytes[0] == 0x50.toByte() &&
                    headerBytes[1] == 0x4B.toByte() &&
                    headerBytes[2] == 0x03.toByte() &&
                    headerBytes[3] == 0x04.toByte()
                if (!isZipHeader || downloaded < 50_000L) {
                    throw IOException("Downloaded file is not a valid Android APK package")
                }

                val cleanExpected = expectedSha256.trim().lowercase()
                if (cleanExpected.isNotEmpty()) {
                    val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (actualHex != cleanExpected) {
                        throw IOException("Downloaded APK failed SHA-256 integrity verification")
                    }
                }
            }

            if (destination.exists()) destination.delete()
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
            destination
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        }
    }
}
