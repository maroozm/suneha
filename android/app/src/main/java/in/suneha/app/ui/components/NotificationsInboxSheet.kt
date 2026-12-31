package `in`.suneha.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.stripLeadingSitePrefix
import `in`.suneha.app.data.store.ReminderTarget
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate
import `in`.suneha.app.ui.theme.isFutureOrToday

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsInboxSheet(
    visible: Boolean,
    notices: List<NoticeItem>,
    readNoticeIds: Set<String>,
    reminderTargets: Collection<ReminderTarget>,
    onDismiss: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenNotice: (NoticeItem) -> Unit,
) {
    if (!visible) return

    val colors = SunehaDesign.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val unreadNotices = remember(notices, readNoticeIds) {
        notices.filter { it.id !in readNoticeIds }
    }
    val unreadCount = unreadNotices.size
    val displayedUnread = remember(unreadNotices) { unreadNotices.take(12) }

    val displayedRead = remember(notices, readNoticeIds, displayedUnread.size) {
        val remaining = (12 - displayedUnread.size).coerceAtLeast(0)
        if (remaining == 0) emptyList() else notices.filter { it.id in readNoticeIds }.take(remaining)
    }

    val noticesById = remember(notices) { notices.associateBy { it.id } }
    val activeReminders = remember(reminderTargets) {
        reminderTargets.filter { target ->
            isFutureOrToday(target.applyEndDate) || isFutureOrToday(target.eventDate)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.elevated,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.hairline),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding(),
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "What's New",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when (unreadCount) {
                            0 -> "All caught up"
                            1 -> "1 new notice"
                            else -> "$unreadCount new notices"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                    )
                }

                // Mark all read pill
                Surface(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .then(
                            if (unreadCount > 0) {
                                Modifier.clickable(role = Role.Button, onClick = onMarkAllRead)
                            } else {
                                Modifier
                            },
                        ),
                    shape = RoundedCornerShape(999.dp),
                    color = if (unreadCount > 0) colors.selectedSoftBg else colors.subtle,
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Mark all read",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (unreadCount > 0) colors.selectedSoftInk else colors.mutedInk,
                        )
                    }
                }

                // Close pill
                Surface(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onDismiss),
                    shape = RoundedCornerShape(999.dp),
                    color = colors.subtle,
                    border = BorderStroke(1.dp, colors.hairline),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Close",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.ink,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = colors.hairline)

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (displayedUnread.isEmpty() && activeReminders.isEmpty() && displayedRead.isEmpty()) {
                    item(key = "empty_inbox") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = colors.subtle,
                            border = BorderStroke(1.dp, colors.hairline),
                        ) {
                            Text(
                                text = "No notices loaded yet — pull down on Home to check for new updates.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryInk,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }

                if (displayedUnread.isNotEmpty()) {
                    item(key = "header_unread") {
                        InboxSectionLabel(text = "New arrivals")
                    }
                    items(displayedUnread, key = { "unread_${it.id}" }) { notice ->
                        InboxNoticeRow(
                            notice = notice,
                            isUnread = true,
                            onClick = { onOpenNotice(notice) },
                        )
                    }
                }

                if (activeReminders.isNotEmpty()) {
                    item(key = "header_reminders") {
                        InboxSectionLabel(
                            text = "Active reminders",
                            modifier = Modifier.padding(
                                top = if (displayedUnread.isNotEmpty()) 6.dp else 0.dp,
                            ),
                        )
                    }
                    items(activeReminders, key = { "rem_${it.noticeId}" }) { target ->
                        val matchedNotice = noticesById[target.noticeId]
                        InboxReminderRow(
                            target = target,
                            matchedNotice = matchedNotice,
                            onClick = matchedNotice?.let { { onOpenNotice(it) } },
                        )
                    }
                }

                if (displayedRead.isNotEmpty()) {
                    item(key = "header_recent") {
                        InboxSectionLabel(
                            text = if (displayedUnread.isEmpty()) "Recent arrivals" else "Earlier",
                            modifier = Modifier.padding(
                                top = if (displayedUnread.isNotEmpty() || activeReminders.isNotEmpty()) {
                                    6.dp
                                } else {
                                    0.dp
                                },
                            ),
                        )
                    }
                    items(displayedRead, key = { "read_${it.id}" }) { notice ->
                        InboxNoticeRow(
                            notice = notice,
                            isUnread = false,
                            onClick = { onOpenNotice(notice) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = SunehaDesign.colors.secondaryInk,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun InboxNoticeRow(
    notice: NoticeItem,
    isUnread: Boolean,
    onClick: () -> Unit,
) {
    val colors = SunehaDesign.colors
    val visual = CategoryVisuals.forCategory(notice.category)
    val metaText = deadlineCountdownText(notice.applyEndDate)
        ?: eventCountdownText(notice.eventDate, notice.category)
        ?: formatDisplayDate(notice.issuedDate, short = true)
        ?: visual.shortLabel

    val containerColor = if (isUnread) {
        colors.selectedSoftBg.copy(alpha = if (colors.isDark) 0.42f else 0.58f)
    } else {
        colors.subtle.copy(alpha = if (colors.isDark) 0.6f else 0.5f)
    }
    val borderColor = if (isUnread) {
        colors.selectedBg.copy(alpha = 0.30f)
    } else {
        colors.hairline
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (isUnread) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(8.dp)
                        .background(colors.selectedBg, CircleShape),
                )
                Spacer(Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notice.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SourceBadge(
                        tag = notice.sourceTag,
                        backgroundColor = if (isUnread) colors.elevated.copy(alpha = 0.8f) else colors.elevated,
                        contentColor = colors.secondaryInk,
                    )
                    Text(
                        text = "${visual.shortLabel} · $metaText",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxReminderRow(
    target: ReminderTarget,
    matchedNotice: NoticeItem?,
    onClick: (() -> Unit)?,
) {
    val colors = SunehaDesign.colors
    val countdown = deadlineCountdownText(target.applyEndDate)
        ?: eventCountdownText(target.eventDate, target.category)
        ?: formatDisplayDate(target.applyEndDate ?: target.eventDate, short = true)
        ?: "Scheduled"
    val cleanTitle = matchedNotice?.displayTitle
        ?: stripLeadingSitePrefix(target.title, target.siteKey.ifBlank { "jkssb" })

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(18.dp),
        color = colors.subtle,
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.selectedSoftBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = colors.selectedSoftInk,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cleanTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = countdown,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.secondaryInk,
                    maxLines = 1,
                )
            }
        }
    }
}
