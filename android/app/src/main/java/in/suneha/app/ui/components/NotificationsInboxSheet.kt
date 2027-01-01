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
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsInboxSheet(
    visible: Boolean,
    unreadNotices: List<NoticeItem>,
    onDismiss: () -> Unit,
    onClearAll: () -> Unit,
    onOpenNotice: (NoticeItem) -> Unit,
) {
    if (!visible) return

    val colors = SunehaDesign.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val unreadCount = unreadNotices.size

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
                        text = "Notifications",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when (unreadCount) {
                            0 -> "No new notifications"
                            1 -> "1 new notification"
                            else -> "$unreadCount new notifications"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                    )
                }

                if (unreadCount > 0) {
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(role = Role.Button, onClick = onClearAll),
                        shape = RoundedCornerShape(999.dp),
                        color = colors.selectedSoftBg,
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Clear all",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.selectedSoftInk,
                            )
                        }
                    }
                }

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
                if (unreadNotices.isEmpty()) {
                    item(key = "empty_inbox") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = colors.subtle,
                            border = BorderStroke(1.dp, colors.hairline),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 26.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.elevated,
                                    border = BorderStroke(1.dp, colors.hairline),
                                    modifier = Modifier.size(42.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.NotificationsNone,
                                            contentDescription = null,
                                            tint = colors.secondaryInk,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "All caught up",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                )
                                Text(
                                    text = "New notices from your subscribed websites will appear here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryInk,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(unreadNotices, key = { "unread_${it.id}" }) { notice ->
                        InboxNoticeRow(
                            notice = notice,
                            onClick = { onOpenNotice(notice) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxNoticeRow(
    notice: NoticeItem,
    onClick: () -> Unit,
) {
    val colors = SunehaDesign.colors
    val visual = CategoryVisuals.forCategory(notice.category)
    val metaText = deadlineCountdownText(notice.applyEndDate)
        ?: eventCountdownText(notice.eventDate, notice.category)
        ?: formatDisplayDate(notice.issuedDate, short = true)
        ?: visual.shortLabel

    val containerColor = colors.selectedSoftBg.copy(alpha = if (colors.isDark) 0.42f else 0.58f)
    val borderColor = colors.selectedBg.copy(alpha = 0.30f)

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
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(8.dp)
                    .background(colors.selectedBg, CircleShape),
            )
            Spacer(Modifier.width(10.dp))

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
                        backgroundColor = colors.elevated.copy(alpha = 0.8f),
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
