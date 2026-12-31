package `in`.suneha.app.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate
import `in`.suneha.app.ui.theme.isFutureOrToday
import `in`.suneha.app.ui.theme.rememberReducedMotion
import java.util.Locale

private enum class InlineNoticeTab(val label: String) {
    OVERVIEW("Overview"),
    HIGHLIGHTS("Highlights"),
    TAGS("Tags"),
}

@Composable
fun SourceBadge(
    tag: String,
    backgroundColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = backgroundColor,
    ) {
        Text(
            text = tag,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpandableNoticeCard(
    notice: NoticeItem,
    isDark: Boolean,
    isExpanded: Boolean,
    isUnread: Boolean,
    isBookmarked: Boolean,
    isReminded: Boolean,
    isPdfCached: Boolean,
    isPdfDownloading: Boolean,
    onToggleExpand: () -> Unit,
    onOpenPdf: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleReminder: () -> Unit,
    onOpenFullDetail: () -> Unit,
    onTagClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = SunehaDesign.colors
    val reducedMotion = rememberReducedMotion()
    val visual = CategoryVisuals.forCategory(notice.category)

    val headerInteractionSource = remember { MutableInteractionSource() }
    val isHeaderPressed by headerInteractionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isHeaderPressed && !reducedMotion) 0.988f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 120),
        label = "noticeCardScale",
    )

    val cardBg by animateColorAsState(
        targetValue = if (isExpanded) visual.bloomBg(isDark) else colors.elevated,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 240),
        label = "noticeCardBg",
    )
    val cardBorder by animateColorAsState(
        targetValue = if (isExpanded) visual.bloomBorder(isDark) else colors.hairline,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 240),
        label = "noticeCardBorder",
    )
    val squircleBg by animateColorAsState(
        targetValue = if (isExpanded) visual.bloomChipBg(isDark) else visual.badgeBg(isDark),
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 240),
        label = "noticeSquircleBg",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (isExpanded) 24.dp else 20.dp,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 240),
        label = "noticeCardCorner",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 220),
        label = "noticeChevronRotation",
    )

    val reminderPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onToggleReminder()
        } else {
            Toast.makeText(
                context,
                "Notification permission required for reminders",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val countdownPill = remember(notice.applyEndDate, notice.eventDate, notice.category) {
        deadlineCountdownText(notice.applyEndDate)
            ?: eventCountdownText(notice.eventDate, notice.category)
    }

    val collapsedMetricText = remember(
        notice.totalPosts,
        notice.applyEndDate,
        notice.eventDate,
        notice.issuedDate,
        notice.category,
        visual.shortLabel,
    ) {
        val parts = buildList {
            notice.totalPosts?.takeIf { it > 0 }?.let { add("$it Posts") }
            val countdown = deadlineCountdownText(notice.applyEndDate)
                ?: eventCountdownText(notice.eventDate, notice.category)
            if (countdown != null) {
                add(countdown)
            } else {
                formatDisplayDate(notice.issuedDate, short = true)?.let { add(it) }
            }
            if (isEmpty()) {
                add(visual.shortLabel)
            }
        }
        parts.joinToString(" · ")
    }

    val cardShape = RoundedCornerShape(cornerRadius)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
        shape = cardShape,
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Collapsed / Top Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = headerInteractionSource,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onToggleExpand,
                    )
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left 38dp squircle + unread indicator dot
                Box(modifier = Modifier.size(38.dp)) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(squircleBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = visual.icon,
                            contentDescription = visual.label,
                            tint = visual.badgeFg(isDark),
                            modifier = Modifier.size(19.dp),
                        )
                    }

                    if (isUnread && !isExpanded) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .size(9.dp)
                                .background(colors.selectedBg, CircleShape)
                                .border(1.5.dp, colors.elevated, CircleShape),
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                // Center title + metadata
                Column(modifier = Modifier.weight(1f)) {
                    if (isExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${visual.label}${notice.advtNumber?.takeIf { it.isNotBlank() }?.let { " · Advt $it" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = visual.badgeFg(isDark),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (countdownPill != null) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = visual.bloomChipBg(isDark),
                                ) {
                                    Text(
                                        text = countdownPill,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = visual.badgeFg(isDark),
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                    }

                    Text(
                        text = notice.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isExpanded) visual.bloomInk(isDark) else colors.ink,
                        maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(4.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SourceBadge(
                            tag = notice.sourceTag,
                            backgroundColor = if (isExpanded) visual.bloomChipBg(isDark) else colors.subtle,
                            contentColor = if (isExpanded) visual.bloomInk(isDark) else colors.secondaryInk,
                        )
                        Text(
                            text = collapsedMetricText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isExpanded) visual.bloomMutedInk(isDark) else colors.secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isPdfCached && !isExpanded) {
                            Text(
                                text = "· PDF",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.secondaryInk,
                                maxLines = 1,
                            )
                        }
                        if (isBookmarked && !isExpanded) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = "Saved",
                                tint = colors.selectedBg,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Right quiet rotating chevron
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Collapse notice" else "Expand notice",
                    tint = if (isExpanded) visual.bloomMutedInk(isDark) else colors.mutedInk,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }

            // Expanded Inline Drawer
            val drawerEnter = if (reducedMotion) {
                EnterTransition.None
            } else {
                expandVertically(
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = 400f,
                        visibilityThreshold = IntSize.VisibilityThreshold,
                    ),
                ) + fadeIn(animationSpec = tween(durationMillis = 180))
            }
            val drawerExit = if (reducedMotion) {
                ExitTransition.None
            } else {
                shrinkVertically() + fadeOut(animationSpec = tween(durationMillis = 130))
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = drawerEnter,
                exit = drawerExit,
            ) {
                val overviewFacts = remember(notice, isPdfCached, visual.label) {
                    buildOverviewFacts(notice = notice, isPdfCached = isPdfCached, fallbackCategory = visual.label)
                }
                val highlights = remember(notice.highlights) {
                    notice.highlights.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
                }
                val allTags = remember(notice.qualifications, notice.departments, notice.cadres) {
                    (notice.qualifications + notice.departments + notice.cadres)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(8)
                }

                val availableTabs = remember(highlights, allTags) {
                    buildList {
                        add(InlineNoticeTab.OVERVIEW)
                        if (highlights.isNotEmpty()) add(InlineNoticeTab.HIGHLIGHTS)
                        if (allTags.isNotEmpty()) add(InlineNoticeTab.TAGS)
                    }
                }

                var selectedTab by remember(notice.id) { mutableStateOf(InlineNoticeTab.OVERVIEW) }
                val activeTab = if (selectedTab in availableTabs) selectedTab else InlineNoticeTab.OVERVIEW

                val bloomInk = visual.bloomInk(isDark)
                val bloomMutedInk = visual.bloomMutedInk(isDark)
                val bloomChipBg = visual.bloomChipBg(isDark)
                val ctaBg = visual.ctaBg(isDark)
                val ctaFg = visual.ctaFg(isDark)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = visual.bloomBorder(isDark).copy(alpha = 0.65f),
                    )

                    if (notice.oneLineSummary.isNotBlank()) {
                        Text(
                            text = notice.oneLineSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = bloomMutedInk,
                        )
                    }

                    // Inline 3-Pill Switcher (omitted when only Overview has data)
                    if (availableTabs.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(bloomChipBg.copy(alpha = 0.65f))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            availableTabs.forEach { tab ->
                                val isTabSelected = tab == activeTab
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .clickable(role = Role.Tab) { selectedTab = tab },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (isTabSelected) ctaBg else Color.Transparent,
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isTabSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isTabSelected) ctaFg else bloomInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active Tab Body
                    when (activeTab) {
                        InlineNoticeTab.OVERVIEW -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                overviewFacts.chunked(2).forEach { rowPair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        rowPair.forEach { (label, value) ->
                                            Surface(
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp),
                                                color = bloomChipBg,
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(
                                                        horizontal = 11.dp,
                                                        vertical = 8.dp,
                                                    ),
                                                ) {
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = bloomMutedInk,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Spacer(Modifier.height(1.dp))
                                                    Text(
                                                        text = value,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = bloomInk,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        InlineNoticeTab.HIGHLIGHTS -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                highlights.forEach { bullet ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 6.dp)
                                                .size(5.dp)
                                                .background(visual.badgeFg(isDark), CircleShape),
                                        )
                                        Text(
                                            text = bullet,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = bloomInk,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }

                        InlineNoticeTab.TAGS -> {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                allTags.forEach { tag ->
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { onTagClick(tag) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = bloomChipBg,
                                    ) {
                                        Text(
                                            text = tag,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = bloomInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 5.dp,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Concentric Action Strip (14dp corner radius inside 24dp card; min 44dp height)
                    val hasFastPdf = isPdfCached || !notice.cachedPdfUrl.isNullOrBlank()
                    val showReminderAction = isReminded ||
                        isFutureOrToday(notice.applyEndDate) ||
                        isFutureOrToday(notice.eventDate)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = {
                                if (hasFastPdf) {
                                    onOpenPdf()
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(notice.officialUrl)),
                                        )
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "Could not open browser",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isPdfDownloading,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ctaBg,
                                contentColor = ctaFg,
                                disabledContainerColor = ctaBg.copy(alpha = 0.72f),
                                disabledContentColor = ctaFg.copy(alpha = 0.85f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                        ) {
                            if (isPdfDownloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ctaFg,
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = "Opening…",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Icon(
                                    imageVector = if (hasFastPdf) {
                                        Icons.Rounded.PictureAsPdf
                                    } else {
                                        Icons.AutoMirrored.Rounded.OpenInNew
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isPdfCached || !notice.cachedPdfUrl.isNullOrBlank()) {
                                        "Read PDF"
                                    } else {
                                        "Official ${notice.sourceTag} PDF"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // 1. Bookmark (Save)
                        ConcentricSquareIconButton(
                            icon = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isBookmarked) "Remove bookmark" else "Save notice",
                            backgroundColor = if (isBookmarked) colors.selectedBg else bloomChipBg,
                            contentColor = if (isBookmarked) colors.selectedInk else bloomInk,
                            onClick = onToggleBookmark,
                        )

                        // 2. Reminder (Remind)
                        if (showReminderAction) {
                            ConcentricSquareIconButton(
                                icon = if (isReminded) {
                                    Icons.Rounded.NotificationsActive
                                } else {
                                    Icons.Rounded.NotificationsNone
                                },
                                contentDescription = if (isReminded) "Cancel reminder" else "Set deadline reminder",
                                backgroundColor = if (isReminded) colors.selectedBg else bloomChipBg,
                                contentColor = if (isReminded) colors.selectedInk else bloomInk,
                                onClick = {
                                    if (!isReminded &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        reminderPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        onToggleReminder()
                                    }
                                },
                            )
                        }

                        // 3. Share
                        ConcentricSquareIconButton(
                            icon = Icons.Rounded.Share,
                            contentDescription = "Share notice",
                            backgroundColor = bloomChipBg,
                            contentColor = bloomInk,
                            onClick = {
                                val shareText = buildString {
                                    appendLine(notice.displayTitle)
                                    if (notice.oneLineSummary.isNotBlank()) {
                                        appendLine(notice.oneLineSummary)
                                    }
                                    appendLine()
                                    append("Official (${notice.sourceTag}): ${notice.officialUrl}")
                                    notice.cachedPdfUrl?.takeIf { it.isNotBlank() }?.let { cachedUrl ->
                                        appendLine()
                                        append("Fast PDF mirror: $cachedUrl")
                                    }
                                }
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, notice.displayTitle)
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share notice"))
                                }
                            },
                        )

                        // 4. Full View
                        ConcentricSquareIconButton(
                            icon = Icons.Rounded.OpenInFull,
                            contentDescription = "Full details",
                            backgroundColor = bloomChipBg,
                            contentColor = bloomInk,
                            onClick = onOpenFullDetail,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConcentricSquareIconButton(
    icon: ImageVector,
    contentDescription: String,
    backgroundColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = backgroundColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

private fun buildOverviewFacts(
    notice: NoticeItem,
    isPdfCached: Boolean,
    fallbackCategory: String,
): List<Pair<String, String>> {
    val facts = mutableListOf<Pair<String, String>>()

    notice.totalPosts?.takeIf { it > 0 }?.let { posts ->
        facts.add("Posts" to "$posts")
    }

    if (!notice.applyEndDate.isNullOrBlank()) {
        formatDisplayDate(notice.applyEndDate, short = true)?.let { formatted ->
            facts.add("Closes" to formatted)
        }
    } else if (!notice.applyStartDate.isNullOrBlank()) {
        formatDisplayDate(notice.applyStartDate, short = true)?.let { formatted ->
            facts.add("Opens" to formatted)
        }
    }

    if (!notice.eventDate.isNullOrBlank() && notice.eventDate != notice.applyEndDate) {
        val eventLabel = when (notice.category) {
            "dv_notice" -> "DV"
            "exam_update", "admit_card" -> "Exam"
            else -> "Event"
        }
        formatDisplayDate(notice.eventDate, short = true)?.let { formatted ->
            facts.add(eventLabel to formatted)
        }
    }

    notice.feeSummary?.takeIf { it.isNotBlank() }?.let { fee ->
        facts.add("Fee" to fee)
    }

    formatDisplayDate(notice.issuedDate, short = true)?.let { issued ->
        facts.add("Issued" to issued)
    }

    val pdfFact = buildList {
        notice.pdfPageCount?.takeIf { it > 0 }?.let { add("$it pp") }
        notice.pdfSizeBytes?.takeIf { it > 0L }?.let { bytes ->
            val kb = bytes / 1024L
            if (kb >= 1024L) {
                add(String.format(Locale.US, "%.1f MB", kb / 1024f))
            } else if (kb > 0L) {
                add("$kb KB")
            }
        }
    }.joinToString(" · ").ifEmpty {
        when {
            isPdfCached -> "Saved offline"
            !notice.cachedPdfUrl.isNullOrBlank() -> "Fast mirror"
            else -> ""
        }
    }
    if (pdfFact.isNotEmpty()) {
        facts.add("PDF" to pdfFact)
    }

    if (facts.isEmpty()) {
        facts.add("Type" to fallbackCategory)
        facts.add("Portal" to notice.sourceTag)
    }

    return facts.take(4)
}
