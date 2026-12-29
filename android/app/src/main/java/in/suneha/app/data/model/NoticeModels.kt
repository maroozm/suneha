package `in`.suneha.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
    @SerialName("pdf_size_bytes") val pdfSizeBytes: Long? = null,
    @SerialName("pdf_page_count") val pdfPageCount: Int? = null,
    @SerialName("pdf_is_scanned") val pdfIsScanned: Boolean = false,
    @SerialName("discovered_at") val discoveredAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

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
