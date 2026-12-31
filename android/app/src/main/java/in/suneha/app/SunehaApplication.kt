package `in`.suneha.app

import android.app.Application
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.notifications.DeadlineReminderWorker
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.notifications.NoticeSyncWorker
import `in`.suneha.app.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SunehaApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        NoticeSyncWorker.schedule(this)
        DeadlineReminderWorker.schedulePeriodic(this)

        appScope.launch {
            val prefs = SettingsStore(this@SunehaApplication).preferences.first()
            FcmTopicManager.syncSubscriptions(
                context = this@SunehaApplication,
                notificationsEnabled = prefs.notificationsEnabled,
                enabledCategories = FcmTopicManager.ALL_CATEGORIES.toSet(),
                knownSites = prefs.knownAlertSites,
                mutedSites = prefs.mutedAlertSites,
            )
        }
    }
}
