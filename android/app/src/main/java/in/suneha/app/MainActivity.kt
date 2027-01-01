package `in`.suneha.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.notifications.NotificationHelper
import `in`.suneha.app.ui.SunehaViewModel
import `in`.suneha.app.ui.filterBySubscribedWebsites
import `in`.suneha.app.ui.resolveVisibleSavedNotices
import `in`.suneha.app.ui.components.FloatingNavDock
import `in`.suneha.app.ui.components.NotificationsInboxSheet
import `in`.suneha.app.ui.components.SunehaDockTab
import `in`.suneha.app.ui.screens.AppIntroScreen
import `in`.suneha.app.ui.screens.DeadlinesScreen
import `in`.suneha.app.ui.screens.DetailScreen
import `in`.suneha.app.ui.screens.HomeScreen
import `in`.suneha.app.ui.screens.PdfViewerScreen
import `in`.suneha.app.ui.screens.SavedScreen
import `in`.suneha.app.ui.screens.SettingsScreen
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.SunehaTheme
import java.io.File

class MainActivity : ComponentActivity() {
    private val pendingNoticeId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingNoticeId.value = extractNoticeId(intent)
        }

        setContent {
            val vm: SunehaViewModel = viewModel()
            val prefs by vm.preferences.collectAsStateWithLifecycle()

            val isDark = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.Transparent.toArgb())
                    } else {
                        SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.Transparent.toArgb())
                    } else {
                        SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
                    },
                )
            }

            SunehaTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
                amoledBlack = prefs.amoledBlack,
            ) {
                SunehaAppShell(
                    vm = vm,
                    isDark = isDark,
                    pendingNoticeId = pendingNoticeId.value,
                    onConsumePendingNoticeId = { pendingNoticeId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractNoticeId(intent)?.let { noticeId ->
            pendingNoticeId.value = noticeId
        }
    }

    private fun extractNoticeId(intent: Intent?): String? =
        intent?.getStringExtra(NotificationHelper.EXTRA_NOTICE_ID)?.trim()?.takeIf { it.isNotEmpty() }
}

private val DockTabSaver = Saver<SunehaDockTab, String>(
    save = { it.name },
    restore = { name -> runCatching { SunehaDockTab.valueOf(name) }.getOrDefault(SunehaDockTab.HOME) },
)

@Composable
private fun SunehaAppShell(
    vm: SunehaViewModel,
    isDark: Boolean,
    pendingNoticeId: String?,
    onConsumePendingNoticeId: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val prefs by vm.preferences.collectAsStateWithLifecycle()
    val preferencesLoaded by vm.preferencesLoaded.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable(stateSaver = DockTabSaver) { mutableStateOf(SunehaDockTab.HOME) }
    var isIntroPreviewOpen by rememberSaveable { mutableStateOf(false) }
    var expandedNoticeId by rememberSaveable { mutableStateOf<String?>(null) }
    var isInboxOpen by rememberSaveable { mutableStateOf(false) }
    var activeNoticeId by rememberSaveable { mutableStateOf<String?>(null) }
    var activePdfTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var activePdfPath by rememberSaveable { mutableStateOf<String?>(null) }
    var activePdfIsScanned by rememberSaveable { mutableStateOf(false) }
    var pdfFallbackPrompt by remember { mutableStateOf<Pair<NoticeItem, String>?>(null) }
    // Hoist above early returns so scroll state survives DetailScreen, tab switches, rotation, and process death.
    val homeListState = rememberLazyListState()

    if (!preferencesLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SunehaDesign.colors.canvas),
        )
        return
    }

    if (!prefs.hasCompletedOnboarding || isIntroPreviewOpen) {
        if (isIntroPreviewOpen) {
            BackHandler { isIntroPreviewOpen = false }
        }
        AppIntroScreen(
            sources = uiState.sources,
            initialUserName = prefs.userName,
            initialMutedSites = prefs.mutedAlertSites,
            knownSites = prefs.knownAlertSites,
            isReplayPreview = isIntroPreviewOpen,
            onComplete = { notificationsEnabled, userName, mutedSites ->
                val effectiveNotifs = if (isIntroPreviewOpen) prefs.notificationsEnabled else notificationsEnabled
                vm.completeOnboarding(
                    notificationsEnabled = effectiveNotifs,
                    userName = userName,
                    mutedSites = mutedSites,
                )
                isIntroPreviewOpen = false
            },
        )
        return
    }

    LaunchedEffect(pendingNoticeId) {
        if (pendingNoticeId != null) {
            activePdfPath = null
            activePdfTitle = null
            activePdfIsScanned = false
            isInboxOpen = false
            activeNoticeId = pendingNoticeId
            vm.ensureNoticeLoaded(pendingNoticeId)
            onConsumePendingNoticeId()
        }
    }

    val openPdfAction: (NoticeItem) -> Unit = { notice ->
        vm.markNoticeRead(notice.id)
        vm.downloadAndOpenPdf(
            notice = notice,
            onReady = { file ->
                pdfFallbackPrompt = null
                activePdfTitle = notice.displayTitle
                activePdfPath = file.absolutePath
                activePdfIsScanned = notice.pdfIsScanned
            },
            onError = { msg ->
                pdfFallbackPrompt = notice to msg
            },
        )
    }

    pdfFallbackPrompt?.let { (failedNotice, errorMsg) ->
        AlertDialog(
            onDismissRequest = { pdfFallbackPrompt = null },
            title = {
                Text(
                    text = if (failedNotice.isRemoved) {
                        "Notice removed from portal"
                    } else {
                        "Couldn't open PDF in app"
                    },
                )
            },
            text = {
                Text(
                    text = "$errorMsg\n\nYou can still open the official ${failedNotice.sourceTag} link in your browser to check directly.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pdfFallbackPrompt = null
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(failedNotice.officialUrl)),
                            )
                        }.onFailure {
                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("Open in Browser")
                }
            },
            dismissButton = {
                TextButton(onClick = { pdfFallbackPrompt = null }) {
                    Text("Close")
                }
            },
        )
    }

    val toggleExpandAction: (NoticeItem) -> Unit = { notice ->
        if (expandedNoticeId == notice.id) {
            expandedNoticeId = null
        } else {
            expandedNoticeId = notice.id
            vm.markNoticeRead(notice.id)
        }
    }

    val toggleBookmarkAction: (NoticeItem) -> Unit = { notice ->
        val wasSaved = notice.id in prefs.bookmarkedIds
        vm.toggleBookmark(notice.id)
        vm.showFloatingToast(if (wasSaved) "Removed from Saved" else "Saved offline")
    }

    val toggleReminderAction: (NoticeItem) -> Unit = { notice ->
        val wasReminded = notice.id in prefs.remindedIds
        vm.toggleDeadlineReminder(notice)
        vm.showFloatingToast(
            if (wasReminded) "Reminder turned off" else "Reminder set · 7d, 3d & 24h",
        )
    }

    val openFullDetailAction: (NoticeItem) -> Unit = { notice ->
        vm.markNoticeRead(notice.id)
        activeNoticeId = notice.id
        vm.refreshNoticeDetailQuietly(notice.id)
    }

    val tagClickAction: (String) -> Unit = { tag ->
        expandedNoticeId = null
        activeNoticeId = null
        currentTab = SunehaDockTab.HOME
        vm.applyTagFilter(tag)
    }

    val openPdfPath = activePdfPath
    val openPdfFile = openPdfPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
    if (openPdfFile != null) {
        BackHandler {
            activePdfPath = null
            activePdfTitle = null
            activePdfIsScanned = false
        }
        PdfViewerScreen(
            title = activePdfTitle ?: "PDF Document",
            pdfFile = openPdfFile,
            onBack = {
                activePdfPath = null
                activePdfTitle = null
                activePdfIsScanned = false
            },
            pdfIsScanned = activePdfIsScanned,
        )
        return
    } else if (openPdfPath != null) {
        LaunchedEffect(openPdfPath) {
            activePdfPath = null
            activePdfTitle = null
            activePdfIsScanned = false
        }
    }

    val openNoticeId = activeNoticeId
    val openNotice = openNoticeId?.let { vm.findNotice(it) }

    LaunchedEffect(openNoticeId, openNotice == null, uiState.isLoading) {
        if (openNoticeId != null && openNotice == null && !uiState.isLoading) {
            vm.ensureNoticeLoaded(openNoticeId)
        }
    }

    if (openNotice != null) {
        BackHandler {
            activeNoticeId = null
            vm.clearDetailError()
        }
        DetailScreen(
            notice = openNotice,
            isDark = isDark,
            isBookmarked = openNotice.id in prefs.bookmarkedIds,
            isReminded = openNotice.id in prefs.remindedIds,
            isPdfCached = openNotice.id in uiState.cachedPdfIds,
            isPdfDownloading = uiState.activePdfLoadingId == openNotice.id,
            onBack = {
                activeNoticeId = null
                vm.clearDetailError()
            },
            onToggleBookmark = { toggleBookmarkAction(openNotice) },
            onToggleReminder = { toggleReminderAction(openNotice) },
            onOpenCachedPdf = { openPdfAction(openNotice) },
            onTagClick = tagClickAction,
        )
        return
    }

    if (openNoticeId != null) {
        BackHandler {
            activeNoticeId = null
            vm.clearDetailError()
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = SunehaDesign.colors.canvas,
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                val error = uiState.detailError
                if (error != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Couldn't open notice",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = {
                                activeNoticeId = null
                                vm.clearDetailError()
                            }) {
                                Text("Back")
                            }
                            Button(onClick = { vm.ensureNoticeLoaded(openNoticeId) }) {
                                Text("Retry")
                            }
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Opening notice…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        return
    }

    // Layered predictive Back handling across inline card bloom, universal search, archive, and tabs
    BackHandler(
        enabled = expandedNoticeId != null ||
            (currentTab == SunehaDockTab.HOME && (uiState.isSearchOpen || uiState.isArchiveOpen)) ||
            currentTab != SunehaDockTab.HOME,
    ) {
        when {
            expandedNoticeId != null -> expandedNoticeId = null
            currentTab == SunehaDockTab.HOME && uiState.isSearchOpen -> vm.toggleSearch()
            currentTab == SunehaDockTab.HOME && uiState.isArchiveOpen -> vm.closeArchive()
            currentTab != SunehaDockTab.HOME -> currentTab = SunehaDockTab.HOME
        }
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomDockPadding = navBarBottom + 76.dp

    val subscribedNotices = remember(uiState.notices, prefs.mutedAlertSites) {
        filterBySubscribedWebsites(uiState.notices, prefs.mutedAlertSites)
    }
    val unreadInboxNotices = remember(
        subscribedNotices,
        prefs.readNoticeIds,
        prefs.inboxBaselineEpochMillis,
        prefs.pendingInboxIds,
        prefs.mutedAlertSites,
    ) {
        prefs.unreadNotices(subscribedNotices)
    }
    val visibleSavedCount = remember(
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
        ).size
    }

    LaunchedEffect(expandedNoticeId, prefs.mutedAlertSites) {
        val currentExpanded = expandedNoticeId ?: return@LaunchedEffect
        if (vm.findNotice(currentExpanded) == null) {
            expandedNoticeId = null
        }
    }

    val openSettingsAction: () -> Unit = {
        expandedNoticeId = null
        if (uiState.isArchiveOpen) vm.closeArchive()
        if (uiState.isSearchOpen) vm.toggleSearch()
        currentTab = SunehaDockTab.SETTINGS
    }

    NotificationsInboxSheet(
        visible = isInboxOpen,
        unreadNotices = unreadInboxNotices,
        onDismiss = { isInboxOpen = false },
        onClearAll = vm::markAllNoticesRead,
        onOpenNotice = { notice ->
            vm.markNoticeRead(notice.id)
            isInboxOpen = false
            activeNoticeId = notice.id
        },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SunehaDesign.colors.canvas),
    ) {
        when (currentTab) {
            SunehaDockTab.HOME -> HomeScreen(
                uiState = uiState,
                prefs = prefs,
                isDark = isDark,
                expandedNoticeId = expandedNoticeId,
                onToggleExpand = toggleExpandAction,
                onSelectFilter = vm::selectFilter,
                onSelectPortal = vm::selectPortal,
                onToggleSearch = vm::toggleSearch,
                onSearchQueryChange = vm::updateSearchQuery,
                onOpenInbox = { isInboxOpen = true },
                onOpenSettings = openSettingsAction,
                onOpenOpenForms = {
                    expandedNoticeId = null
                    vm.openArchive(initialFilter = "open")
                },
                onOpenArchive = {
                    expandedNoticeId = null
                    val nextFilter = if (uiState.selectedFilter == "open") "all" else null
                    vm.openArchive(initialFilter = nextFilter)
                },
                onCloseArchive = {
                    expandedNoticeId = null
                    vm.closeArchive()
                },
                onJumpToDates = {
                    expandedNoticeId = null
                    currentTab = SunehaDockTab.DATES
                },
                onRefresh = { vm.refresh(showRefreshIndicator = true) },
                onLoadMore = vm::loadMoreNotices,
                onOpenPdf = openPdfAction,
                onToggleBookmark = toggleBookmarkAction,
                onToggleReminder = toggleReminderAction,
                onOpenFullDetail = openFullDetailAction,
                onTagClick = tagClickAction,
                bottomDockPadding = bottomDockPadding,
                listState = homeListState,
            )

            SunehaDockTab.DATES -> DeadlinesScreen(
                uiState = uiState,
                prefs = prefs,
                isDark = isDark,
                expandedNoticeId = expandedNoticeId,
                onToggleExpand = toggleExpandAction,
                onToggleSearch = {
                    expandedNoticeId = null
                    currentTab = SunehaDockTab.HOME
                    if (!uiState.isSearchOpen) vm.toggleSearch()
                },
                onOpenInbox = { isInboxOpen = true },
                onOpenSettings = openSettingsAction,
                onOpenPdf = openPdfAction,
                onToggleBookmark = toggleBookmarkAction,
                onToggleReminder = toggleReminderAction,
                onOpenFullDetail = openFullDetailAction,
                onTagClick = tagClickAction,
                bottomDockPadding = bottomDockPadding,
            )

            SunehaDockTab.SAVED -> SavedScreen(
                uiState = uiState,
                prefs = prefs,
                isDark = isDark,
                expandedNoticeId = expandedNoticeId,
                onToggleExpand = toggleExpandAction,
                onOpenInbox = { isInboxOpen = true },
                onOpenSettings = openSettingsAction,
                onOpenPdf = openPdfAction,
                onToggleBookmark = toggleBookmarkAction,
                onToggleReminder = toggleReminderAction,
                onOpenFullDetail = openFullDetailAction,
                onTagClick = tagClickAction,
                bottomDockPadding = bottomDockPadding,
            )

            SunehaDockTab.SETTINGS -> SettingsScreen(
                uiState = uiState,
                prefs = prefs,
                onSetUserName = vm::setUserName,
                onSetThemeMode = vm::setThemeMode,
                onSetDynamicColor = vm::setDynamicColor,
                onSetAmoledBlack = vm::setAmoledBlack,
                onSetNotificationsEnabled = vm::setNotificationsEnabled,
                onToggleAlertSite = vm::toggleAlertSite,
                onReplayIntro = { isIntroPreviewOpen = true },
                onClearCache = {
                    vm.clearPdfCache()
                    vm.showFloatingToast("Cleared saved PDFs")
                },
                onCheckAlphaUpdate = { vm.checkForAlphaUpdate(manual = true) },
                onDownloadAlphaUpdate = vm::downloadAlphaUpdate,
                bottomDockPadding = bottomDockPadding,
            )
        }

        FloatingNavDock(
            selectedTab = currentTab,
            savedCount = visibleSavedCount,
            onSelectTab = { nextTab ->
                if (nextTab != currentTab) {
                    expandedNoticeId = null
                    currentTab = nextTab
                } else if (nextTab == SunehaDockTab.HOME && uiState.isArchiveOpen) {
                    vm.closeArchive()
                }
            },
            hasUpdateAvailable = BuildConfig.ALPHA_UPDATER_ENABLED &&
                uiState.alphaUpdate.availableUpdate != null,
            toastMessage = uiState.toastMessage,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
