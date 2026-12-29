package `in`.suneha.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.TintedNoticeCard
import `in`.suneha.app.ui.theme.daysUntilDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeadlinesScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    isDark: Boolean,
    onOpenNotice: (NoticeItem) -> Unit,
    contentPadding: PaddingValues,
) {
    val activeDeadlines = remember(uiState.notices) {
        uiState.notices.filter {
            val days = daysUntilDate(it.applyEndDate)
            days != null && days >= 0
        }.sortedBy { it.applyEndDate }
    }

    val examNotices = remember(uiState.notices) {
        val examCategories = setOf("exam_update", "admit_card", "dv_notice", "date_extension")
        uiState.notices
            .filter {
                it.category in examCategories ||
                    (daysUntilDate(it.eventDate)?.let { d -> d >= 0L } == true)
            }
            .withIndex()
            .sortedWith(
                compareBy<IndexedValue<NoticeItem>>(
                    { indexed ->
                        val days = daysUntilDate(indexed.value.eventDate)
                        when {
                            days != null && days >= 0L -> 0
                            days == null -> 1
                            else -> 2
                        }
                    },
                    { indexed ->
                        val days = daysUntilDate(indexed.value.eventDate)
                        if (days != null && days >= 0L) indexed.value.eventDate.orEmpty() else ""
                    },
                    { indexed ->
                        val days = daysUntilDate(indexed.value.eventDate)
                        if (days != null && days < 0L) -(days) else 0L
                    },
                    { indexed -> indexed.index },
                ),
            )
            .map { it.value }
    }

    val topBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val topBarInsets = TopAppBarDefaults.windowInsets
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = "Exam Dates & Deadlines",
                        fontWeight = FontWeight.Bold,
                    )
                },
                windowInsets = topBarInsets,
                colors = TopAppBarDefaults.mediumTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 20.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "subtitle") {
                Text(
                    text = "Sorted chronologically by closing date and upcoming exam or DV date.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item(key = "sec_deadlines") {
                Text(
                    text = "OPEN APPLICATION WINDOWS (${activeDeadlines.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                )
            }

            if (activeDeadlines.isEmpty()) {
                item(key = "no_deadlines") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No active application closing dates right now. Pull to refresh on Home.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(activeDeadlines, key = { "dl_${it.id}" }) { notice ->
                    TintedNoticeCard(
                        notice = notice,
                        isDark = isDark,
                        isBookmarked = notice.id in prefs.bookmarkedIds,
                        isPdfCached = notice.id in uiState.cachedPdfIds,
                        onClick = { onOpenNotice(notice) },
                        onQuickAction = { onOpenNotice(notice) },
                    )
                }
            }

            if (examNotices.isNotEmpty()) {
                item(key = "sec_exams") {
                    Text(
                        text = "EXAM SCHEDULES, EXTENSIONS & DV (${examNotices.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    )
                }
                items(examNotices, key = { "ex_${it.id}" }) { notice ->
                    TintedNoticeCard(
                        notice = notice,
                        isDark = isDark,
                        isBookmarked = notice.id in prefs.bookmarkedIds,
                        isPdfCached = notice.id in uiState.cachedPdfIds,
                        onClick = { onOpenNotice(notice) },
                        onQuickAction = { onOpenNotice(notice) },
                    )
                }
            }
        }
    }
}
