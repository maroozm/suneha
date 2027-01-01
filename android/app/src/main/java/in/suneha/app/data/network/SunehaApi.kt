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
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class DownloadedPdf(
    val file: File,
    val sha256: String,
)

class PdfDownloadException(
    message: String,
    val httpCode: Int? = null,
    val canFallbackToBrowser: Boolean = true,
    cause: Throwable? = null,
) : IOException(message, cause)

internal fun isCoejuDetUrl(rawUrl: String): Boolean {
    val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
    val host = parsed.host.lowercase()
    return (host == "coeju.com" || host.endsWith(".coeju.com")) &&
        parsed.encodedPath.lowercase().endsWith("/det.aspx")
}

internal fun extractCoejuPostFields(html: String): Map<String, String>? {
    if (!html.contains("Button1", ignoreCase = true)) return null
    val fields = linkedMapOf("Button1" to "DOWNLOAD")
    val inputTagRegex = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)
    val nameRegex = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    val valueRegex = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    for (tag in inputTagRegex.findAll(html)) {
        val rawTag = tag.value
        val name = nameRegex.find(rawTag)?.groupValues?.getOrNull(1) ?: continue
        if (name == "__VIEWSTATE" || name == "__VIEWSTATEGENERATOR" || name == "__EVENTVALIDATION") {
            val value = valueRegex.find(rawTag)?.groupValues?.getOrNull(1) ?: ""
            fields[name] = value
        }
    }
    return if (fields.containsKey("__VIEWSTATE")) fields else null
}

internal fun hasPdfMagicHeader(bytes: ByteArray, length: Int = bytes.size): Boolean {
    val limit = minOf(length, bytes.size)
    var i = 0
    // Skip UTF-8 BOM if present
    if (limit >= 3 &&
        bytes[0] == 0xEF.toByte() &&
        bytes[1] == 0xBB.toByte() &&
        bytes[2] == 0xBF.toByte()
    ) {
        i = 3
    }
    while (i < limit && (bytes[i] == 0x20.toByte() || bytes[i] == 0x09.toByte() || bytes[i] == 0x0D.toByte() || bytes[i] == 0x0A.toByte())) {
        i++
    }
    if (i + 5 > limit) return false
    return bytes[i] == '%'.code.toByte() &&
        bytes[i + 1] == 'P'.code.toByte() &&
        bytes[i + 2] == 'D'.code.toByte() &&
        bytes[i + 3] == 'F'.code.toByte() &&
        bytes[i + 4] == '-'.code.toByte()
}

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

    // Prefer IPv4 for .nic.in portals because some publish broken IPv6 AAAA records
    // that stall on dual-stack mobile networks, while still keeping IPv6 as fallback.
    private val nicIpv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            return if (hostname.endsWith(".nic.in", ignoreCase = true)) {
                addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
            } else {
                addresses
            }
        }
    }

    private val pdfClient = client.newBuilder()
        .dns(nicIpv4FirstDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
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

    suspend fun downloadPdf(
        pdfUrl: String,
        destination: File,
        maxBytes: Long = MAX_PDF_BYTES,
    ): DownloadedPdf = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.part")
        if (tempFile.exists()) tempFile.delete()

        val req = if (isCoejuDetUrl(pdfUrl)) {
            val popupReq = Request.Builder()
                .url(pdfUrl)
                .header("User-Agent", PDF_USER_AGENT)
                .get()
                .build()
            val popupHtml = pdfClient.newCall(popupReq).execute().use { popupResp ->
                if (!popupResp.isSuccessful) {
                    throw PdfDownloadException(
                        message = "Could not load COEJU notice page (HTTP ${popupResp.code})",
                        httpCode = popupResp.code,
                    )
                }
                popupResp.body?.string().orEmpty()
            }
            val formFields = extractCoejuPostFields(popupHtml)
                ?: throw PdfDownloadException(
                    message = "COEJU notice page did not expose a PDF download button. Open it in your browser instead.",
                )
            val formBodyBuilder = FormBody.Builder()
            for ((k, v) in formFields) {
                formBodyBuilder.add(k, v)
            }
            Request.Builder()
                .url(pdfUrl)
                .header("Accept", "application/pdf,application/octet-stream;q=0.9,*/*;q=0.8")
                .header("User-Agent", PDF_USER_AGENT)
                .post(formBodyBuilder.build())
                .build()
        } else {
            Request.Builder()
                .url(pdfUrl)
                .header("Accept", "application/pdf,application/octet-stream;q=0.9,*/*;q=0.8")
                .header("User-Agent", PDF_USER_AGENT)
                .get()
                .build()
        }

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val headerBytes = ByteArray(64)
            var headerRead = 0
            var downloaded = 0L

            pdfClient.newCall(req).execute().use { resp ->
                if (resp.code == 404 || resp.code == 410) {
                    throw PdfDownloadException(
                        message = "PDF was not found on the server (HTTP ${resp.code}). It may have been removed or moved.",
                        httpCode = resp.code,
                    )
                }
                if (!resp.isSuccessful) {
                    throw PdfDownloadException(
                        message = "PDF download failed (HTTP ${resp.code})",
                        httpCode = resp.code,
                    )
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html")) {
                    throw PdfDownloadException(
                        message = "Portal returned a web page instead of a PDF. Try opening it in your browser.",
                        httpCode = resp.code,
                    )
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > maxBytes) {
                    throw PdfDownloadException(
                        message = "PDF is too large to open in-app (${contentLength / (1024 * 1024)} MB). Open it in your browser instead.",
                        httpCode = resp.code,
                    )
                }
                val body = resp.body ?: throw PdfDownloadException("Empty PDF response")
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > maxBytes) {
                                throw PdfDownloadException(
                                    message = "PDF exceeds in-app size limit (${maxBytes / (1024 * 1024)} MB). Open it in your browser instead.",
                                )
                            }
                            if (headerRead < headerBytes.size) {
                                val toCopy = minOf(headerBytes.size - headerRead, read)
                                System.arraycopy(buffer, 0, headerBytes, headerRead, toCopy)
                                headerRead += toCopy
                            }
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
            }

            if (downloaded < 100L || !hasPdfMagicHeader(headerBytes, headerRead)) {
                throw PdfDownloadException(
                    message = "The portal did not return a valid PDF file. It may be temporarily unavailable or removed.",
                )
            }

            if (destination.exists()) destination.delete()
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            DownloadedPdf(file = destination, sha256 = sha256)
        } catch (e: PdfDownloadException) {
            runCatching { tempFile.delete() }
            throw e
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            if (t is IOException) {
                throw PdfDownloadException(
                    message = t.message ?: "Could not reach the portal to download PDF",
                    cause = t,
                )
            }
            throw t
        }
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

    companion object {
        const val MAX_PDF_BYTES = 50L * 1024L * 1024L
        private const val PDF_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) JKettilah/0.1"
    }
}
