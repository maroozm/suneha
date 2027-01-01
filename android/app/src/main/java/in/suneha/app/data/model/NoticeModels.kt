package `in`.suneha.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
data class NoticesResponse(
    val items: List<NoticeItem> = emptyList(),
    val pagination: Pagination = Pagination(),
)

@Serializable
data class NoticeDetailResponse(
    val item: NoticeItem,
    val disclaimer: String = "",
)

@Serializable
data class Pagination(
    val total: Int = 0,
    val limit: Int = 20,
    val offset: Int = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class NoticeItem(
    val id: String,
    @SerialName("site_key") val siteKey: String,
    @SerialName("source_id") val sourceId: String,
    @SerialName("official_url") val officialUrl: String,
    @SerialName("cached_pdf_url") val cachedPdfUrl: String? = null,
    @SerialName("raw_title") val rawTitle: String,
    val category: String = "general",
    @SerialName("advt_number") val advtNumber: String? = null,
    @SerialName("issued_date") val issuedDate: String? = null,
    @SerialName("apply_start_date") val applyStartDate: String? = null,
    @SerialName("apply_end_date") val applyEndDate: String? = null,
    @SerialName("event_date") val eventDate: String? = null,
    @SerialName("total_posts") val totalPosts: Int? = null,
    @SerialName("fee_summary") val feeSummary: String? = null,
    val departments: List<String> = emptyList(),
    val qualifications: List<String> = emptyList(),
    val cadres: List<String> = emptyList(),
    @SerialName("notification_title") val notificationTitle: String,
    @SerialName("one_line_summary") val oneLineSummary: String,
    @SerialName("detailed_summary") val detailedSummary: String? = null,
    val highlights: List<String> = emptyList(),
    @SerialName("ai_summarized") val aiSummarized: Boolean = false,
    @SerialName("ai_model") val aiModel: String? = null,
    @SerialName("pdf_sha256") val pdfSha256: String? = null,
    @SerialName("pdf_size_bytes") val pdfSizeBytes: Long? = null,
    @SerialName("pdf_page_count") val pdfPageCount: Int? = null,
    @SerialName("pdf_is_scanned") val pdfIsScanned: Boolean = false,
    @SerialName("is_removed") val isRemoved: Boolean = false,
    @SerialName("removed_at") val removedAt: String? = null,
    @SerialName("discovered_at") val discoveredAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
) {
    val sourceTag: String
        get() = siteKey.trim().uppercase(Locale.ROOT).ifEmpty { "NOTICE" }

    val displayTitle: String
        get() = stripLeadingSitePrefix(notificationTitle, siteKey)
}

private val LEADING_GRAMMAR_VERBS = setOf(
    "has", "have", "had", "is", "are", "was", "were", "will",
    "invites", "notifies", "announces", "released", "issued",
    "postponed", "extended", "published", "conducts",
)

/**
 * Strips redundant leading board/portal prefix (e.g. "JKSSB: ", "JKSSB - ", "JKSSB ")
 * when the portal is already shown as a dedicated [NoticeItem.sourceTag] badge,
 * while preserving natural sentences such as "JKSSB has postponed...".
 */
fun stripLeadingSitePrefix(title: String, siteKey: String): String {
    val trimmed = title.trim()
    val cleanSite = siteKey.trim()
    if (trimmed.isEmpty() || cleanSite.isEmpty()) return trimmed

    val escaped = Regex.escape(cleanSite)
    val explicitDelimRegex = Regex("^$escaped\\s*[:\\-–—•|]\\s*(.+)$", RegexOption.IGNORE_CASE)
    explicitDelimRegex.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.trim()?.let { rest ->
        if (rest.isNotEmpty()) {
            return rest.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }
    }

    val spacePrefixRegex = Regex("^$escaped\\s+(.+)$", RegexOption.IGNORE_CASE)
    spacePrefixRegex.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.trim()?.let { rest ->
        val firstWord = rest.substringBefore(' ').lowercase(Locale.ROOT)
        if (rest.isNotEmpty() && firstWord !in LEADING_GRAMMAR_VERBS) {
            return rest.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }
    }

    return trimmed
}

@Serializable
data class SourcesResponse(
    val disclaimer: String = "",
    val sources: List<OfficialSource> = emptyList(),
)

@Serializable
data class OfficialSource(
    val id: String,
    @SerialName("site_key") val siteKey: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("source_url") val sourceUrl: String,
    @SerialName("last_checked_at") val lastCheckedAt: String? = null,
    @SerialName("last_changed_at") val lastChangedAt: String? = null,
)

@Serializable
data class AppUpdateInfo(
    val available: Boolean = false,
    val channel: String = "alpha",
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("version_name") val versionName: String = "",
    @SerialName("commit_sha") val commitSha: String = "",
    @SerialName("release_notes") val releaseNotes: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    @SerialName("apk_size_bytes") val apkSizeBytes: Long = 0L,
    @SerialName("apk_sha256") val apkSha256: String = "",
    @SerialName("apk_url") val apkUrl: String = "",
)

fun isRemoteAlphaUpdateNewer(
    remote: AppUpdateInfo,
    installedVersionCode: Int,
    installedCommitSha: String,
): Boolean {
    if (!remote.available || remote.versionCode <= 0 || remote.apkUrl.isBlank()) return false
    if (remote.versionCode < installedVersionCode) return false
    if (remote.versionCode > installedVersionCode) return true
    val remoteSha = remote.commitSha.trim()
    val localSha = installedCommitSha.trim()
    return remoteSha.isNotEmpty() &&
        localSha.isNotEmpty() &&
        localSha != "local" &&
        !remoteSha.equals(localSha, ignoreCase = true)
}
