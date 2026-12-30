package `in`.suneha.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate

@Composable
fun HeaderActionCapsule(
    isSearchActive: Boolean,
    unreadCount: Int,
    onToggleSearch: () -> Unit,
    onOpenInbox: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = colors.elevated,
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Left search / close circle button
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (isSearchActive) colors.selectedBg else Color.Transparent)
                    .clickable(role = Role.Button, onClick = onToggleSearch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isSearchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (isSearchActive) "Close search" else "Search notices",
                    tint = if (isSearchActive) colors.selectedInk else colors.ink,
                    modifier = Modifier.size(19.dp),
                )
            }

            // Right notifications inbox bell + unread badge pill
            Box(modifier = Modifier.size(38.dp)) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOpenInbox),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (unreadCount > 0) {
                            Icons.Rounded.Notifications
                        } else {
                            Icons.Rounded.NotificationsNone
                        },
                        contentDescription = if (unreadCount > 0) {
                            "What's New ($unreadCount unread)"
                        } else {
                            "What's New"
                        },
                        tint = colors.ink,
                        modifier = Modifier.size(19.dp),
                    )
                }

                if (unreadCount > 0) {
                    val badgeLabel = if (unreadCount > 9) "9+" else "$unreadCount"
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .background(colors.selectedBg, RoundedCornerShape(999.dp))
                            .border(1.5.dp, colors.elevated, RoundedCornerShape(999.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.selectedInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickStatTile(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    isActive: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    val container = if (isActive) {
        colors.selectedSoftBg
    } else {
        colors.elevated
    }
    val border = if (isActive) {
        BorderStroke(1.25.dp, colors.selectedBg.copy(alpha = 0.6f))
    } else {
        BorderStroke(1.dp, colors.hairline)
    }

    Surface(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = container,
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isActive) accentColor else colors.ink,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isActive) colors.selectedSoftInk else colors.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

data class FilterOption(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val count: Int? = null,
)

@Composable
fun FilterPillRow(
    options: List<FilterOption>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(options, key = { it.id }) { opt ->
            val selected = opt.id == selectedId
            Surface(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Tab) { onSelect(opt.id) },
                shape = CircleShape,
                color = if (selected) colors.selectedBg else colors.elevated,
                border = if (selected) null else BorderStroke(1.dp, colors.hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    opt.icon?.let { iconVector ->
                        Icon(
                            imageVector = iconVector,
                            contentDescription = null,
                            tint = if (selected) colors.selectedInk else colors.secondaryInk,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = opt.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.selectedInk else colors.ink,
                        maxLines = 1,
                    )
                    opt.count?.takeIf { it > 0 }?.let { count ->
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) {
                                colors.selectedInk.copy(alpha = 0.85f)
                            } else {
                                colors.mutedInk
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TintedNoticeCard(
    notice: NoticeItem,
    isDark: Boolean,
    isBookmarked: Boolean,
    isPdfCached: Boolean,
    onClick: () -> Unit,
    onQuickAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    val visual = CategoryVisuals.forCategory(notice.category)

    val subtitleParts = buildList {
        notice.totalPosts?.takeIf { it > 0 }?.let { add("$it Posts") }
        val countdown = deadlineCountdownText(notice.applyEndDate)
            ?: eventCountdownText(notice.eventDate, notice.category)
        if (countdown != null) {
            add(countdown)
        } else {
            formatDisplayDate(notice.issuedDate, short = true)?.let { add(it) }
        }
        if (isEmpty()) add(visual.shortLabel)
    }
    val metricLine = subtitleParts.joinToString(" · ")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = colors.elevated,
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(visual.badgeBg(isDark)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = visual.label,
                    tint = visual.badgeFg(isDark),
                    modifier = Modifier.size(19.dp),
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notice.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SourceBadge(
                        tag = notice.sourceTag,
                        backgroundColor = colors.subtle,
                        contentColor = colors.secondaryInk,
                    )
                    Text(
                        text = metricLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPdfCached) {
                        Text(
                            text = "· PDF",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryInk,
                            maxLines = 1,
                        )
                    }
                    if (isBookmarked) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmark,
                            contentDescription = "Bookmarked",
                            tint = colors.selectedBg,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.subtle)
                    .clickable(role = Role.Button, onClick = onQuickAction),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Open notice",
                    tint = colors.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
