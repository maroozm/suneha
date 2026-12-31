package `in`.suneha.app.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class TopicSubscriptionPlan(
    val subscribe: Set<String>,
    val unsubscribe: Set<String>,
)

/**
 * Manages multi-portal and per-category FCM topic subscriptions safely.
 *
 * Routing contract (paired with Python scraper `build_fcm_condition`):
 * - Default ("All Official Portals" enabled, `mutedSites` empty): subscribes to `all_sites` +
 *   `cat_<category>`, so newly added websites deliver live pushes immediately without requiring
 *   an APK update, while cleaning up legacy per-site topics (`site_<site>_<category>`).
 * - Custom portal filter (`mutedSites` non-empty): unsubscribes from `all_sites` and `cat_*`, and
 *   subscribes only to `site_<enabledSite>_<enabledCategory>` for unmuted portals.
 */
object FcmTopicManager {
    private const val TAG = "SunehaFCM"
    private const val TOPIC_CACHE_PREFS = "suneha_fcm_topic_cache"
    private const val KEY_SUBSCRIBED_TOPICS = "subscribed_topics"
    private const val KEY_MIGRATED_MULTI_SITE = "migrated_multi_site_v1"

    const val ALL_SITES_TOPIC = "all_sites"
    const val DEFAULT_SITE_KEY = "jkssb"

    private val cacheLock = Any()

    val ALL_CATEGORIES: List<String> = listOf(
        "advertisement",
        "date_extension",
        "selection_list",
        "waiting_list",
        "result",
        "exam_update",
        "admit_card",
        "answer_key",
        "dv_notice",
        "syllabus",
        "general",
    )

    fun normalizeSiteKey(siteKey: String): String =
        siteKey.trim().lowercase(Locale.ROOT)

    fun categoryTopicFor(category: String): String =
        "cat_${category.trim().lowercase(Locale.ROOT)}"

    fun siteTopicFor(category: String, siteKey: String = DEFAULT_SITE_KEY): String {
        val cleanSite = normalizeSiteKey(siteKey).ifEmpty { DEFAULT_SITE_KEY }
        val cleanCat = category.trim().lowercase(Locale.ROOT)
        return "site_${cleanSite}_$cleanCat"
    }

    fun topicFor(category: String, siteKey: String = DEFAULT_SITE_KEY): String =
        siteTopicFor(category, siteKey)

    fun computeSubscriptionPlan(
        notificationsEnabled: Boolean,
        enabledCategories: Set<String> = ALL_CATEGORIES.toSet(),
        knownSites: Set<String> = setOf(DEFAULT_SITE_KEY),
        mutedSites: Set<String> = emptySet(),
    ): TopicSubscriptionPlan {
        val normalizedSites = (knownSites + DEFAULT_SITE_KEY)
            .map(::normalizeSiteKey)
            .filter { it.isNotEmpty() }
            .toSet()
        val normalizedMuted = mutedSites
            .map(::normalizeSiteKey)
            .filter { it.isNotEmpty() }
            .toSet()
        val normalizedEnabledCats = enabledCategories
            .map { it.trim().lowercase(Locale.ROOT) }
            .toSet()
        val activeCategories = ALL_CATEGORIES.filter { it in normalizedEnabledCats }.toSet()

        val allCategoryTopics = ALL_CATEGORIES.map(::categoryTopicFor).toSet()
        val allSiteTopics = normalizedSites.flatMap { site ->
            ALL_CATEGORIES.map { cat -> siteTopicFor(cat, site) }
        }.toSet()

        if (!notificationsEnabled || activeCategories.isEmpty()) {
            return TopicSubscriptionPlan(
                subscribe = emptySet(),
                unsubscribe = setOf(ALL_SITES_TOPIC) + allCategoryTopics + allSiteTopics,
            )
        }

        if (normalizedMuted.isEmpty()) {
            val subscribe = setOf(ALL_SITES_TOPIC) + activeCategories.map(::categoryTopicFor)
            val inactiveCategoryTopics = (ALL_CATEGORIES - activeCategories).map(::categoryTopicFor)
            return TopicSubscriptionPlan(
                subscribe = subscribe,
                unsubscribe = inactiveCategoryTopics.toSet() + allSiteTopics,
            )
        }

        val activeSites = normalizedSites - normalizedMuted
        if (activeSites.isEmpty()) {
            return TopicSubscriptionPlan(
                subscribe = emptySet(),
                unsubscribe = setOf(ALL_SITES_TOPIC) + allCategoryTopics + allSiteTopics,
            )
        }

        val subscribe = activeSites.flatMap { site ->
            activeCategories.map { cat -> siteTopicFor(cat, site) }
        }.toSet()
        return TopicSubscriptionPlan(
            subscribe = subscribe,
            unsubscribe = (setOf(ALL_SITES_TOPIC) + allCategoryTopics + allSiteTopics) - subscribe,
        )
    }

