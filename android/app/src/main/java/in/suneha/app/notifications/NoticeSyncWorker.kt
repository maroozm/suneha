package `in`.suneha.app.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.suneha.app.data.NoticeRepository
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.ui.computeSubscribedSiteFilter
import `in`.suneha.app.ui.filterBySubscribedWebsites
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class NoticeSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val prefs = store.preferences.first()

        val subFilter = computeSubscribedSiteFilter(
            knownSites = prefs.knownAlertSites,
            mutedSites = prefs.mutedAlertSites,
        )
        if (subFilter.noneSubscribed) return Result.success()

        return runCatching {
            val repo = NoticeRepository(applicationContext)
            val notices = repo.refreshNoticesPage(
                limit = NoticeRepository.PAGE_SIZE,
                site = subFilter.apiSiteParam,
            ).items
            store.recordKnownSites(notices.map { it.siteKey })
            val subscribedNotices = filterBySubscribedWebsites(notices, prefs.mutedAlertSites)
            val seen = prefs.lastSeenNoticeIds

            if (seen.isEmpty() || prefs.inboxBaselineEpochMillis <= 0L) {
                // First background run: establish zero-unread baseline without spamming old notices
                store.ensureInboxBaselineInitialized(subscribedNotices, fromServer = true)
                store.markSeenNoticeIds(notices.map { it.id }.toSet())
            } else {
                val fresh = subscribedNotices.filter { notice ->
                    notice.id !in seen && notice.id !in prefs.readNoticeIds
                }
                if (fresh.isNotEmpty()) {
                    store.recordInboxArrivals(fresh.map { it.id }.toSet())
                    if (prefs.notificationsEnabled) {
                        NotificationHelper.showNotices(applicationContext, fresh)
                    }
                }
                store.markSeenNoticeIds(notices.map { it.id }.toSet())
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "suneha_periodic_notice_sync"
        private const val FCM_FALLBACK_INTERVAL_HOURS = 6L
        private const val POLLING_ONLY_INTERVAL_MINUTES = 30L

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val fcmActive = FcmTopicManager.isFcmAvailable(context)
            val request = if (fcmActive) {
                PeriodicWorkRequestBuilder<NoticeSyncWorker>(
                    FCM_FALLBACK_INTERVAL_HOURS,
                    TimeUnit.HOURS,
                )
                    .setConstraints(constraints)
                    .build()
            } else {
                PeriodicWorkRequestBuilder<NoticeSyncWorker>(
                    POLLING_ONLY_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                )
                    .setConstraints(constraints)
                    .build()
            }
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
