package `in`.suneha.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.suneha.app.R
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.ExpandableNoticeCard
import `in`.suneha.app.ui.components.HeaderActionCapsule
import `in`.suneha.app.ui.components.NoSubscribedWebsitesCard
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.components.SkeletonNoticeRows
import `in`.suneha.app.ui.components.SourceBadge
import `in`.suneha.app.ui.filterBySubscribedWebsites
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.daysUntilDate
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate
import `in`.suneha.app.ui.theme.isFutureOrToday
import java.util.Locale

private val DASHBOARD_SEGMENTS = listOf(
    "all" to "All",
    "advertisement" to "Advt",
    "selection" to "Results",
    "exam" to "Exams",
)

private val ARCHIVE_SEGMENTS = listOf(
    "all" to "All",
    "advertisement" to "Advt",
    "selection" to "Selection",
    "exam" to "Exams",
)

private fun matchesCategorySegment(item: NoticeItem, segmentId: String): Boolean = when (segmentId) {
    "all" -> true
    "advertisement" -> item.category == "advertisement" || item.category == "date_extension"
    "selection" -> item.category in setOf("selection_list", "waiting_list", "result")
    "exam" -> item.category in setOf("exam_update", "admit_card", "answer_key", "dv_notice")
    "open" -> {
        val d = daysUntilDate(item.applyEndDate)
        d != null && d >= 0L
    }
    else -> true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    isDark: Boolean,
    expandedNoticeId: String?,
    onToggleExpand: (NoticeItem) -> Unit,
    onSelectFilter: (String) -> Unit,
    onSelectPortal: (String?) -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenOpenForms: () -> Unit,
    onOpenArchive: () -> Unit,
    onCloseArchive: () -> Unit,
    onJumpToDates: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPdf: (NoticeItem) -> Unit,
    onToggleBookmark: (NoticeItem) -> Unit,
    onToggleReminder: (NoticeItem) -> Unit,
    onOpenFullDetail: (NoticeItem) -> Unit,
    onTagClick: (String) -> Unit,
    bottomDockPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
) {
    val colors = SunehaDesign.colors
    val focusManager = LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }

    val availablePortals = remember(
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
        )
            .map { it.siteKey }
            .filter { prefs.isSiteSubscribed(it) }
    }
    val allWebsitesUnsubscribed = availablePortals.isEmpty()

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

    val activePortal = uiState.selectedPortal
        ?.trim()
        ?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() && prefs.isSiteSubscribed(it) }

    val portalFilteredNotices = remember(subscribedNotices, activePortal) {
        if (activePortal == null) {
            subscribedNotices
        } else {
            subscribedNotices.filter { it.siteKey.trim().lowercase(Locale.ROOT) == activePortal }
        }
    }

    val openNotices = remember(portalFilteredNotices) {
        portalFilteredNotices.filter {
            val days = daysUntilDate(it.applyEndDate)
            days != null && days >= 0L
        }.sortedBy { it.applyEndDate }
    }

    val soonestOpen = openNotices.firstOrNull()
    val totalOpenPosts = remember(openNotices) {
        openNotices.sumOf { it.totalPosts ?: 0 }
    }

    val upcomingExamNotices = remember(portalFilteredNotices) {
        portalFilteredNotices.filter {
            val days = daysUntilDate(it.eventDate)
            days != null && days >= 0L
        }.sortedBy { it.eventDate }
    }

    val nextExam = remember(upcomingExamNotices, portalFilteredNotices) {
        upcomingExamNotices.firstOrNull()
            ?: portalFilteredNotices.firstOrNull {
                it.category in setOf("exam_update", "admit_card", "dv_notice")
            }
    }

    val actionRequiredItems = remember(openNotices, upcomingExamNotices) {
        (openNotices + upcomingExamNotices)
            .distinctBy { it.id }
            .sortedBy { item ->
                val dlDays = daysUntilDate(item.applyEndDate)?.takeIf { it >= 0L }
                val evDays = daysUntilDate(item.eventDate)?.takeIf { it >= 0L }
                minOf(dlDays ?: Long.MAX_VALUE, evDays ?: Long.MAX_VALUE)
            }
    }

    val isOpenFormsView = uiState.isArchiveOpen && uiState.selectedFilter == "open"
    val activeSegment = if (uiState.selectedFilter in setOf("all", "advertisement", "selection", "exam")) {
        uiState.selectedFilter
    } else {
        "all"
    }

    val dashboardLatestNotices = remember(portalFilteredNotices, activeSegment) {
        portalFilteredNotices
            .filter { matchesCategorySegment(it, activeSegment) }
            .take(8)
    }

    val inArchiveOrSearch = uiState.isArchiveOpen || uiState.isSearchOpen
    val trimmedQuery = uiState.searchQuery.trim()
    val isSearchMode = trimmedQuery.isNotEmpty()
    val showArchiveOrSearchResults = uiState.isArchiveOpen || isSearchMode

    val archiveOrSearchList = remember(
        subscribedNotices,
        uiState.savedNotices,
        uiState.searchResults,
        uiState.activeServerQuery,
        uiState.isArchiveOpen,
        isOpenFormsView,
        activePortal,
        activeSegment,
        trimmedQuery,
        prefs.mutedAlertSites,
        allWebsitesUnsubscribed,
    ) {
        if (allWebsitesUnsubscribed) return@remember emptyList()

        val q = trimmedQuery.lowercase(Locale.ROOT)
        fun matchesQuery(item: NoticeItem): Boolean {
            if (q.isEmpty()) return true
            return item.notificationTitle.lowercase(Locale.ROOT).contains(q) ||
                item.displayTitle.lowercase(Locale.ROOT).contains(q) ||
                item.oneLineSummary.lowercase(Locale.ROOT).contains(q) ||
                item.rawTitle.lowercase(Locale.ROOT).contains(q) ||
                item.siteKey.lowercase(Locale.ROOT).contains(q) ||
                (item.advtNumber?.lowercase(Locale.ROOT)?.contains(q) == true) ||
                item.departments.any { it.lowercase(Locale.ROOT).contains(q) } ||
                item.qualifications.any { it.lowercase(Locale.ROOT).contains(q) } ||
                item.cadres.any { it.lowercase(Locale.ROOT).contains(q) }
        }

        val subscribedSaved = filterBySubscribedWebsites(uiState.savedNotices, prefs.mutedAlertSites)
        val baseList = if (q.isNotEmpty()) {
            val localMatches = (subscribedNotices + subscribedSaved)
                .distinctBy { it.id }
                .filter(::matchesQuery)
            val serverMatches = if (uiState.activeServerQuery.equals(trimmedQuery, ignoreCase = true)) {
                filterBySubscribedWebsites(uiState.searchResults, prefs.mutedAlertSites)
            } else {
                emptyList()
            }
            (serverMatches + localMatches)
                .distinctBy { it.id }
                .sortedWith(
                    compareByDescending<NoticeItem> { it.issuedDate ?: it.discoveredAt.take(10) }
                        .thenByDescending { it.discoveredAt },
                )
        } else {
            subscribedNotices
        }

        val filteredList = baseList.filter { item ->
            val siteOk = prefs.isSiteSubscribed(item.siteKey)
            val portalOk = activePortal == null || item.siteKey.trim().lowercase(Locale.ROOT) == activePortal
            val categoryOk = when {
                isOpenFormsView -> matchesCategorySegment(item, "open")
                uiState.isArchiveOpen -> matchesCategorySegment(item, activeSegment)
                else -> true
            }
            siteOk && portalOk && categoryOk
        }

        if (isOpenFormsView) {
            filteredList.sortedBy { it.applyEndDate ?: "9999-99-99" }
        } else {
            filteredList
        }
    }

    val archiveListState = rememberLazyListState()
    val activeListState = if (showArchiveOrSearchResults) archiveListState else listState

    var prevArchiveOpen by rememberSaveable { mutableStateOf(uiState.isArchiveOpen) }
    LaunchedEffect(uiState.isArchiveOpen) {
        if (uiState.isArchiveOpen && !prevArchiveOpen) {
            archiveListState.scrollToItem(0)
        }
        prevArchiveOpen = uiState.isArchiveOpen
    }

    var prevSearchOpen by remember { mutableStateOf(uiState.isSearchOpen) }
    LaunchedEffect(uiState.isSearchOpen) {
        if (uiState.isSearchOpen && !prevSearchOpen && !uiState.isArchiveOpen) {
            runCatching { searchFocusRequester.requestFocus() }
        }
        prevSearchOpen = uiState.isSearchOpen
    }

    var lastHandledTagEvent by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(uiState.tagFilterEventId) {
        if (uiState.tagFilterEventId > lastHandledTagEvent) {
            lastHandledTagEvent = uiState.tagFilterEventId
            if (uiState.notices.isNotEmpty() || !uiState.isLoading) {
                listState.scrollToItem(0)
            }
        }
    }

    val canPaginate = showArchiveOrSearchResults && !isOpenFormsView && if (isSearchMode) {
        uiState.searchHasMore && !uiState.isSearching && !uiState.isLoadingMoreSearch && uiState.searchError == null
    } else {
        uiState.hasMore && !uiState.isLoading && !uiState.isRefreshing && !uiState.isLoadingMore
    }
    val isPaginatingNow = showArchiveOrSearchResults && if (isSearchMode) {
        uiState.isLoadingMoreSearch
    } else {
        uiState.isLoadingMore
    }
    val loadMoreError = if (isSearchMode) null else uiState.loadMoreError

    val lastVisibleIndex by remember(activeListState) {
        derivedStateOf { activeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    }
    val totalListItems by remember(activeListState) {
        derivedStateOf { activeListState.layoutInfo.totalItemsCount }
    }

    LaunchedEffect(
        showArchiveOrSearchResults,
        lastVisibleIndex,
        totalListItems,
        canPaginate,
        loadMoreError,
        archiveOrSearchList.size,
    ) {
        if (showArchiveOrSearchResults &&
            canPaginate &&
            loadMoreError == null &&
            archiveOrSearchList.isNotEmpty() &&
            totalListItems > 0 &&
            lastVisibleIndex >= totalListItems - 5
        ) {
            onLoadMore()
        }
    }

    val topBarInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
    val horizontalInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val archiveTotal = if (allWebsitesUnsubscribed) 0 else maxOf(uiState.totalNotices, subscribedNotices.size)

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                if (uiState.isArchiveOpen) {
                    Surface(
                        shape = CircleShape,
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onCloseArchive),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Close archive",
                                tint = colors.ink,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (isOpenFormsView) "Open Forms" else "Archive",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink,
                        maxLines = 1,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_background),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(1.42f),
                        )
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                            contentDescription = "JKettilah icon",
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(1.42f),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = "JKettilah",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                            maxLines = 1,
                        )
                        if (prefs.userName.isNotBlank()) {
                            Text(
                                text = "Hi, ${prefs.userName}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            HeaderActionCapsule(
                isSearchActive = uiState.isSearchOpen,
                unreadCount = unreadCount,
                onToggleSearch = onToggleSearch,
                onOpenInbox = onOpenInbox,
            )
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = activeListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 4.dp,
                    bottom = bottomDockPadding + 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Universal Search & Archive Header Controls
                if (inArchiveOrSearch) {
                    item(key = "search_and_portals") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PillSearchBar(
                                value = uiState.searchQuery,
                                onValueChange = onSearchQueryChange,
                                placeholder = "Search notices, posts, advt, qualification…",
                                focusRequester = searchFocusRequester,
                                onSearchAction = { focusManager.clearFocus() },
                            )

                            // Portal filter chips (only shown when 2+ websites are subscribed)
                            if (availablePortals.size > 1) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val allBoardsSelected = activePortal == null
                                    PortalFilterChip(
                                        label = "All Boards",
                                        selected = allBoardsSelected,
                                        onClick = { onSelectPortal(null) },
                                    )
                                    availablePortals.forEach { portalKey ->
                                        val isSelected = activePortal == portalKey
                                        PortalFilterChip(
                                            label = portalKey.uppercase(Locale.ROOT),
                                            selected = isSelected,
                                            onClick = {
                                                onSelectPortal(if (isSelected) null else portalKey)
                                            },
                                        )
                                    }
                                }
                            }

                            if (uiState.isArchiveOpen && !isOpenFormsView) {
                                FourColumnSegmentSwitcher(
                                    segments = ARCHIVE_SEGMENTS,
                                    selectedId = activeSegment,
                                    onSelect = onSelectFilter,
                                )
                            } else if (isOpenFormsView) {
                                Text(
                                    text = "${archiveOrSearchList.size} active recruitment window(s) · sorted by closing date",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.secondaryInk,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }

                            if (isSearchMode) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                ) {
                                    when {
                                        uiState.isSearching -> {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.8.dp,
                                                color = colors.selectedBg,
                                            )
                                            Text(
                                                text = "Searching archive…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                            )
                                        }
                                        uiState.searchError != null -> Text(
                                            text = "Offline — showing ${archiveOrSearchList.size} local match(es)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.secondaryInk,
                                        )
                                        uiState.activeServerQuery.equals(trimmedQuery, ignoreCase = true) -> {
                                            val label = if (!uiState.isArchiveOpen && activePortal == null &&
                                                uiState.searchTotal > archiveOrSearchList.size
                                            ) {
                                                "Showing ${archiveOrSearchList.size} of ${uiState.searchTotal} archive matches"
                                            } else {
                                                "${archiveOrSearchList.size} match(es)"
                                            }
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.errorMessage != null) {
                    item(key = "error_banner") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                text = "Offline mode: ${uiState.errorMessage}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            )
                        }
                    }
                }

                if (allWebsitesUnsubscribed) {
                    item(key = "no_subscribed_websites") {
                        NoSubscribedWebsitesCard(
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                } else if (!showArchiveOrSearchResults) {
                    // CURATED HOME DASHBOARD MODE
                    if (uiState.isLoading && subscribedNotices.isEmpty()) {
                        item(key = "cold_skeleton") {
                            SkeletonNoticeRows(
                                count = 5,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    } else {
                        if (availablePortals.size > 1) {
                            item(key = "dashboard_portals") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PortalFilterChip(
                                        label = "All Boards",
                                        selected = activePortal == null,
                                        onClick = { onSelectPortal(null) },
                                    )
                                    availablePortals.forEach { portalKey ->
                                        val isSelected = activePortal == portalKey
                                        PortalFilterChip(
                                            label = portalKey.uppercase(Locale.ROOT),
                                            selected = isSelected,
                                            onClick = {
                                                onSelectPortal(if (isSelected) null else portalKey)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // 1) 2-Up Bento Row
                        item(key = "bento_row") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(IntrinsicSize.Min),
                            ) {
                                // Left Bento: Open forms (opens dedicated Open Forms list sorted by closing date)
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = colors.bentoWashA,
                                    border = BorderStroke(1.dp, colors.hairline.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .heightIn(min = 108.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .clickable(onClick = onOpenOpenForms),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Open forms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                                maxLines = 1,
                                            )
                                            val closesShort = formatDisplayDate(soonestOpen?.applyEndDate, short = true)
                                            if (closesShort != null) {
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = colors.elevated,
                                                ) {
                                                    Text(
                                                        text = "Closes $closesShort",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.ink,
                                                        maxLines = 1,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(Modifier.height(10.dp))

                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${openNotices.size} Active",
                                                style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.ink,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = if (totalOpenPosts > 0) {
                                                    "$totalOpenPosts posts open"
                                                } else {
                                                    "Tap to view windows"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                // Right Bento: Next schedule
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = colors.bentoWashB,
                                    border = BorderStroke(1.dp, colors.hairline.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .heightIn(min = 108.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .clickable(onClick = onJumpToDates),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Next schedule",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                                maxLines = 1,
                                            )
                                            if (nextExam != null) {
                                                val examVis = CategoryVisuals.forCategory(nextExam.category)
                                                SourceBadge(
                                                    tag = nextExam.sourceTag,
                                                    backgroundColor = examVis.badgeBg(isDark),
                                                    contentColor = examVis.badgeFg(isDark),
                                                )
                                            }
                                        }

                                        Spacer(Modifier.height(8.dp))

                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = formatDisplayDate(nextExam?.eventDate, short = true) ?: "Timetable",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.ink,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = nextExam?.displayTitle ?: "View upcoming exam & DV dates",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.secondaryInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = colors.selectedBg,
                                            ) {
                                                Text(
                                                    text = "Dates →",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.selectedInk,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2) Grouped "Action required" Tinted Card
                        if (actionRequiredItems.isNotEmpty()) {
                            item(key = "action_required_group") {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = colors.groupedCardBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Action required",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.groupedCardInk,
                                        )

                                        actionRequiredItems.take(3).forEach { item ->
                                            val itemVisual = CategoryVisuals.forCategory(item.category)
                                            val countdown = when {
                                                isFutureOrToday(item.applyEndDate) ->
                                                    deadlineCountdownText(item.applyEndDate)
                                                isFutureOrToday(item.eventDate) ->
                                                    eventCountdownText(item.eventDate, item.category)
                                                else -> null
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(15.dp),
                                                color = colors.elevated,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(15.dp))
                                                    .clickable { onOpenFullDetail(item) },
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 11.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    SourceBadge(
                                                        tag = item.sourceTag,
                                                        backgroundColor = itemVisual.badgeBg(isDark),
                                                        contentColor = itemVisual.badgeFg(isDark),
                                                    )
                                                    Text(
                                                        text = item.displayTitle,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.ink,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    if (countdown != null) {
                                                        Text(
                                                            text = countdown,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = colors.selectedBg,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3) "Latest notices" Bounded Section Header + 4-Column Switcher
                        item(key = "latest_section_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Latest notices",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = "Full archive ($archiveTotal) ›",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.selectedBg,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(onClick = onOpenArchive)
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }

                                FourColumnSegmentSwitcher(
                                    segments = DASHBOARD_SEGMENTS,
                                    selectedId = activeSegment,
                                    onSelect = onSelectFilter,
                                )
                            }
                        }

                        if (dashboardLatestNotices.isEmpty()) {
                            item(key = "dashboard_empty_segment") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = colors.elevated,
                                    border = BorderStroke(1.dp, colors.hairline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "No recent notices in this category",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = "Open the full archive to search older notices.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryInk,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(
                                items = dashboardLatestNotices,
                                key = { "dash_${it.id}" },
                            ) { notice ->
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
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }

                        // Footer button to open Full Archive
                        item(key = "browse_full_archive_footer") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.elevated,
                                border = BorderStroke(1.dp, colors.hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(onClick = onOpenArchive),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Browse all $archiveTotal historical notices →",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // ARCHIVE & UNIVERSAL SEARCH RESULTS MODE
                    if (uiState.isLoading && subscribedNotices.isEmpty()) {
                        item(key = "archive_skeleton") {
                            SkeletonNoticeRows(
                                count = 5,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    } else if (archiveOrSearchList.isEmpty()) {
                        item(key = "archive_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (isSearchMode && uiState.isSearching) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(24.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.selectedBg,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "Searching archive…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryInk,
                                        )
                                    } else {
                                        Text(
                                            text = "No matching notices",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.ink,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "Try switching portal or category filters, or clear your search.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryInk,
                                            textAlign = TextAlign.Center,
                                        )
                                        if (!isSearchMode && uiState.hasMore && !uiState.isLoadingMore) {
                                            Spacer(Modifier.height(12.dp))
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = colors.selectedBg,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable(onClick = onLoadMore),
                                            ) {
                                                Text(
                                                    text = "Load older notices",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.selectedInk,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = archiveOrSearchList,
                            key = { "arch_${it.id}" },
                        ) { notice ->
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
                                    color = colors.selectedBg,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Loading older notices…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryInk,
                                )
                            }
                        }
                    } else if (!isSearchMode && loadMoreError != null && uiState.hasMore) {
                        item(key = "load_more_retry") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.elevated,
                                    border = BorderStroke(1.dp, colors.hairline),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(onClick = onLoadMore),
                                ) {
                                    Text(
                                        text = "Couldn't load more • Tap to retry",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.secondaryInk,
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
}

@Composable
private fun PillSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onSearchAction: () -> Unit,
) {
    val colors = SunehaDesign.colors
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colors.elevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (isFocused) colors.selectedBg else colors.hairline,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (isFocused) colors.selectedBg else colors.secondaryInk,
                modifier = Modifier.size(19.dp),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.selectedBg),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
                )
            }
            if (value.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = colors.subtle,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = colors.secondaryInk,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colors.selectedBg else colors.elevated,
        border = if (selected) null else BorderStroke(1.dp, colors.hairline),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colors.selectedInk else colors.secondaryInk,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun FourColumnSegmentSwitcher(
    segments: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colors.elevated,
        border = BorderStroke(1.dp, colors.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            segments.forEach { (id, label) ->
                val selected = selectedId == id
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) colors.selectedBg else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelect(id) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.selectedInk else colors.secondaryInk,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}
