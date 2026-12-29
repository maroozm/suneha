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
    private const val GROUP_KEY = "in.suneha.app.NOTICE_GROUP"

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

    fun showNotices(context: Context, notices: List<NoticeItem>) {
        if (notices.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = NotificationManagerCompat.from(context)
        notices.take(5).forEach { notice ->
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("notice_id", notice.id)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notice.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(context, channelForCategory(notice.category))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(notice.notificationTitle)
                .setContentText(notice.oneLineSummary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notice.oneLineSummary))
                .setGroup(GROUP_KEY)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(notice.id.hashCode(), notification)
        }

        if (notices.size > 1) {
            val summary = NotificationCompat.Builder(context, CHANNEL_ADVERTISEMENTS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${notices.size} new JKSSB updates")
                .setContentText(notices.joinToString(" • ") { it.notificationTitle })
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            manager.notify(1001, summary)
        }
    }
}
