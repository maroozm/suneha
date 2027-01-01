package `in`.suneha.app.ui.screens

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.ExpandableNoticeCard
import `in`.suneha.app.ui.components.NoSubscribedWebsitesCard
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.filterBySubscribedWebsites
import `in`.suneha.app.ui.resolveVisibleSavedNotices
import `in`.suneha.app.ui.theme.SunehaDesign
import java.util.Locale

@Composable
fun SavedScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    isDark: Boolean,
    expandedNoticeId: String?,
    onToggleExpand: (NoticeItem) -> Unit,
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
    val focusManager = LocalFocusManager.current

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

    val savedDisplayList = remember(
        uiState.savedNotices,
        uiState.notices,
        uiState.searchResults,
        prefs.bookmarkedIds,
        prefs.mutedAlertSites,
    ) {
        resolveVisibleSavedNotices(
            savedNotices = uiState.savedNotices,
            feedNotices = uiState.notices,
            searchResults = uiState.searchResults,
            bookmarkedIds = prefs.bookmarkedIds,
            mutedSites = prefs.mutedAlertSites,
        )
    }

    var filterQuery by rememberSaveable { mutableStateOf("") }
    var isSearchFocused by remember { mutableStateOf(false) }

    val filteredSaved = remember(savedDisplayList, filterQuery) {
        val q = filterQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            savedDisplayList
        } else {
            savedDisplayList.filter { item ->
                item.notificationTitle.lowercase(Locale.ROOT).contains(q) ||
                    item.displayTitle.lowercase(Locale.ROOT).contains(q) ||
                    item.oneLineSummary.lowercase(Locale.ROOT).contains(q) ||
                    item.rawTitle.lowercase(Locale.ROOT).contains(q) ||
                    item.siteKey.lowercase(Locale.ROOT).contains(q) ||
                    (item.advtNumber?.lowercase(Locale.ROOT)?.contains(q) == true) ||
                    item.departments.any { it.lowercase(Locale.ROOT).contains(q) } ||
                    item.qualifications.any { it.lowercase(Locale.ROOT).contains(q) } ||
                    item.cadres.any { it.lowercase(Locale.ROOT).contains(q) }
            }
        }
    }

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Saved",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.ink,
                )
                if (savedDisplayList.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.selectedSoftBg,
                    ) {
                        Text(
                            text = "${savedDisplayList.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.selectedSoftInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Inbox Bell Button
            Box(modifier = Modifier.size(42.dp)) {
                Surface(
                    shape = CircleShape,
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape)
                        .clickable(onClick = onOpenInbox),
                ) {
                    Box(contentAlignment = Alignment.Center) {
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
                }
                if (unreadCount > 0) {
                    val badgeLabel = if (unreadCount > 9) "9+" else "$unreadCount"
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp)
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = bottomDockPadding + 20.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (allWebsitesUnsubscribed) {
                item(key = "saved_no_websites") {
                    NoSubscribedWebsitesCard(
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                return@LazyColumn
            }

            if (savedDisplayList.isNotEmpty() || filterQuery.isNotEmpty()) {
                item(key = "saved_filter_search") {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.elevated,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSearchFocused) colors.selectedBg else colors.hairline,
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
                                tint = if (isSearchFocused) colors.selectedBg else colors.secondaryInk,
                                modifier = Modifier.size(19.dp),
                            )
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (filterQuery.isEmpty()) {
                                    Text(
                                        text = "Filter saved notices…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.mutedInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = filterQuery,
                                    onValueChange = { filterQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                                    cursorBrush = SolidColor(colors.selectedBg),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { focusManager.clearFocus() },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isSearchFocused = it.isFocused },
                                )
                            }
                            if (filterQuery.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.subtle,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable { filterQuery = "" },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear filter",
                                            tint = colors.secondaryInk,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (savedDisplayList.isEmpty()) {
                item(key = "saved_empty_state") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.selectedSoftBg,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.BookmarkBorder,
                                        contentDescription = null,
                                        tint = colors.selectedSoftInk,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "No saved notices yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            Text(
                                text = "Bookmark any notice to keep its summary and key dates accessible offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryInk,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else if (filteredSaved.isEmpty()) {
                item(key = "saved_no_filter_matches") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No matching saved notices",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.selectedBg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { filterQuery = "" },
                            ) {
                                Text(
                                    text = "Clear filter",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.selectedInk,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                items(
                    items = filteredSaved,
                    key = { "saved_${it.id}" },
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
                    )
                }
            }
        }
    }
}
