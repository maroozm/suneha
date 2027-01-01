package `in`.suneha.app.notifications

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.store.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

class SunehaMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (BuildConfig.DEBUG) {
            Log.i(TAG, "FCM registration token: $token")
        } else {
            Log.i(TAG, "FCM registration token refreshed")
        }

        serviceScope.launch {
            val prefs = SettingsStore(applicationContext).preferences.first()
            FcmTopicManager.syncSubscriptions(
                context = applicationContext,
                notificationsEnabled = prefs.notificationsEnabled,
                enabledCategories = FcmTopicManager.ALL_CATEGORIES.toSet(),
                knownSites = prefs.knownAlertSites,
                mutedSites = prefs.mutedAlertSites,
                forceFullSync = true,
            )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val data = message.data
        val noticeId = data["notice_id"]?.trim().orEmpty()
        val siteKey = data["site_key"]?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val category = data["category"]?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { "general" } ?: "general"
        val channelId = data["channel_id"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: NotificationHelper.channelForCategory(category)
        val groupKey = data["group_key"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: NotificationHelper.portalGroupKey(siteKey)
        val title = data["title"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: message.notification?.title?.takeIf { it.isNotBlank() }
            ?: NotificationHelper.formatPushFallbackTitle(siteKey)
        val body = data["body"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: message.notification?.body.orEmpty()

        serviceScope.launch {
            val store = SettingsStore(applicationContext)
            if (siteKey.isNotEmpty()) {
                store.recordKnownSites(listOf(siteKey))
            }
            val prefs = store.preferences.first()
            if (siteKey.isNotEmpty() && !prefs.isSiteSubscribed(siteKey)) {
                Log.d(TAG, "Ignoring push for notice_id=$noticeId because portal '$siteKey' is unsubscribed")
                return@launch
            }

            if (noticeId.isNotEmpty()) {
                store.recordInboxArrivals(setOf(noticeId))
                store.markSeenNoticeIds(setOf(noticeId))
            }

            if (!prefs.notificationsEnabled) {
                Log.d(TAG, "Skipping OS tray alert for notice_id=$noticeId because push alerts are disabled")
                return@launch
            }

            NotificationHelper.createChannels(applicationContext)
            NotificationHelper.showPushNotification(
                context = applicationContext,
                noticeId = noticeId,
                title = title,
                body = body,
                channelId = channelId,
                groupKey = groupKey,
                siteKey = siteKey,
            )
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SunehaFCM"
    }
}
