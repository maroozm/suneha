package `in`.suneha.app.notifications

import android.Manifest
import android.app.Notification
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
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_ADVERTISEMENTS = "suneha_advertisements"
    const val CHANNEL_RESULTS = "suneha_results"
    const val CHANNEL_EXAM_UPDATES = "suneha_exam_updates"
    const val CHANNEL_GENERAL = "suneha_general"
    const val DEFAULT_GROUP_KEY = "in.suneha.app.NOTICE_GROUP"
    const val PORTAL_GROUP_PREFIX = "in.suneha.app.SITE_"
    const val EXTRA_NOTICE_ID = "notice_id"
    private const val MAX_NOTICES_PER_PORTAL_BATCH = 8

    private val KNOWN_CHANNELS = setOf(
        CHANNEL_ADVERTISEMENTS,
        CHANNEL_RESULTS,
        CHANNEL_EXAM_UPDATES,
        CHANNEL_GENERAL,
    )

    fun portalGroupKey(siteKey: String?): String {
        val clean = siteKey?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "general"
        return "$PORTAL_GROUP_PREFIX$clean"
    }

    fun portalSummaryId(groupKey: String): Int =
        2000 + (groupKey.hashCode() and 0x7FFF)

    fun resolvePortalLabel(siteKey: String?, groupKey: String? = null): String {
        val fromSite = siteKey?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "GENERAL" }
        if (fromSite != null) return fromSite
        val fromGroup = groupKey
            ?.takeIf { it.startsWith(PORTAL_GROUP_PREFIX) }
            ?.removePrefix(PORTAL_GROUP_PREFIX)
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() && it != "GENERAL" }
        return fromGroup ?: "JKettilah"
    }

    fun formatPushFallbackTitle(siteKey: String?): String {
        val clean = siteKey?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        return if (clean != null) "New $clean Update" else "New Official Update"
    }

    fun formatNoticeNotificationTitle(notice: NoticeItem): String {
        val cleanTitle = notice.displayTitle.ifBlank { notice.notificationTitle.trim() }
        val tag = notice.sourceTag
        return if (tag.isNotBlank() && tag != "NOTICE") "$tag • $cleanTitle" else cleanTitle
    }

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
        siteKey: String = "",
    ) {
        if (!hasNotificationPermission(context)) return

        val resolvedChannel = if (channelId in KNOWN_CHANNELS) channelId else CHANNEL_GENERAL
        val effectiveGroupKey = groupKey
            .takeIf { it.isNotBlank() && it != DEFAULT_GROUP_KEY }
            ?: portalGroupKey(siteKey)
        val pendingIntent = buildContentIntent(context, noticeId)

        val builder = NotificationCompat.Builder(context, resolvedChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setGroup(effectiveGroupKey)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
        if (body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val compatManager = NotificationManagerCompat.from(context)
        if (noticeId.isNotEmpty()) {
            // Matches FCM system-tray (tag = notice_id, id = 0) to deduplicate cleanly
            compatManager.notify(noticeId, 0, builder.build())
        } else {
            compatManager.notify(title.hashCode(), builder.build())
        }

        // Bundle 2+ active alerts from the same portal under a quiet per-portal GroupSummary
        val sysManager = context.getSystemService(NotificationManager::class.java) ?: return
        val activeChildren = sysManager.activeNotifications.count { sbn ->
            sbn.notification.group == effectiveGroupKey &&
                (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
        }
        if (activeChildren >= 2) {
            val portalLabel = resolvePortalLabel(siteKey, effectiveGroupKey)
            val summary = NotificationCompat.Builder(context, resolvedChannel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$portalLabel • $activeChildren new updates")
                .setContentText("Expand to view individual $portalLabel notifications")
                .setGroup(effectiveGroupKey)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setContentIntent(buildContentIntent(context, ""))
                .build()
            compatManager.notify(portalSummaryId(effectiveGroupKey), summary)
        }
    }

    fun showNotices(context: Context, notices: List<NoticeItem>) {
        if (notices.isEmpty() || !hasNotificationPermission(context)) return

        val manager = NotificationManagerCompat.from(context)
        val bySite = notices.groupBy {
            it.siteKey.trim().lowercase(Locale.ROOT).ifEmpty { "general" }
        }

        bySite.forEach { (siteKey, siteNotices) ->
            val groupKey = portalGroupKey(siteKey)
            val displayed = siteNotices.take(MAX_NOTICES_PER_PORTAL_BATCH)
            val hasSummary = displayed.size > 1
            val alertBehavior = if (hasSummary) {
                NotificationCompat.GROUP_ALERT_SUMMARY
            } else {
                NotificationCompat.GROUP_ALERT_ALL
            }

            displayed.forEach { notice ->
                val pendingIntent = buildContentIntent(context, notice.id)
                val title = formatNoticeNotificationTitle(notice)
                val notification = NotificationCompat.Builder(context, channelForCategory(notice.category))
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(notice.oneLineSummary)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(notice.oneLineSummary))
                    .setGroup(groupKey)
                    .setGroupAlertBehavior(alertBehavior)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()

                manager.notify(notice.id, 0, notification)
            }

            if (hasSummary) {
                val portalLabel = resolvePortalLabel(siteKey, groupKey)
                val summaryChannel = channelForCategory(displayed.first().category)
                val summary = NotificationCompat.Builder(context, summaryChannel)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("$portalLabel • ${siteNotices.size} new updates")
                    .setContentText(displayed.joinToString(" • ") { it.displayTitle })
                    .setGroup(groupKey)
                    .setGroupSummary(true)
                    .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                    .setAutoCancel(true)
                    .setContentIntent(buildContentIntent(context, ""))
                    .build()
                manager.notify(portalSummaryId(groupKey), summary)
            }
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
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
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
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(reminderKey.hashCode(), notification)
        return true
    }

    fun cancelNoticeNotification(context: Context, noticeId: String) {
        val cleanId = noticeId.trim()
        if (cleanId.isEmpty()) return

        val compatManager = NotificationManagerCompat.from(context)
        val sysManager = context.getSystemService(NotificationManager::class.java)
        val affectedGroups = sysManager?.activeNotifications
            ?.filter { sbn -> sbn.tag == cleanId }
            ?.mapNotNull { sbn -> sbn.notification.group }
            ?.toSet()
            .orEmpty()

        compatManager.cancel(cleanId, 0)

        if (sysManager != null && affectedGroups.isNotEmpty()) {
            val remaining = sysManager.activeNotifications
            affectedGroups.forEach { groupKey ->
                val remainingChildren = remaining.count { sbn ->
                    sbn.tag != cleanId &&
                        sbn.notification.group == groupKey &&
                        (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
                }
                if (remainingChildren == 0 && groupKey.startsWith(PORTAL_GROUP_PREFIX)) {
                    compatManager.cancel(portalSummaryId(groupKey))
                }
            }
        }
    }

    fun cancelPortalNotifications(context: Context, siteKey: String) {
        val cleanSite = siteKey.trim().lowercase(Locale.ROOT)
        if (cleanSite.isEmpty()) return

        val groupKey = portalGroupKey(cleanSite)
        val compatManager = NotificationManagerCompat.from(context)
        compatManager.cancel(portalSummaryId(groupKey))

        val sysManager = context.getSystemService(NotificationManager::class.java) ?: return
        sysManager.activeNotifications
            .filter { sbn -> sbn.notification.group == groupKey }
            .forEach { sbn -> compatManager.cancel(sbn.tag, sbn.id) }
    }

    fun cancelAllNoticeNotifications(context: Context) {
        val compatManager = NotificationManagerCompat.from(context)
        val sysManager = context.getSystemService(NotificationManager::class.java) ?: return
        sysManager.activeNotifications
            .filter { sbn ->
                val group = sbn.notification.group.orEmpty()
                group.startsWith(PORTAL_GROUP_PREFIX) || group == DEFAULT_GROUP_KEY
            }
            .forEach { sbn -> compatManager.cancel(sbn.tag, sbn.id) }
    }
}
