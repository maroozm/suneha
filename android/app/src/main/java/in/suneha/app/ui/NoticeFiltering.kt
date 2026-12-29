package `in`.suneha.app.ui

import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.theme.daysUntilDate
import java.time.LocalDate

fun matchesNoticeFilter(
    item: NoticeItem,
    selectedFilter: String,
    searchQuery: String,
    bookmarkedIds: Set<String>,
    today: LocalDate = LocalDate.now(),
): Boolean {
    val matchesCategory = when (selectedFilter) {
        "all" -> true
        "advertisement" -> item.category == "advertisement" || item.category == "date_extension"
        "selection" -> item.category in setOf("selection_list", "waiting_list", "result")
        "exam" -> item.category in setOf("exam_update", "admit_card", "answer_key", "dv_notice")
        "open" -> {
            val d = daysUntilDate(item.applyEndDate, today)
            d != null && d >= 0
        }
        "saved" -> item.id in bookmarkedIds
        else -> true
    }
    if (!matchesCategory) return false

    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) return true

    return item.notificationTitle.lowercase().contains(q) ||
        item.oneLineSummary.lowercase().contains(q) ||
        item.rawTitle.lowercase().contains(q) ||
        (item.advtNumber?.lowercase()?.contains(q) == true) ||
        item.departments.any { it.lowercase().contains(q) } ||
        item.qualifications.any { it.lowercase().contains(q) }
}

fun filterNotices(
    notices: List<NoticeItem>,
    selectedFilter: String,
    searchQuery: String,
    bookmarkedIds: Set<String>,
    today: LocalDate = LocalDate.now(),
): List<NoticeItem> = notices.filter {
    matchesNoticeFilter(
        item = it,
        selectedFilter = selectedFilter,
        searchQuery = searchQuery,
        bookmarkedIds = bookmarkedIds,
        today = today,
    )
}
