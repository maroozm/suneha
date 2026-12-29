package `in`.suneha.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.TintedNoticeCard
import `in`.suneha.app.ui.theme.daysUntilDate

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
        uiState.notices.filter {
            it.category in setOf("exam_update", "admit_card", "dv_notice", "date_extension")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 16.dp,
            end = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") {
            Column {
                Text(
                    text = "Exam Dates & Deadlines",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Sorted by soonest closing date so you never miss a window.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "sec_deadlines") {
            Text(
                text = "OPEN APPLICATION WINDOWS (${activeDeadlines.size})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
            )
        }

        if (activeDeadlines.isEmpty()) {
            item(key = "no_deadlines") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No active application closing dates right now. Pull to refresh on Home.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp),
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
                    modifier = Modifier.padding(top = 12.dp, start = 4.dp),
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
