package `in`.suneha.app.ui

import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.theme.daysUntilDate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SQLITE_UTC_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

data class SubscriptionSiteFilter(
    val knownSites: Set<String>,
    val subscribedSites: Set<String>,
    val noneSubscribed: Boolean,
    val activePortal: String?,
    val apiSiteParam: String?,
)

fun normalizeSiteKey(siteKey: String?): String =
    siteKey?.trim()?.lowercase(Locale.ROOT).orEmpty()

fun normalizeSiteSet(siteKeys: Iterable<String>): Set<String> =
    siteKeys
        .map(::normalizeSiteKey)
        .filter { it.isNotEmpty() }
        .toSet()

fun isWebsiteSubscribed(
    siteKey: String?,
    mutedSites: Set<String>,
): Boolean {
    val clean = normalizeSiteKey(siteKey)
    if (clean.isEmpty() || mutedSites.isEmpty()) return true
    return mutedSites.none { normalizeSiteKey(it) == clean }
}

fun filterBySubscribedWebsites(
    notices: List<NoticeItem>,
    mutedSites: Set<String>,
): List<NoticeItem> {
    if (mutedSites.isEmpty()) return notices
    val normalizedMuted = normalizeSiteSet(mutedSites)
    if (normalizedMuted.isEmpty()) return notices
    return notices.filter { normalizeSiteKey(it.siteKey) !in normalizedMuted }
}

fun computeSubscribedSiteFilter(
    knownSites: Iterable<String>,
    mutedSites: Iterable<String>,
    selectedPortal: String? = null,
): SubscriptionSiteFilter {
    val allKnown = normalizeSiteSet(knownSites)
    val normalizedMuted = normalizeSiteSet(mutedSites)
    val subscribed = allKnown - normalizedMuted
    val noneSubscribed = allKnown.isNotEmpty() && subscribed.isEmpty()
    val cleanPortal = normalizeSiteKey(selectedPortal)
        .takeIf { it.isNotEmpty() && it != "all" && it !in normalizedMuted }

    val apiSiteParam = when {
        noneSubscribed -> null
        cleanPortal != null -> cleanPortal
        normalizedMuted.any { it in allKnown } -> subscribed.sorted().joinToString(",")
        else -> null
    }

    return SubscriptionSiteFilter(
        knownSites = allKnown,
        subscribedSites = subscribed,
        noneSubscribed = noneSubscribed,
        activePortal = cleanPortal,
        apiSiteParam = apiSiteParam,
    )
}

fun parseDiscoveredAtEpochMillis(discoveredAt: String?): Long? {
    val raw = discoveredAt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    runCatching { return Instant.parse(raw).toEpochMilli() }
    runCatching { return OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
    runCatching {
        return LocalDateTime.parse(raw.take(19), SQLITE_UTC_FORMATTER)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    }
    return null
}

fun maxDiscoveredAtEpochMillis(notices: Iterable<NoticeItem>): Long =
    notices.mapNotNull { parseDiscoveredAtEpochMillis(it.discoveredAt) }.maxOrNull() ?: 0L

fun isNoticeUnreadInInbox(
    notice: NoticeItem,
    prefs: UserPreferences,
): Boolean {
    if (!isWebsiteSubscribed(notice.siteKey, prefs.mutedAlertSites)) return false
    if (notice.id in prefs.readNoticeIds) return false
    if (prefs.inboxBaselineEpochMillis <= 0L) return false
    if (notice.id in prefs.pendingInboxIds) return true
    val discoveredMs = parseDiscoveredAtEpochMillis(notice.discoveredAt) ?: return false
    return discoveredMs > prefs.inboxBaselineEpochMillis
}

fun unreadInboxNotices(
    notices: List<NoticeItem>,
    prefs: UserPreferences,
): List<NoticeItem> =
    notices
        .distinctBy { it.id }
        .filter { isNoticeUnreadInInbox(it, prefs) }

fun resolveVisibleSavedNotices(
    savedNotices: List<NoticeItem>,
    feedNotices: List<NoticeItem>,
    searchResults: List<NoticeItem>,
    bookmarkedIds: Set<String>,
    mutedSites: Set<String>,
): List<NoticeItem> {
    if (bookmarkedIds.isEmpty()) return emptyList()
    val normalizedMuted = normalizeSiteSet(mutedSites)
    fun allowed(item: NoticeItem): Boolean =
        item.id in bookmarkedIds && normalizeSiteKey(item.siteKey) !in normalizedMuted

    val freshById = (feedNotices + searchResults).associateBy { it.id }
    val byId = LinkedHashMap<String, NoticeItem>()
    savedNotices.forEach { item ->
        val candidate = freshById[item.id] ?: item
        if (allowed(candidate)) {
            byId[item.id] = candidate
        }
    }
    feedNotices.forEach { item ->
        if (item.id !in byId && allowed(item)) {
            byId[item.id] = item
        }
    }
    searchResults.forEach { item ->
        if (item.id !in byId && allowed(item)) {
            byId[item.id] = item
        }
    }
    return byId.values.toList()
}

fun matchesNoticeFilter(
    item: NoticeItem,
    selectedFilter: String,
    searchQuery: String,
    bookmarkedIds: Set<String>,
    today: LocalDate = LocalDate.now(),
    mutedSites: Set<String> = emptySet(),
): Boolean {
    if (!isWebsiteSubscribed(item.siteKey, mutedSites)) return false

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

    val q = searchQuery.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return true

    return item.notificationTitle.lowercase(Locale.ROOT).contains(q) ||
        item.oneLineSummary.lowercase(Locale.ROOT).contains(q) ||
        item.rawTitle.lowercase(Locale.ROOT).contains(q) ||
        (item.advtNumber?.lowercase(Locale.ROOT)?.contains(q) == true) ||
        item.departments.any { it.lowercase(Locale.ROOT).contains(q) } ||
        item.qualifications.any { it.lowercase(Locale.ROOT).contains(q) }
}

fun filterNotices(
    notices: List<NoticeItem>,
    selectedFilter: String,
    searchQuery: String,
    bookmarkedIds: Set<String>,
    today: LocalDate = LocalDate.now(),
    mutedSites: Set<String> = emptySet(),
): List<NoticeItem> = notices.filter {
    matchesNoticeFilter(
        item = it,
        selectedFilter = selectedFilter,
        searchQuery = searchQuery,
        bookmarkedIds = bookmarkedIds,
        today = today,
        mutedSites = mutedSites,
    )
}
