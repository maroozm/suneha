package `in`.suneha.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.notifications.NotificationHelper
import `in`.suneha.app.ui.SunehaViewModel
import `in`.suneha.app.ui.screens.DeadlinesScreen
import `in`.suneha.app.ui.screens.DetailScreen
import `in`.suneha.app.ui.screens.HomeScreen
import `in`.suneha.app.ui.screens.PdfViewerScreen
import `in`.suneha.app.ui.screens.SettingsScreen
import `in`.suneha.app.ui.theme.SunehaTheme
import java.io.File

class MainActivity : ComponentActivity() {
    private val pendingNoticeId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingNoticeId.value = extractNoticeId(intent)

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

private enum class TopTab(val label: String) {
    HOME("Home"),
    DATES("Dates"),
    SETTINGS("Settings"),
}

private data class ActivePdf(
    val title: String,
    val file: File,
    val isScanned: Boolean = false,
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

    var currentTab by remember { mutableStateOf(TopTab.HOME) }
    var activeNoticeId by remember { mutableStateOf<String?>(null) }
    var activePdf by remember { mutableStateOf<ActivePdf?>(null) }

    LaunchedEffect(pendingNoticeId) {
        if (pendingNoticeId != null) {
            activePdf = null
            activeNoticeId = pendingNoticeId
            vm.ensureNoticeLoaded(pendingNoticeId)
            onConsumePendingNoticeId()
        }
    }

    val openPdf = activePdf
    if (openPdf != null) {
        BackHandler { activePdf = null }
        PdfViewerScreen(
            title = openPdf.title,
            pdfFile = openPdf.file,
            onBack = { activePdf = null },
            pdfIsScanned = openPdf.isScanned,
        )
        return
    }

    val openNotice = activeNoticeId?.let { vm.findNotice(it) }
    if (openNotice != null) {
        BackHandler {
            activeNoticeId = null
            vm.clearDeepLinkError()
        }
        DetailScreen(
            notice = openNotice,
            isDark = isDark,
            isBookmarked = openNotice.id in prefs.bookmarkedIds,
            isPdfCached = openNotice.id in uiState.cachedPdfIds,
            isPdfDownloading = uiState.activePdfLoadingId == openNotice.id,
            onBack = {
                activeNoticeId = null
                vm.clearDeepLinkError()
            },
            onToggleBookmark = { vm.toggleBookmark(openNotice.id) },
            onOpenCachedPdf = {
                vm.downloadAndOpenPdf(
                    notice = openNotice,
                    onReady = { file ->
                        activePdf = ActivePdf(
                            title = openNotice.notificationTitle,
                            file = file,
                            isScanned = openNotice.pdfIsScanned,
                        )
                    },
                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
                )
            },
        )
        return
    }

    val loadingNoticeId = activeNoticeId
    if (loadingNoticeId != null) {
        BackHandler {
            activeNoticeId = null
            vm.clearDeepLinkError()
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                val error = uiState.deepLinkError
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
                                vm.clearDeepLinkError()
                            }) {
                                Text("Back")
                            }
                            Button(onClick = { vm.ensureNoticeLoaded(loadingNoticeId) }) {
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                NavigationBarItem(
                    selected = currentTab == TopTab.HOME,
                    onClick = { currentTab = TopTab.HOME },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = "Home", modifier = Modifier.size(22.dp)) },
                    label = { Text(TopTab.HOME.label, style = MaterialTheme.typography.labelMedium) },
                )
                NavigationBarItem(
                    selected = currentTab == TopTab.DATES,
                    onClick = { currentTab = TopTab.DATES },
                    icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = "Dates", modifier = Modifier.size(22.dp)) },
                    label = { Text(TopTab.DATES.label, style = MaterialTheme.typography.labelMedium) },
                )
                NavigationBarItem(
                    selected = currentTab == TopTab.SETTINGS,
                    onClick = { currentTab = TopTab.SETTINGS },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings", modifier = Modifier.size(22.dp)) },
                    label = { Text(TopTab.SETTINGS.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
        },
    ) { contentPadding ->
        when (currentTab) {
            TopTab.HOME -> HomeScreen(
                uiState = uiState,
                prefs = prefs,
                isDark = isDark,
                onSelectFilter = vm::selectFilter,
                onToggleSearch = vm::toggleSearch,
                onSearchQueryChange = vm::updateSearchQuery,
                onRefresh = { vm.refresh(showRefreshIndicator = true) },
                onOpenNotice = { activeNoticeId = it.id },
                contentPadding = contentPadding,
            )
            TopTab.DATES -> DeadlinesScreen(
                uiState = uiState,
                prefs = prefs,
                isDark = isDark,
                onOpenNotice = { activeNoticeId = it.id },
                contentPadding = contentPadding,
            )
            TopTab.SETTINGS -> SettingsScreen(
                uiState = uiState,
                prefs = prefs,
                onSetThemeMode = vm::setThemeMode,
                onSetDynamicColor = vm::setDynamicColor,
                onSetAmoledBlack = vm::setAmoledBlack,
                onSetNotificationsEnabled = vm::setNotificationsEnabled,
                onToggleAlertCategory = vm::toggleAlertCategory,
                onClearCache = vm::clearPdfCache,
                contentPadding = contentPadding,
            )
        }
    }
}
