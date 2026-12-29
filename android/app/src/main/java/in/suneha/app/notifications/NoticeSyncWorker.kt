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
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class NoticeSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val prefs = store.preferences.first()
        if (!prefs.notificationsEnabled) return Result.success()

        return runCatching {
            val repo = NoticeRepository(applicationContext)
            val notices = repo.refreshNotices()
            val seen = prefs.lastSeenNoticeIds

            if (seen.isEmpty()) {
                // First background run: seed seen IDs without spamming old notices
                store.markSeenNoticeIds(notices.map { it.id }.toSet())
            } else {
                val fresh = notices.filter {
                    it.id !in seen && it.category in prefs.enabledAlertCategories
                }
                if (fresh.isNotEmpty()) {
                    NotificationHelper.showNotices(applicationContext, fresh)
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

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<NoticeSyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
