package `in`.suneha.app.data.store

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.ui.isNoticeUnreadInInbox
import `in`.suneha.app.ui.isWebsiteSubscribed
import `in`.suneha.app.ui.maxDiscoveredAtEpochMillis
import `in`.suneha.app.ui.unreadInboxNotices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

private val Context.dataStore by preferencesDataStore(name = "suneha_prefs")

enum class ThemeMode { SYSTEM, DARK, LIGHT }

@Serializable
data class ReminderTarget(
    val noticeId: String,
    val title: String,
    val siteKey: String = "jkssb",
    val category: String = "general",
    val applyEndDate: String? = null,
    val eventDate: String? = null,
) {
    companion object {
        fun fromNotice(notice: NoticeItem): ReminderTarget = ReminderTarget(
            noticeId = notice.id,
            title = notice.notificationTitle,
            siteKey = notice.siteKey,
            category = notice.category,
            applyEndDate = notice.applyEndDate,
            eventDate = notice.eventDate,
        )
    }
}

data class UserPreferences(
    val userName: String = "",
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = true,
    val amoledBlack: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val hasCompletedOnboarding: Boolean = false,
    val bookmarkedIds: Set<String> = emptySet(),
    val enabledAlertCategories: Set<String> = DEFAULT_ALERT_CATEGORIES,
    val mutedAlertSites: Set<String> = emptySet(),
    val knownAlertSites: Set<String> = DEFAULT_KNOWN_SITES,
    val lastSeenNoticeIds: Set<String> = emptySet(),
    val readNoticeIds: Set<String> = emptySet(),
    val hasSeededReadIds: Boolean = false,
    val inboxBaselineEpochMillis: Long = 0L,
    val hasSeededInboxFromServer: Boolean = false,
    val pendingInboxIds: Set<String> = emptySet(),
    val reminderTargets: Map<String, ReminderTarget> = emptyMap(),
    val firedReminderKeys: Set<String> = emptySet(),
) {
    val remindedIds: Set<String> get() = reminderTargets.keys

    fun isSiteSubscribed(siteKey: String?): Boolean =
        isWebsiteSubscribed(siteKey, mutedAlertSites)

    fun isNoticeUnread(notice: NoticeItem): Boolean =
        isNoticeUnreadInInbox(notice, this)

    fun unreadNotices(notices: List<NoticeItem>): List<NoticeItem> =
        unreadInboxNotices(notices, this)

    companion object {
        val DEFAULT_KNOWN_SITES = setOf("jkssb", "jkpsc", "jkhed", "jksed")

        val DEFAULT_ALERT_CATEGORIES: Set<String> = FcmTopicManager.ALL_CATEGORIES.toSet()

        fun sanitizeUserName(raw: String): String =
            raw.trim().replace(Regex("\\s+"), " ").take(32)
    }
}

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val USER_NAME = stringPreferencesKey("user_name")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val BOOKMARKED_IDS = stringSetPreferencesKey("bookmarked_ids")
        val ALERT_CATEGORIES = stringSetPreferencesKey("alert_categories")
        val MUTED_ALERT_SITES = stringSetPreferencesKey("muted_alert_sites")
        val KNOWN_ALERT_SITES = stringSetPreferencesKey("known_alert_sites")
        val SEEN_NOTICE_IDS = stringSetPreferencesKey("seen_notice_ids")
        val READ_NOTICE_IDS = stringSetPreferencesKey("read_notice_ids")
        val READ_NOTICE_IDS_ORDERED_JSON = stringPreferencesKey("read_notice_ids_ordered_json")
        val HAS_SEEDED_READ_IDS = booleanPreferencesKey("has_seeded_read_ids")
        val INBOX_BASELINE_EPOCH_MS = longPreferencesKey("inbox_baseline_epoch_ms")
        val HAS_SEEDED_INBOX_FROM_SERVER = booleanPreferencesKey("has_seeded_inbox_from_server")
        val PENDING_INBOX_IDS = stringSetPreferencesKey("pending_inbox_ids")
        val REMINDER_TARGETS_JSON = stringPreferencesKey("reminder_targets_json")
        val FIRED_REMINDER_KEYS = stringSetPreferencesKey("fired_reminder_keys")
    }

    private fun decodeReminderTargets(raw: String?): Map<String, ReminderTarget> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ReminderTarget>>(raw)
        }.getOrDefault(emptyMap())
    }

    private fun decodeOrderedReadIds(prefs: Preferences): List<String> {
        val raw = prefs[Keys.READ_NOTICE_IDS_ORDERED_JSON]
        if (!raw.isNullOrBlank()) {
            val decoded = runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
            if (decoded != null) {
                return decoded.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            }
        }
        return (prefs[Keys.READ_NOTICE_IDS] ?: emptySet())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun writeOrderedReadIds(
        prefs: MutablePreferences,
        newestFirstIds: Iterable<String>,
    ): Set<String> {
        val existing = decodeOrderedReadIds(prefs)
        val combined = (newestFirstIds.map { it.trim() }.filter { it.isNotEmpty() } + existing)
            .distinct()
            .take(MAX_STORED_READ_IDS)
        val asSet = combined.toSet()
        prefs[Keys.READ_NOTICE_IDS_ORDERED_JSON] = json.encodeToString(combined)
        prefs[Keys.READ_NOTICE_IDS] = asSet
        prefs[Keys.HAS_SEEDED_READ_IDS] = true
        return asSet
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.DARK
        val readIds = decodeOrderedReadIds(prefs).toSet()
        val pendingIds = (prefs[Keys.PENDING_INBOX_IDS] ?: emptySet())
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in readIds }
            .toSet()

        UserPreferences(
            userName = UserPreferences.sanitizeUserName(prefs[Keys.USER_NAME].orEmpty()),
            themeMode = mode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            amoledBlack = prefs[Keys.AMOLED_BLACK] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            bookmarkedIds = prefs[Keys.BOOKMARKED_IDS] ?: emptySet(),
            // Website-only alert model: all notice categories are enabled for subscribed portals.
            enabledAlertCategories = UserPreferences.DEFAULT_ALERT_CATEGORIES,
            mutedAlertSites = (prefs[Keys.MUTED_ALERT_SITES] ?: emptySet())
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet(),
            knownAlertSites = ((prefs[Keys.KNOWN_ALERT_SITES] ?: emptySet()) + UserPreferences.DEFAULT_KNOWN_SITES)
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet(),
            lastSeenNoticeIds = prefs[Keys.SEEN_NOTICE_IDS] ?: emptySet(),
            readNoticeIds = readIds,
            hasSeededReadIds = prefs[Keys.HAS_SEEDED_READ_IDS] ?: false,
            inboxBaselineEpochMillis = prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L,
            hasSeededInboxFromServer = prefs[Keys.HAS_SEEDED_INBOX_FROM_SERVER] ?: false,
            pendingInboxIds = pendingIds,
            reminderTargets = decodeReminderTargets(prefs[Keys.REMINDER_TARGETS_JSON]),
            firedReminderKeys = prefs[Keys.FIRED_REMINDER_KEYS] ?: emptySet(),
        )
    }

    suspend fun setUserName(name: String) {
        val clean = UserPreferences.sanitizeUserName(name)
        context.dataStore.edit { it[Keys.USER_NAME] = clean }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAmoledBlack(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AMOLED_BLACK] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun completeOnboarding(
        notificationsEnabled: Boolean,
        userName: String = "",
        mutedSites: Set<String>? = null,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val cleanName = UserPreferences.sanitizeUserName(userName)
        context.dataStore.edit { prefs ->
            val wasCompleted = prefs[Keys.HAS_COMPLETED_ONBOARDING] == true
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
            prefs[Keys.NOTIFICATIONS_ENABLED] = notificationsEnabled
            prefs[Keys.USER_NAME] = cleanName
            if (!wasCompleted || (prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L) <= 0L) {
                val existingBaseline = prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L
                prefs[Keys.INBOX_BASELINE_EPOCH_MS] = maxOf(existingBaseline, nowEpochMillis)
                prefs[Keys.PENDING_INBOX_IDS] = emptySet()
            }
            if (mutedSites != null) {
                val normalizedMuted = mutedSites
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }
                    .toSet()
                prefs[Keys.MUTED_ALERT_SITES] = normalizedMuted
                val known = ((prefs[Keys.KNOWN_ALERT_SITES] ?: emptySet()) + UserPreferences.DEFAULT_KNOWN_SITES + normalizedMuted)
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }
                    .toSet()
                prefs[Keys.KNOWN_ALERT_SITES] = known
            }
        }
    }

    suspend fun toggleBookmark(noticeId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.BOOKMARKED_IDS] ?: emptySet()
            prefs[Keys.BOOKMARKED_IDS] = if (noticeId in current) {
                current - noticeId
            } else {
                current + noticeId
            }
        }
    }

    suspend fun toggleAlertCategory(category: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.ALERT_CATEGORIES] ?: UserPreferences.DEFAULT_ALERT_CATEGORIES
            prefs[Keys.ALERT_CATEGORIES] = if (category in current) {
                current - category
            } else {
                current + category
            }
        }
    }

    suspend fun toggleAlertSite(siteKey: String) {
        val clean = siteKey.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val known = ((prefs[Keys.KNOWN_ALERT_SITES] ?: emptySet()) + UserPreferences.DEFAULT_KNOWN_SITES + clean)
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet()
            prefs[Keys.KNOWN_ALERT_SITES] = known
            val muted = (prefs[Keys.MUTED_ALERT_SITES] ?: emptySet())
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet()
            prefs[Keys.MUTED_ALERT_SITES] = if (clean in muted) muted - clean else muted + clean
        }
    }

    suspend fun recordKnownSites(siteKeys: Collection<String>): Boolean {
        val cleaned = siteKeys
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (cleaned.isEmpty()) return false
        var added = false
        context.dataStore.edit { prefs ->
            val current = ((prefs[Keys.KNOWN_ALERT_SITES] ?: emptySet()) + UserPreferences.DEFAULT_KNOWN_SITES)
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet()
            val next = current + cleaned
            if (next != current) {
                prefs[Keys.KNOWN_ALERT_SITES] = next
                added = true
            }
        }
        return added
    }

    suspend fun markSeenNoticeIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SEEN_NOTICE_IDS] ?: emptySet()
            prefs[Keys.SEEN_NOTICE_IDS] = (ids + current).take(MAX_STORED_SEEN_IDS).toSet()
        }
    }

    /**
     * Establishes the user's zero-unread baseline on first launch (or upgrade from pre-baseline builds),
     * ensuring historical and paginated archive notices never appear as unread notifications.
     */
    suspend fun ensureInboxBaselineInitialized(
        initialNotices: List<NoticeItem>,
        fromServer: Boolean,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val maxDiscovered = maxDiscoveredAtEpochMillis(initialNotices)
        val initialIds = initialNotices.map { it.id }
        context.dataStore.edit { prefs ->
            val currentBaseline = prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L
            val seededFromServer = prefs[Keys.HAS_SEEDED_INBOX_FROM_SERVER] == true

            if (currentBaseline <= 0L) {
                prefs[Keys.INBOX_BASELINE_EPOCH_MS] = maxOf(nowEpochMillis, maxDiscovered)
                if (fromServer) {
                    prefs[Keys.HAS_SEEDED_INBOX_FROM_SERVER] = true
                }
                prefs[Keys.PENDING_INBOX_IDS] = emptySet()
                if (initialIds.isNotEmpty()) {
                    writeOrderedReadIds(prefs, initialIds)
                }
            } else if (fromServer && !seededFromServer) {
                val pending = prefs[Keys.PENDING_INBOX_IDS] ?: emptySet()
                val nonPendingMax = maxDiscoveredAtEpochMillis(
                    initialNotices.filter { it.id !in pending },
                )
                prefs[Keys.INBOX_BASELINE_EPOCH_MS] = maxOf(currentBaseline, nonPendingMax)
                prefs[Keys.HAS_SEEDED_INBOX_FROM_SERVER] = true
                if (prefs[Keys.HAS_SEEDED_READ_IDS] != true && initialIds.isNotEmpty()) {
                    writeOrderedReadIds(prefs, initialIds.filter { it !in pending })
                }
            }
        }
    }

    suspend fun recordInboxArrivals(noticeIds: Set<String>) {
        val cleaned = noticeIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (cleaned.isEmpty()) return
        context.dataStore.edit { prefs ->
            val baseline = prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L
            val onboarded = prefs[Keys.HAS_COMPLETED_ONBOARDING] == true
            if (!onboarded && baseline <= 0L) return@edit

            val readIds = decodeOrderedReadIds(prefs).toSet()
            val unreadArrivals = cleaned - readIds
            if (unreadArrivals.isEmpty()) return@edit

            val currentPending = prefs[Keys.PENDING_INBOX_IDS] ?: emptySet()
            prefs[Keys.PENDING_INBOX_IDS] =
                (unreadArrivals + currentPending).take(MAX_PENDING_INBOX_IDS).toSet()
        }
    }

    suspend fun markNoticeRead(noticeId: String) {
        val cleanId = noticeId.trim()
        if (cleanId.isEmpty()) return
        context.dataStore.edit { prefs ->
            writeOrderedReadIds(prefs, listOf(cleanId))
            val pending = prefs[Keys.PENDING_INBOX_IDS] ?: emptySet()
            if (cleanId in pending) {
                prefs[Keys.PENDING_INBOX_IDS] = pending - cleanId
            }
        }
    }

    suspend fun markAllNoticesRead(
        ids: Set<String>,
        latestDiscoveredEpochMillis: Long = 0L,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val cleanIds = ids.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        context.dataStore.edit { prefs ->
            val pending = (prefs[Keys.PENDING_INBOX_IDS] ?: emptySet()).toList()
            writeOrderedReadIds(prefs, cleanIds + pending)
            prefs[Keys.PENDING_INBOX_IDS] = emptySet()
            val currentBaseline = prefs[Keys.INBOX_BASELINE_EPOCH_MS] ?: 0L
            prefs[Keys.INBOX_BASELINE_EPOCH_MS] =
                maxOf(currentBaseline, nowEpochMillis, latestDiscoveredEpochMillis)
        }
    }

    suspend fun upsertReminderTarget(target: ReminderTarget) {
        context.dataStore.edit { prefs ->
            val current = decodeReminderTargets(prefs[Keys.REMINDER_TARGETS_JSON]).toMutableMap()
            current[target.noticeId] = target
            prefs[Keys.REMINDER_TARGETS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun removeReminderTarget(noticeId: String) {
        context.dataStore.edit { prefs ->
            val current = decodeReminderTargets(prefs[Keys.REMINDER_TARGETS_JSON]).toMutableMap()
            current.remove(noticeId)
            prefs[Keys.REMINDER_TARGETS_JSON] = json.encodeToString(current)
            val fired = prefs[Keys.FIRED_REMINDER_KEYS] ?: emptySet()
            prefs[Keys.FIRED_REMINDER_KEYS] = fired.filterNot { it.startsWith("$noticeId:") }.toSet()
        }
    }

    suspend fun syncReminderTargets(notices: List<NoticeItem>): List<ReminderTarget> {
        val byId = notices.associateBy { it.id }
        val changed = mutableListOf<ReminderTarget>()
        context.dataStore.edit { prefs ->
            val current = decodeReminderTargets(prefs[Keys.REMINDER_TARGETS_JSON]).toMutableMap()
            if (current.isEmpty()) return@edit
            var dirty = false
            for ((id, existing) in current.entries.toList()) {
                val fresh = byId[id] ?: continue
                val updated = ReminderTarget.fromNotice(fresh)
                if (updated != existing) {
                    current[id] = updated
                    changed.add(updated)
                    dirty = true
                }
            }
            if (dirty) {
                prefs[Keys.REMINDER_TARGETS_JSON] = json.encodeToString(current)
            }
        }
        return changed
    }

    suspend fun recordFiredRemindersAndPrune(
        newlyFiredKeys: Set<String>,
        activeTargetIds: Set<String>,
    ) {
        context.dataStore.edit { prefs ->
            val current = decodeReminderTargets(prefs[Keys.REMINDER_TARGETS_JSON])
            val pruned = current.filterKeys { it in activeTargetIds }
            prefs[Keys.REMINDER_TARGETS_JSON] = json.encodeToString(pruned)

            val fired = ((prefs[Keys.FIRED_REMINDER_KEYS] ?: emptySet()) + newlyFiredKeys)
                .filter { key -> key.substringBefore(':') in activeTargetIds }
                .toSet()
            prefs[Keys.FIRED_REMINDER_KEYS] = fired
        }
    }

    companion object {
        private const val MAX_STORED_READ_IDS = 1500
        private const val MAX_STORED_SEEN_IDS = 500
        private const val MAX_PENDING_INBOX_IDS = 200
    }
}
