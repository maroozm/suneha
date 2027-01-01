package `in`.suneha.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import `in`.suneha.app.data.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

object AlphaApkUpdater {
    private const val UPDATES_SUBDIR = "updates"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    private fun updatesDir(context: Context): File =
        File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }

    fun targetApkFile(context: Context, update: AppUpdateInfo): File {
        val safeSha = update.commitSha.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "")
            .ifEmpty { "alpha" }
        return File(updatesDir(context), "suneha-${update.versionCode}-$safeSha.apk")
    }

    suspend fun pruneStaleApks(
        context: Context,
        installedVersionCode: Int,
        installedCommitSha: String,
    ) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists()) return@withContext
        val currentSha = installedCommitSha.trim().lowercase(Locale.ROOT)
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.name.endsWith(".part")) {
                runCatching { file.delete() }
                return@forEach
            }
            if (!file.name.endsWith(".apk")) return@forEach
            val parts = file.name.removePrefix("suneha-").removeSuffix(".apk").split("-", limit = 2)
            val code = parts.getOrNull(0)?.toIntOrNull()
            val sha = parts.getOrNull(1)?.lowercase(Locale.ROOT).orEmpty()
            val isAlreadyInstalled = code != null && (
                code < installedVersionCode ||
                    (code == installedVersionCode && (sha.isEmpty() || sha == currentSha))
                )
            if (isAlreadyInstalled) {
                runCatching { file.delete() }
            }
        }
    }

    suspend fun getVerifiedCachedApk(
        context: Context,
        update: AppUpdateInfo,
    ): File? = withContext(Dispatchers.IO) {
        val candidate = targetApkFile(context, update)
        if (!candidate.exists() || candidate.length() < 50_000L) return@withContext null
        if (update.apkSizeBytes > 0L && candidate.length() != update.apkSizeBytes) {
            runCatching { candidate.delete() }
            return@withContext null
        }
        val expectedSha = update.apkSha256.trim().lowercase(Locale.ROOT)
        if (expectedSha.isNotEmpty()) {
            val actualSha = runCatching { computeSha256Hex(candidate) }.getOrNull()
            if (actualSha != expectedSha) {
                runCatching { candidate.delete() }
                return@withContext null
            }
        }
        candidate
    }

    private fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    fun launchPackageInstaller(context: Context, apkFile: File) {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    fun formatMegabytes(bytes: Long): String {
        if (bytes <= 0L) return "0.0 MB"
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
