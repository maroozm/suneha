package `in`.suneha.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.suneha.app.data.store.ReminderTarget
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.ui.theme.formatDisplayDate
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit

class DeadlineReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val prefs = store.preferences.first()
        if (prefs.reminderTargets.isEmpty()) return Result.success()

        val today = LocalDate.now()
        val fired = prefs.firedReminderKeys
        val newlyFired = mutableSetOf<String>()
        val activeIds = mutableSetOf<String>()

        for ((id, target) in prefs.reminderTargets) {
            val trackedDates = listOf(
                DATE_KIND_APPLY_END to target.applyEndDate,
                DATE_KIND_EVENT to target.eventDate,
            ).mapNotNull { (kind, iso) ->
                if (iso.isNullOrBlank()) null
                else parseIsoDate(iso)?.let { Triple(kind, iso.take(10), it) }
            }

            if (trackedDates.none { (_, _, date) -> !date.isBefore(today) }) {
                continue
            }
            activeIds.add(id)
            if (!prefs.isSiteSubscribed(target.siteKey)) {
                continue
            }

            for ((kind, isoDate, targetDate) in trackedDates) {
                val daysUntil = ChronoUnit.DAYS.between(today, targetDate)
                if (daysUntil < 0) continue

                val key7d = reminderKey(id, kind, isoDate, "7d")
                val key3d = reminderKey(id, kind, isoDate, "3d")
                val key1d = reminderKey(id, kind, isoDate, "1d")

                when {
                    daysUntil in 0..1 && key1d !in fired -> {
                        val (title, body) = buildCopy(target, kind, isoDate, daysUntil)
                        if (NotificationHelper.showDeadlineReminder(
                                context = applicationContext,
                                reminderKey = key1d,
                                noticeId = id,
                                title = title,
                                body = body,
                            )
                        ) {
                            newlyFired.add(key1d)
                            newlyFired.add(key3d)
                            newlyFired.add(key7d)
                        }
                    }

                    daysUntil in 2..3 && key3d !in fired -> {
                        val (title, body) = buildCopy(target, kind, isoDate, daysUntil)
                        if (NotificationHelper.showDeadlineReminder(
                                context = applicationContext,
                                reminderKey = key3d,
                                noticeId = id,
                                title = title,
                                body = body,
                            )
                        ) {
                            newlyFired.add(key3d)
                            newlyFired.add(key7d)
                        }
                    }

                    daysUntil in 6..7 && key7d !in fired -> {
                        val (title, body) = buildCopy(target, kind, isoDate, daysUntil)
                        if (NotificationHelper.showDeadlineReminder(
                                context = applicationContext,
                                reminderKey = key7d,
                                noticeId = id,
                                title = title,
                                body = body,
                            )
                        ) {
                            newlyFired.add(key7d)
                        }
                    }
                }
            }
        }

        store.recordFiredRemindersAndPrune(
            newlyFiredKeys = newlyFired,
            activeTargetIds = activeIds,
        )
        return Result.success()
    }

    private fun buildCopy(
        target: ReminderTarget,
        kind: String,
        isoDate: String,
        daysUntil: Long,
    ): Pair<String, String> {
        val displayDate = formatDisplayDate(isoDate) ?: isoDate
        val portalLabel = target.siteKey.trim().uppercase(Locale.ROOT).ifEmpty { "Official" }
        return if (kind == DATE_KIND_APPLY_END) {
            when (daysUntil) {
                0L -> "Closing today: ${target.title}" to
                    "$portalLabel application window closes today ($displayDate). Verify details in the official PDF."
                1L -> "Closing tomorrow: ${target.title}" to
                    "About 24 hours left to apply ($displayDate)."
                else -> "Closing in $daysUntil days: ${target.title}" to
                    "$portalLabel application deadline is $displayDate."
            }
        } else {
            val eventLabel = when (target.category) {
                "dv_notice" -> "DV"
                "exam_update", "admit_card" -> "Exam"
                else -> "Event"
            }
            when (daysUntil) {
                0L -> "$eventLabel today: ${target.title}" to
                    "Scheduled for today ($displayDate). Check the official PDF for reporting details."
                1L -> "$eventLabel tomorrow: ${target.title}" to
                    "About 24 hours to go ($displayDate)."
                else -> "$eventLabel in $daysUntil days: ${target.title}" to
                    "Scheduled for $displayDate."
            }
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "suneha_periodic_deadline_reminders"
        private const val DATE_KIND_APPLY_END = "apply_end_date"
        private const val DATE_KIND_EVENT = "event_date"
        private val REMINDER_TIME: LocalTime = LocalTime.of(9, 0)

        private fun noticeTag(noticeId: String): String = "deadline_reminder_$noticeId"

        private fun reminderKey(
            noticeId: String,
            kind: String,
            isoDate: String,
            milestone: String,
        ): String = "$noticeId:$kind:$isoDate:$milestone"

        private fun parseIsoDate(isoDate: String?): LocalDate? {
            if (isoDate.isNullOrBlank()) return null
            return runCatching { LocalDate.parse(isoDate.take(10)) }.getOrNull()
        }

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<DeadlineReminderWorker>(6, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        private val MILESTONES = listOf("7d" to 7L, "3d" to 3L, "1d" to 1L)

        fun scheduleForNotice(
            context: Context,
            target: ReminderTarget,
            replace: Boolean = true,
        ) {
            val workManager = WorkManager.getInstance(context)
            if (replace) {
                workManager.cancelAllWorkByTag(noticeTag(target.noticeId))
            }
            schedulePeriodic(context)

            val now = LocalDateTime.now()
            val trackedDates = listOf(
                DATE_KIND_APPLY_END to target.applyEndDate,
                DATE_KIND_EVENT to target.eventDate,
            )
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP

            for ((kind, iso) in trackedDates) {
                if (iso.isNullOrBlank()) continue
                val targetDate = parseIsoDate(iso) ?: continue
                val cleanIso = iso.take(10)
                for ((milestone, daysBefore) in MILESTONES) {
                    val triggerAt = targetDate.minusDays(daysBefore).atTime(REMINDER_TIME)
                    if (!triggerAt.isAfter(now)) continue
                    val delay = Duration.between(now, triggerAt)
                    val uniqueName = "suneha_dl_${target.noticeId}_${kind}_${cleanIso}_$milestone"
                    val request = OneTimeWorkRequestBuilder<DeadlineReminderWorker>()
                        .setInitialDelay(delay)
                        .addTag(noticeTag(target.noticeId))
                        .build()
                    workManager.enqueueUniqueWork(
                        uniqueName,
                        policy,
                        request,
                    )
                }
            }
        }

        fun cancelForNotice(context: Context, noticeId: String) {
            WorkManager.getInstance(context).cancelAllWorkByTag(noticeTag(noticeId))
        }
    }
}
