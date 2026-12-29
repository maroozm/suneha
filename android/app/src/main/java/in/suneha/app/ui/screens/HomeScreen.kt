package `in`.suneha.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import `in`.suneha.app.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.FilterOption
import `in`.suneha.app.ui.components.FilterPillRow
import `in`.suneha.app.ui.components.QuickStatTile
import `in`.suneha.app.ui.components.TintedNoticeCard
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.daysUntilDate
import `in`.suneha.app.ui.theme.formatDisplayDate

private val HOME_FILTERS = listOf(
    FilterOption("all", "All", Icons.Rounded.GridView),
    FilterOption("advertisement", "Advertisements", Icons.Rounded.Campaign),
    FilterOption("selection", "Selection Lists", Icons.AutoMirrored.Rounded.FactCheck),
    FilterOption("exam", "Exam Dates", Icons.AutoMirrored.Rounded.EventNote),
    FilterOption("open", "Open Now", Icons.Rounded.Schedule),
    FilterOption("saved", "Saved", Icons.Rounded.Bookmark),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    isDark: Boolean,
    onSelectFilter: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenNotice: (NoticeItem) -> Unit,
    contentPadding: PaddingValues,
) {
    val openNotices = remember(uiState.notices) {
        uiState.notices.filter {
            val days = daysUntilDate(it.applyEndDate)
            days != null && days >= 0
        }.sortedBy { it.applyEndDate }
    }

    val nextClosingLabel = remember(openNotices) {
        val soonest = openNotices.firstOrNull()
        if (soonest != null) {
            "Next ${formatDisplayDate(soonest.applyEndDate, short = true)}"
        } else {
            "JKSSB Live"
        }
    }

    val filtered = remember(
        uiState.notices,
        uiState.selectedFilter,
        uiState.searchQuery,
        prefs.bookmarkedIds,
    ) {
        val q = uiState.searchQuery.trim().lowercase()
        uiState.notices.filter { item ->
            val matchesFilter = when (uiState.selectedFilter) {
                "all" -> true
                "advertisement" -> item.category == "advertisement" || item.category == "date_extension"
                "selection" -> item.category in setOf("selection_list", "waiting_list", "result")
                "exam" -> item.category in setOf("exam_update", "admit_card", "answer_key", "dv_notice")
                "open" -> {
                    val d = daysUntilDate(item.applyEndDate)
                    d != null && d >= 0
                }
                "saved" -> item.id in prefs.bookmarkedIds
                else -> true
            }
            if (!matchesFilter) return@filter false
            if (q.isEmpty()) return@filter true

            item.notificationTitle.lowercase().contains(q) ||
                item.oneLineSummary.lowercase().contains(q) ||
                item.rawTitle.lowercase().contains(q) ||
                (item.advtNumber?.lowercase()?.contains(q) == true) ||
                item.departments.any { it.lowercase().contains(q) } ||
                item.qualifications.any { it.lowercase().contains(q) }
        }
    }

    val limeAccent = CategoryVisuals.forCategory("advertisement").accent(isDark)
    val violetAccent = CategoryVisuals.forCategory("selection_list").accent(isDark)

    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = contentPadding.calculateTopPadding() + 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xFF02010E),
                                        Color(0xFF101186),
                                        Color(0xFF2232FA),
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = "Suneha Kangri icon",
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Suneha",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "JKSSB • ${uiState.notices.size} updates cached",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClick = onToggleSearch),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (uiState.isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search notices",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClick = onRefresh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh feed",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            item(key = "search_box") {
                AnimatedVisibility(visible = uiState.isSearchOpen) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        placeholder = {
                            Text(
                                "Search posts, advt no., qualification...",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    )
                }
            }

            item(key = "quick_tiles") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickStatTile(
                        icon = Icons.Rounded.Schedule,
                        title = "${openNotices.size} Open Now",
                        subtitle = nextClosingLabel,
                        isActive = uiState.selectedFilter == "open",
                        accentColor = limeAccent,
                        onClick = {
                            onSelectFilter(if (uiState.selectedFilter == "open") "all" else "open")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    QuickStatTile(
                        icon = Icons.Rounded.Bookmark,
                        title = "${prefs.bookmarkedIds.size} Saved",
                        subtitle = "${uiState.cacheStats.pdfCount} PDFs offline",
                        isActive = uiState.selectedFilter == "saved",
                        accentColor = violetAccent,
                        onClick = {
                            onSelectFilter(if (uiState.selectedFilter == "saved") "all" else "saved")
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item(key = "filter_pills") {
                FilterPillRow(
                    options = HOME_FILTERS,
                    selectedId = uiState.selectedFilter,
                    onSelect = onSelectFilter,
                )
            }

            if (uiState.errorMessage != null) {
                item(key = "error_banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = "Offline mode: ${uiState.errorMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }

            if (uiState.isLoading && uiState.notices.isEmpty()) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (filtered.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "No matching notices",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Try switching filters or pulling down to refresh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { notice ->
                    TintedNoticeCard(
                        notice = notice,
                        isDark = isDark,
                        isBookmarked = notice.id in prefs.bookmarkedIds,
                        isPdfCached = notice.id in uiState.cachedPdfIds,
                        onClick = { onOpenNotice(notice) },
                        onQuickAction = { onOpenNotice(notice) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}
