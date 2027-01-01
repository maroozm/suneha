package `in`.suneha.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.ExpandableNoticeCard
import `in`.suneha.app.ui.components.HeaderActionCapsule
import `in`.suneha.app.ui.components.NoSubscribedWebsitesCard
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.filterBySubscribedWebsites
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.daysUntilDate
import `in`.suneha.app.ui.theme.formatDisplayDate
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val fullMonthYearFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val shortMonthFmt = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val shortMonthYearFmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

@Composable
fun DeadlinesScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    isDark: Boolean,
    expandedNoticeId: String?,
    onToggleExpand: (NoticeItem) -> Unit,
    onToggleSearch: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPdf: (NoticeItem) -> Unit,
    onToggleBookmark: (NoticeItem) -> Unit,
    onToggleReminder: (NoticeItem) -> Unit,
    onOpenFullDetail: (NoticeItem) -> Unit,
    onTagClick: (String) -> Unit,
    bottomDockPadding: Dp,
) {
    val colors = SunehaDesign.colors

    val allWebsitesUnsubscribed = remember(
        uiState.sources,
        uiState.notices,
        prefs.knownAlertSites,
        prefs.mutedAlertSites,
    ) {
        PortalCatalog.resolvePortals(
            sources = uiState.sources,
            extraSiteKeys = uiState.notices.map { it.siteKey } +
                prefs.knownAlertSites +
                prefs.mutedAlertSites,
        ).none { prefs.isSiteSubscribed(it.siteKey) }
    }

    val subscribedNotices = remember(uiState.notices, prefs.mutedAlertSites) {
        filterBySubscribedWebsites(uiState.notices, prefs.mutedAlertSites)
    }

    val unreadCount = remember(
        subscribedNotices,
        prefs.readNoticeIds,
        prefs.inboxBaselineEpochMillis,
        prefs.pendingInboxIds,
        prefs.mutedAlertSites,
    ) {
        prefs.unreadNotices(subscribedNotices).size
    }

    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedIsoDate by rememberSaveable { mutableStateOf<String?>(null) }

    val today = remember { LocalDate.now() }
    val baseMonday = remember(today) { today.with(DayOfWeek.MONDAY) }
    val weekStart = remember(baseMonday, weekOffset) { baseMonday.plusWeeks(weekOffset.toLong()) }
    val weekDays = remember(weekStart) { (0L..6L).map { weekStart.plusDays(it) } }

    val monthYearLabel = remember(weekDays) {
        val first = weekDays.first()
        val last = weekDays.last()
        when {
            first.month == last.month && first.year == last.year -> first.format(fullMonthYearFmt)
            first.year == last.year -> "${first.format(shortMonthFmt)} – ${last.format(shortMonthYearFmt)}"
            else -> "${first.format(shortMonthYearFmt)} – ${last.format(shortMonthYearFmt)}"
        }
    }

    val noticesByDeadlineDate = remember(subscribedNotices) {
        subscribedNotices
            .mapNotNull { notice ->
                val iso = notice.applyEndDate?.take(10)?.takeIf {
                    runCatching { LocalDate.parse(it) }.isSuccess
                }
                if (iso != null) iso to notice else null
            }
            .groupBy({ it.first }, { it.second })
    }

    val noticesByExamDate = remember(subscribedNotices) {
        subscribedNotices
            .mapNotNull { notice ->
                val iso = notice.eventDate?.take(10)?.takeIf {
                    runCatching { LocalDate.parse(it) }.isSuccess
                }
                if (iso != null) iso to notice else null
            }
            .groupBy({ it.first }, { it.second })
    }

    val upcomingTimetable = remember(subscribedNotices, today) {
        val examCategories = setOf("exam_update", "admit_card", "dv_notice", "date_extension")
        subscribedNotices
            .filter { notice ->
                val dlDays = daysUntilDate(notice.applyEndDate, today)
                val evDays = daysUntilDate(notice.eventDate, today)
                val hasUpcomingDeadline = dlDays != null && dlDays >= 0L
                val hasUpcomingEvent = evDays != null && evDays >= 0L
                val isRecentExamNotice = notice.category in examCategories && (evDays == null || evDays >= -21L)
                hasUpcomingDeadline || hasUpcomingEvent || isRecentExamNotice
            }
            .withIndex()
            .sortedWith(
                compareBy<IndexedValue<NoticeItem>>(
                    { (_, item) ->
                        val dlDays = daysUntilDate(item.applyEndDate, today)?.takeIf { it >= 0L }
                        val evDays = daysUntilDate(item.eventDate, today)?.takeIf { it >= 0L }
                        when {
                            dlDays != null || evDays != null -> 0
                            daysUntilDate(item.eventDate, today) == null -> 1
                            else -> 2
                        }
                    },
                    { (_, item) ->
                        val dlDays = daysUntilDate(item.applyEndDate, today)?.takeIf { it >= 0L }
                        val evDays = daysUntilDate(item.eventDate, today)?.takeIf { it >= 0L }
                        minOf(dlDays ?: Long.MAX_VALUE, evDays ?: Long.MAX_VALUE)
                    },
                    { (idx, _) -> idx },
                ),
            )
            .map { it.value }
    }

    val timetableItems = remember(selectedIsoDate, noticesByDeadlineDate, noticesByExamDate, upcomingTimetable) {
        val targetIso = selectedIsoDate
        if (targetIso != null) {
            (noticesByDeadlineDate[targetIso].orEmpty() + noticesByExamDate[targetIso].orEmpty())
                .distinctBy { it.id }
        } else {
            upcomingTimetable
        }
    }

    val swipeThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    var accumulatedDrag by remember { mutableFloatStateOf(0f) }
    var dragTriggered by remember { mutableStateOf(false) }

    val topBarInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
    val horizontalInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .windowInsetsPadding(horizontalInsets),
    ) {
        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(topBarInsets)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Schedule",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
            )

            HeaderActionCapsule(
                isSearchActive = false,
                unreadCount = unreadCount,
                onToggleSearch = onToggleSearch,
                onOpenInbox = onOpenInbox,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = bottomDockPadding + 20.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (allWebsitesUnsubscribed) {
                item(key = "no_subscribed_websites_dates") {
                    NoSubscribedWebsitesCard(
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                return@LazyColumn
            }

            // Paged Multi-Week 7-Day Calendar Card
            item(key = "weekly_calendar_card") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Header Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = monthYearLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                    maxLines = 1,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LegendDotLabel(
                                        dotColor = colors.deadlineDot,
                                        label = "Deadline",
                                    )
                                    LegendDotLabel(
                                        dotColor = colors.examDot,
                                        label = "Exam / DV",
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val isAllActive = selectedIsoDate == null && weekOffset == 0
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isAllActive) colors.selectedBg else colors.subtle,
                                    border = if (isAllActive) null else BorderStroke(1.dp, colors.hairline),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            selectedIsoDate = null
                                            weekOffset = 0
                                        },
                                ) {
                                    Text(
                                        text = "All",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isAllActive) colors.selectedInk else colors.ink,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }

                                WeekArrowButton(
                                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "Previous week",
                                    onClick = { weekOffset -= 1 },
                                )
                                WeekArrowButton(
                                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Next week",
                                    onClick = { weekOffset += 1 },
                                )
                            }
                        }

                        // 7-Day Mon-Sun Capsules with horizontal swipe support
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(swipeThresholdPx) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            accumulatedDrag = 0f
                                            dragTriggered = false
                                        },
                                        onDragEnd = {
                                            accumulatedDrag = 0f
                                            dragTriggered = false
                                        },
                                        onDragCancel = {
                                            accumulatedDrag = 0f
                                            dragTriggered = false
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            if (!dragTriggered) {
                                                accumulatedDrag += dragAmount
                                                if (accumulatedDrag <= -swipeThresholdPx) {
                                                    weekOffset += 1
                                                    dragTriggered = true
                                                    change.consume()
                                                } else if (accumulatedDrag >= swipeThresholdPx) {
                                                    weekOffset -= 1
                                                    dragTriggered = true
                                                    change.consume()
                                                }
                                            }
                                        },
                                    )
                                },
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            weekDays.forEach { day ->
                                val iso = day.toString()
                                val isSelected = selectedIsoDate == iso
                                val isToday = day == today
                                val hasDeadline = noticesByDeadlineDate.containsKey(iso)
                                val hasExam = noticesByExamDate.containsKey(iso)

                                val capsuleBg = when {
                                    isSelected -> colors.selectedBg
                                    hasDeadline && !hasExam -> colors.deadlineTint
                                    hasExam && !hasDeadline -> colors.examTint
                                    hasDeadline && hasExam -> colors.subtle
                                    else -> colors.canvas
                                }
                                val capsuleBorder = if (!isSelected && isToday) {
                                    BorderStroke(1.dp, colors.selectedBg)
                                } else {
                                    null
                                }

                                val weekdayShort = day.dayOfWeek
                                    .getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                                    .take(3)
                                val dayTwoDigit = String.format(Locale.ENGLISH, "%02d", day.dayOfMonth)

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = capsuleBg,
                                    border = capsuleBorder,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            selectedIsoDate = if (isSelected) null else iso
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 9.dp, horizontal = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = weekdayShort,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isSelected) {
                                                colors.selectedInk.copy(alpha = 0.85f)
                                            } else {
                                                colors.secondaryInk
                                            },
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = dayTwoDigit,
                                            fontSize = 14.5.sp,
                                            lineHeight = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSelected) colors.selectedInk else colors.ink,
                                            maxLines = 1,
                                        )
                                        Box(
                                            modifier = Modifier.height(7.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (hasDeadline || hasExam) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    if (hasDeadline) {
                                                        val dlDot = if (isSelected) {
                                                            Color(0xFFFFD28A)
                                                        } else {
                                                            colors.deadlineDot
                                                        }
                                                        Box(
                                                            modifier = Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(dlDot)
                                                                .then(
                                                                    if (isSelected) {
                                                                        Modifier.border(
                                                                            0.75.dp,
                                                                            colors.selectedInk.copy(alpha = 0.35f),
                                                                            CircleShape,
                                                                        )
                                                                    } else {
                                                                        Modifier
                                                                    },
                                                                ),
                                                        )
                                                    }
                                                    if (hasExam) {
                                                        val exDot = if (isSelected) {
                                                            Color(0xFFB8DCFF)
                                                        } else {
                                                            colors.examDot
                                                        }
                                                        Box(
                                                            modifier = Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(exDot)
                                                                .then(
                                                                    if (isSelected) {
                                                                        Modifier.border(
                                                                            0.75.dp,
                                                                            colors.selectedInk.copy(alpha = 0.35f),
                                                                            CircleShape,
                                                                        )
                                                                    } else {
                                                                        Modifier
                                                                    },
                                                                ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Timetable Section Header (sentence-case)
            item(key = "timetable_header") {
                val sectionTitle = if (selectedIsoDate != null) {
                    "Events on ${formatDisplayDate(selectedIsoDate) ?: selectedIsoDate}"
                } else {
                    "Upcoming deadlines & exams"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = sectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.subtle,
                        border = BorderStroke(1.dp, colors.hairline),
                    ) {
                        Text(
                            text = "${timetableItems.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.secondaryInk,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (timetableItems.isEmpty()) {
                item(key = "timetable_empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (selectedIsoDate != null) {
                                    "No deadlines or exams on this day"
                                } else {
                                    "No upcoming deadlines or exam schedules right now"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = if (selectedIsoDate != null) {
                                    "Tap another highlighted day or view the full upcoming list."
                                } else {
                                    "Pull down to refresh on Home for the latest updates."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryInk,
                                textAlign = TextAlign.Center,
                            )
                            if (selectedIsoDate != null) {
                                Spacer(Modifier.height(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.selectedBg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { selectedIsoDate = null },
                                ) {
                                    Text(
                                        text = "Show all upcoming",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.selectedInk,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                items(
                    items = timetableItems,
                    key = { "tt_${it.id}" },
                ) { notice ->
                    val closesShort = formatDisplayDate(notice.applyEndDate, short = true)
                    val eventShort = formatDisplayDate(notice.eventDate, short = true)

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (closesShort != null || eventShort != null) {
                            Row(
                                modifier = Modifier.padding(start = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (closesShort != null) {
                                    SemanticDateBadge(
                                        label = "Closes $closesShort",
                                        backgroundColor = colors.deadlineTint,
                                        dotColor = colors.deadlineDot,
                                    )
                                }
                                if (eventShort != null) {
                                    val prefix = if (notice.category == "dv_notice") "DV" else "Exam"
                                    SemanticDateBadge(
                                        label = "$prefix $eventShort",
                                        backgroundColor = colors.examTint,
                                        dotColor = colors.examDot,
                                    )
                                }
                            }
                        }

                        ExpandableNoticeCard(
                            notice = notice,
                            isDark = isDark,
                            isExpanded = expandedNoticeId == notice.id,
                            isUnread = prefs.isNoticeUnread(notice),
                            isBookmarked = notice.id in prefs.bookmarkedIds,
                            isReminded = notice.id in prefs.remindedIds,
                            isPdfCached = notice.id in uiState.cachedPdfIds,
                            isPdfDownloading = uiState.activePdfLoadingId == notice.id,
                            onToggleExpand = { onToggleExpand(notice) },
                            onOpenPdf = { onOpenPdf(notice) },
                            onToggleBookmark = { onToggleBookmark(notice) },
                            onToggleReminder = { onToggleReminder(notice) },
                            onOpenFullDetail = { onOpenFullDetail(notice) },
                            onTagClick = onTagClick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDotLabel(
    dotColor: Color,
    label: String,
) {
    val colors = SunehaDesign.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.secondaryInk,
        )
    }
}

@Composable
private fun WeekArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = SunehaDesign.colors
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = colors.subtle,
            border = BorderStroke(1.dp, colors.hairline),
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = colors.ink,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SemanticDateBadge(
    label: String,
    backgroundColor: Color,
    dotColor: Color,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
            )
        }
    }
}
