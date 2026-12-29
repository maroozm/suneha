package `in`.suneha.app.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/**
 * Manages per-category FCM topic subscriptions (`site_jkssb_<category>`) safely.
 *
 * When the app is built without `google-services.json` (e.g. local forks or CI
 * without Firebase secrets), all operations gracefully no-op so the app falls
 * back to WorkManager polling without crashing.
 */
object FcmTopicManager {
    private const val TAG = "SunehaFCM"
    const val DEFAULT_SITE_KEY = "jkssb"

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

    fun topicFor(category: String, siteKey: String = DEFAULT_SITE_KEY): String =
        "site_${siteKey}_$category"

    fun isFcmAvailable(context: Context): Boolean {
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
    }

    fun syncSubscriptions(
        context: Context,
        notificationsEnabled: Boolean,
        enabledCategories: Set<String>,
    ) {
        if (!isFcmAvailable(context)) {
            Log.d(TAG, "Firebase not configured; skipping FCM topic sync")
            return
        }

        val messaging = FirebaseMessaging.getInstance()
        ALL_CATEGORIES.forEach { category ->
            val topic = topicFor(category)
            val shouldSubscribe = notificationsEnabled && category in enabledCategories
            applySubscription(messaging, topic, shouldSubscribe)
        }
    }

    fun updateCategorySubscription(
        context: Context,
        category: String,
        shouldSubscribe: Boolean,
    ) {
        if (!isFcmAvailable(context)) return
        val messaging = FirebaseMessaging.getInstance()
        applySubscription(messaging, topicFor(category), shouldSubscribe)
    }

    private fun applySubscription(
        messaging: FirebaseMessaging,
        topic: String,
        subscribe: Boolean,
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
        }
    }
}
