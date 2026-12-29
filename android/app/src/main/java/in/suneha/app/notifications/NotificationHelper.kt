package `in`.suneha.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import `in`.suneha.app.MainActivity
import `in`.suneha.app.R
import `in`.suneha.app.data.model.NoticeItem

object NotificationHelper {
    const val CHANNEL_ADVERTISEMENTS = "suneha_advertisements"
    const val CHANNEL_RESULTS = "suneha_results"
    const val CHANNEL_EXAM_UPDATES = "suneha_exam_updates"
    const val CHANNEL_GENERAL = "suneha_general"
    const val DEFAULT_GROUP_KEY = "in.suneha.app.NOTICE_GROUP"
    const val EXTRA_NOTICE_ID = "notice_id"

    private val KNOWN_CHANNELS = setOf(
        CHANNEL_ADVERTISEMENTS,
        CHANNEL_RESULTS,
        CHANNEL_EXAM_UPDATES,
        CHANNEL_GENERAL,
    )

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_ADVERTISEMENTS,
                "Advertisements & Deadlines",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "New recruitment advertisements and application deadline extensions"
            },
            NotificationChannel(
                CHANNEL_RESULTS,
                "Selection Lists & Results",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Provisional/final selection lists, waiting lists, and results"
            },
            NotificationChannel(
                CHANNEL_EXAM_UPDATES,
                "Exam Dates & Admit Cards",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Exam schedules, postponements, admit cards, DV notices, and answer keys"
            },
            NotificationChannel(
                CHANNEL_GENERAL,
                "General Notices & Syllabi",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Syllabi, calendars, and general updates"
            },
        )
        manager.createNotificationChannels(channels)
    }

    fun channelForCategory(category: String): String = when (category) {
        "advertisement", "date_extension" -> CHANNEL_ADVERTISEMENTS
        "selection_list", "waiting_list", "result" -> CHANNEL_RESULTS
        "exam_update", "admit_card", "answer_key", "dv_notice" -> CHANNEL_EXAM_UPDATES
        else -> CHANNEL_GENERAL
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun buildContentIntent(context: Context, noticeId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (noticeId.isNotEmpty()) {
                putExtra(EXTRA_NOTICE_ID, noticeId)
            }
        }
        val requestCode = if (noticeId.isNotEmpty()) noticeId.hashCode() else 0
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun showPushNotification(
        context: Context,
        noticeId: String,
        title: String,
        body: String,
        channelId: String,
        groupKey: String = DEFAULT_GROUP_KEY,
    ) {
        if (!hasNotificationPermission(context)) return

        val resolvedChannel = if (channelId in KNOWN_CHANNELS) channelId else CHANNEL_GENERAL
        val pendingIntent = buildContentIntent(context, noticeId)

        val builder = NotificationCompat.Builder(context, resolvedChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setGroup(groupKey)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
        if (body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val manager = NotificationManagerCompat.from(context)
        if (noticeId.isNotEmpty()) {
            // Matches FCM system-tray (tag = notice_id, id = 0) to deduplicate cleanly
            manager.notify(noticeId, 0, builder.build())
        } else {
            manager.notify(title.hashCode(), builder.build())
        }
    }

    fun showNotices(context: Context, notices: List<NoticeItem>) {
        if (notices.isEmpty() || !hasNotificationPermission(context)) return

        val manager = NotificationManagerCompat.from(context)
        notices.take(5).forEach { notice ->
            val pendingIntent = buildContentIntent(context, notice.id)
            val notification = NotificationCompat.Builder(context, channelForCategory(notice.category))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(notice.notificationTitle)
                .setContentText(notice.oneLineSummary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notice.oneLineSummary))
                .setGroup(DEFAULT_GROUP_KEY)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(notice.id, 0, notification)
        }

        if (notices.size > 1) {
            val summary = NotificationCompat.Builder(context, CHANNEL_ADVERTISEMENTS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${notices.size} new JKSSB updates")
                .setContentText(notices.joinToString(" • ") { it.notificationTitle })
                .setGroup(DEFAULT_GROUP_KEY)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            manager.notify(1001, summary)
        }
    }

    fun showDeadlineReminder(
        context: Context,
        reminderKey: String,
        noticeId: String,
        title: String,
        body: String,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTICE_ID, noticeId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            reminderKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ADVERTISEMENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(reminderKey.hashCode(), notification)
        return true
    }
}
