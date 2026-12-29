package `in`.suneha.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.suneha.app.R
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
    onLoadMore: () -> Unit = {},
    onOpenNotice: (NoticeItem) -> Unit,
    contentPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
) {
    val openNotices = remember(uiState.notices) {
        uiState.notices.filter {
            val days = daysUntilDate(it.applyEndDate)
            days != null && days >= 0
        }.sortedBy { it.applyEndDate }
    }

    val nextClosingLabel = remember(openNotices) {
        openNotices.firstOrNull()?.let { soonest ->
            formatDisplayDate(soonest.applyEndDate, short = true)?.let { "Next $it" }
        }
    }

    val trimmedQuery = uiState.searchQuery.trim()
    val isSearchMode = uiState.selectedFilter != "saved" && trimmedQuery.isNotEmpty()

    val savedDisplayList = remember(uiState.savedNotices, uiState.notices, prefs.bookmarkedIds) {
        val freshById = uiState.notices.associateBy { it.id }
        val byId = LinkedHashMap<String, NoticeItem>()
        uiState.savedNotices.forEach { item ->
            if (item.id in prefs.bookmarkedIds) {
                byId[item.id] = freshById[item.id] ?: item
            }
        }
        uiState.notices.forEach { item ->
            if (item.id in prefs.bookmarkedIds && item.id !in byId) {
                byId[item.id] = item
            }
        }
        byId.values.toList()
    }

    val filtered = remember(
        uiState.notices,
        savedDisplayList,
        uiState.searchResults,
        uiState.activeServerQuery,
        uiState.selectedFilter,
        trimmedQuery,
    ) {
        val q = trimmedQuery.lowercase()
        fun matchesQuery(item: NoticeItem): Boolean {
            if (q.isEmpty()) return true
            return item.notificationTitle.lowercase().contains(q) ||
                item.oneLineSummary.lowercase().contains(q) ||
                item.rawTitle.lowercase().contains(q) ||
                (item.advtNumber?.lowercase()?.contains(q) == true) ||
                item.departments.any { it.lowercase().contains(q) } ||
                item.qualifications.any { it.lowercase().contains(q) } ||
                item.cadres.any { it.lowercase().contains(q) }
        }

        val sourceList = when {
            uiState.selectedFilter == "saved" -> savedDisplayList.filter(::matchesQuery)
            q.isNotEmpty() -> {
                val localMatches = (uiState.notices + savedDisplayList)
                    .distinctBy { it.id }
                    .filter(::matchesQuery)
                val serverMatches = if (uiState.activeServerQuery.equals(trimmedQuery, ignoreCase = true)) {
                    uiState.searchResults
                } else {
                    emptyList()
                }
                (serverMatches + localMatches)
                    .distinctBy { it.id }
                    .sortedWith(
                        compareByDescending<NoticeItem> { it.issuedDate ?: it.discoveredAt.take(10) }
                            .thenByDescending { it.discoveredAt },
                    )
            }
            else -> uiState.notices
        }

        sourceList.filter { item ->
            when (uiState.selectedFilter) {
                "all", "saved" -> true
                "advertisement" -> item.category == "advertisement" || item.category == "date_extension"
                "selection" -> item.category in setOf("selection_list", "waiting_list", "result")
                "exam" -> item.category in setOf("exam_update", "admit_card", "answer_key", "dv_notice")
                "open" -> {
                    val d = daysUntilDate(item.applyEndDate)
                    d != null && d >= 0
                }
                else -> true
            }
        }
    }

    // Only reset scroll position for new tag-chip filter taps, not rotations or Back returns.
    var lastHandledTagEvent by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(uiState.tagFilterEventId) {
        if (uiState.tagFilterEventId > lastHandledTagEvent) {
            lastHandledTagEvent = uiState.tagFilterEventId
            if (uiState.notices.isNotEmpty() || !uiState.isLoading) {
                listState.scrollToItem(0)
            }
        }
    }

    val canPaginate = if (isSearchMode) {
        uiState.searchHasMore && !uiState.isSearching && !uiState.isLoadingMoreSearch && uiState.searchError == null
    } else {
        uiState.selectedFilter != "saved" && uiState.hasMore && !uiState.isLoading && !uiState.isRefreshing && !uiState.isLoadingMore
    }
    val isPaginatingNow = if (isSearchMode) uiState.isLoadingMoreSearch else uiState.isLoadingMore
    val loadMoreError = if (isSearchMode) null else uiState.loadMoreError

    val lastVisibleIndex by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    }
    val totalListItems by remember(listState) {
        derivedStateOf { listState.layoutInfo.totalItemsCount }
    }
    val hasScrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val autoLoadAllowed = uiState.selectedFilter == "all" || isSearchMode || hasScrolled

    LaunchedEffect(lastVisibleIndex, totalListItems, canPaginate, loadMoreError, autoLoadAllowed, filtered.size) {
        if (canPaginate && loadMoreError == null && autoLoadAllowed &&
            filtered.isNotEmpty() && totalListItems > 0 && lastVisibleIndex >= totalListItems - 5
        ) {
            onLoadMore()
        }
    }

    val limeAccent = CategoryVisuals.forCategory("advertisement").accent(isDark)
    val violetAccent = CategoryVisuals.forCategory("selection_list").accent(isDark)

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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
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
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Suneha",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                },
                actions = {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClick = onToggleSearch),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (uiState.isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search notices",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClick = onRefresh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh feed",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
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
        // Hold off attaching listState to a tiny loading list so saved scroll position isn't clamped.
        if (uiState.isLoading && uiState.notices.isEmpty() && uiState.selectedFilter != "saved") {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(bottom = contentPadding.calculateBottomPadding()),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = contentPadding.calculateBottomPadding() + 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (uiState.isSearchOpen) {
                    item(key = "search_box") {
                        AnimatedVisibility(visible = uiState.isSearchOpen) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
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
                                    shape = RoundedCornerShape(20.dp),
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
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
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                if (trimmedQuery.isNotEmpty()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    ) {
                                        when {
                                            uiState.selectedFilter == "saved" -> Text(
                                                text = "Filtering saved notices offline",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            uiState.isSearching -> {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(12.dp),
                                                    strokeWidth = 1.8.dp,
                                                )
                                                Text(
                                                    text = "Searching JKSSB archive...",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            uiState.searchError != null -> Text(
                                                text = "Offline — showing ${filtered.size} local match(es)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            uiState.activeServerQuery.equals(trimmedQuery, ignoreCase = true) -> {
                                                val label = if (uiState.selectedFilter == "all" && uiState.searchTotal > filtered.size) {
                                                    "Showing ${filtered.size} of ${uiState.searchTotal} archive matches"
                                                } else {
                                                    "${filtered.size} match(es)"
                                                }
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "quick_tiles") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        QuickStatTile(
                            icon = Icons.Rounded.Bookmark,
                            title = "${prefs.bookmarkedIds.size} Saved",
                            subtitle = null,
                            isActive = uiState.selectedFilter == "saved",
                            accentColor = violetAccent,
                            onClick = {
                                onSelectFilter(if (uiState.selectedFilter == "saved") "all" else "saved")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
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
                                if (isSearchMode && uiState.isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Searching JKSSB archive...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = if (uiState.selectedFilter == "saved" && savedDisplayList.isEmpty()) {
                                            "No saved notices yet"
                                        } else {
                                            "No matching notices"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (uiState.selectedFilter == "saved" && savedDisplayList.isEmpty()) {
                                            "Bookmark any notice to keep it available offline."
                                        } else {
                                            "Try switching filters or pulling down to refresh."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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

                if (isPaginatingNow) {
                    item(key = "load_more_spinner") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Loading older notices...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (!isSearchMode && loadMoreError != null && uiState.hasMore && uiState.selectedFilter != "saved") {
                    item(key = "load_more_retry") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onLoadMore),
                            ) {
                                Text(
                                    text = "Couldn't load more • Tap to retry",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                } else if (!isSearchMode && uiState.selectedFilter != "saved" && uiState.selectedFilter != "all" &&
                    uiState.hasMore && !hasScrolled
                ) {
                    item(key = "load_more_button") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onLoadMore),
                            ) {
                                Text(
                                    text = "Load older notices",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