    fun isFcmAvailable(context: Context): Boolean {
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
    }

    fun syncSubscriptions(
        context: Context,
        notificationsEnabled: Boolean,
        enabledCategories: Set<String>,
        knownSites: Set<String> = setOf(DEFAULT_SITE_KEY),
        mutedSites: Set<String> = emptySet(),
        forceFullSync: Boolean = false,
    ) {
        if (!isFcmAvailable(context)) {
            Log.d(TAG, "Firebase not configured; skipping FCM topic sync")
            return
        }

        val plan = computeSubscriptionPlan(
            notificationsEnabled = notificationsEnabled,
            enabledCategories = enabledCategories,
            knownSites = knownSites,
            mutedSites = mutedSites,
        )

        val appContext = context.applicationContext
        val cachePrefs = appContext.getSharedPreferences(TOPIC_CACHE_PREFS, Context.MODE_PRIVATE)
        val (toSubscribe, toUnsubscribe, isFullMigration) = synchronized(cacheLock) {
            val migrated = cachePrefs.getBoolean(KEY_MIGRATED_MULTI_SITE, false)
            val cachedSubscribed = cachePrefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet()).orEmpty().toSet()
            if (forceFullSync || !migrated) {
                Triple(plan.subscribe, plan.unsubscribe, true)
            } else {
                Triple(
                    plan.subscribe - cachedSubscribed,
                    (cachedSubscribed - plan.subscribe).intersect(plan.unsubscribe),
                    false,
                )
            }
        }

        if (toSubscribe.isEmpty() && toUnsubscribe.isEmpty()) {
            return
        }

        val messaging = FirebaseMessaging.getInstance()
        val totalOps = toSubscribe.size + toUnsubscribe.size
        val remainingOps = AtomicInteger(totalOps)
        val failedOps = AtomicInteger(0)

        fun onOpDone(topic: String, subscribed: Boolean, ok: Boolean) {
            if (ok) {
                synchronized(cacheLock) {
                    val current = cachePrefs.getStringSet(KEY_SUBSCRIBED_TOPICS, emptySet())
                        .orEmpty()
                        .toMutableSet()
                    if (subscribed) current.add(topic) else current.remove(topic)
                    cachePrefs.edit().putStringSet(KEY_SUBSCRIBED_TOPICS, current).apply()
                }
            } else {
                failedOps.incrementAndGet()
            }

            if (isFullMigration && remainingOps.decrementAndGet() == 0 && failedOps.get() == 0) {
                synchronized(cacheLock) {
                    cachePrefs.edit().putBoolean(KEY_MIGRATED_MULTI_SITE, true).apply()
                }
            }
        }

        toSubscribe.forEach { topic ->
            applySubscription(messaging, topic, subscribe = true) { ok ->
                onOpDone(topic, subscribed = true, ok = ok)
            }
        }
        toUnsubscribe.forEach { topic ->
            applySubscription(messaging, topic, subscribe = false) { ok ->
                onOpDone(topic, subscribed = false, ok = ok)
            }
        }
    }

    private fun applySubscription(
        messaging: FirebaseMessaging,
        topic: String,
        subscribe: Boolean,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val task = if (subscribe) {
            messaging.subscribeToTopic(topic)
        } else {
            messaging.unsubscribeFromTopic(topic)
        }
        task.addOnCompleteListener { result ->
            val action = if (subscribe) "subscribe" else "unsubscribe"
            if (result.isSuccessful) {
                Log.d(TAG, "FCM $action succeeded for topic '$topic'")
            } else {
                Log.w(TAG, "FCM $action failed for topic '$topic'", result.exception)
            }
            onComplete?.invoke(result.isSuccessful)
        }
    }
}
