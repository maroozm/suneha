package `in`.suneha.app.data.store

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "suneha_prefs")

enum class ThemeMode { SYSTEM, DARK, LIGHT }

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = true,
    val amoledBlack: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val bookmarkedIds: Set<String> = emptySet(),
    val enabledAlertCategories: Set<String> = DEFAULT_ALERT_CATEGORIES,
    val lastSeenNoticeIds: Set<String> = emptySet(),
) {
    companion object {
        val DEFAULT_ALERT_CATEGORIES = setOf(
            "advertisement",
            "date_extension",
            "selection_list",
            "waiting_list",
            "exam_update",
            "admit_card",
            "answer_key",
            "dv_notice",
            "result",
        )
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val BOOKMARKED_IDS = stringSetPreferencesKey("bookmarked_ids")
        val ALERT_CATEGORIES = stringSetPreferencesKey("alert_categories")
        val SEEN_NOTICE_IDS = stringSetPreferencesKey("seen_notice_ids")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.DARK

        UserPreferences(
            themeMode = mode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            amoledBlack = prefs[Keys.AMOLED_BLACK] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            bookmarkedIds = prefs[Keys.BOOKMARKED_IDS] ?: emptySet(),
            enabledAlertCategories = prefs[Keys.ALERT_CATEGORIES]
                ?: UserPreferences.DEFAULT_ALERT_CATEGORIES,
            lastSeenNoticeIds = prefs[Keys.SEEN_NOTICE_IDS] ?: emptySet(),
        )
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

    suspend fun markSeenNoticeIds(ids: Set<String>) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SEEN_NOTICE_IDS] ?: emptySet()
            prefs[Keys.SEEN_NOTICE_IDS] = (current + ids).take(200).toSet()
        }
    }
}
