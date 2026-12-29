package `in`.suneha.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.ui.SunehaViewModel
import `in`.suneha.app.ui.screens.DeadlinesScreen
import `in`.suneha.app.ui.screens.DetailScreen
import `in`.suneha.app.ui.screens.HomeScreen
import `in`.suneha.app.ui.screens.PdfViewerScreen
import `in`.suneha.app.ui.screens.SettingsScreen
import `in`.suneha.app.ui.theme.SunehaTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialNoticeId = intent?.getStringExtra("notice_id")

        setContent {
            val vm: SunehaViewModel = viewModel()
            val prefs by vm.preferences.collectAsStateWithLifecycle()
            val uiState by vm.uiState.collectAsStateWithLifecycle()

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
                    initialNoticeId = initialNoticeId,
                )
            }
        }
    }
}

private enum class TopTab(val label: String) {
    HOME("Home"),
    DATES("Dates"),
    SETTINGS("Settings"),
}

@Composable
private fun SunehaAppShell(
    vm: SunehaViewModel,
    isDark: Boolean,
    initialNoticeId: String?,
) {
    val context = LocalContext.current
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val prefs by vm.preferences.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(TopTab.HOME) }
    var activeNoticeId by remember { mutableStateOf(initialNoticeId) }
    var activePdf by remember { mutableStateOf<Pair<String, File>?>(null) }

    val openPdf = activePdf
    if (openPdf != null) {
        BackHandler { activePdf = null }
        PdfViewerScreen(
            title = openPdf.first,
            pdfFile = openPdf.second,
            onBack = { activePdf = null },
        )
        return
    }

    val openNotice = activeNoticeId?.let { vm.findNotice(it) }
    if (openNotice != null) {
        BackHandler { activeNoticeId = null }
        DetailScreen(
            notice = openNotice,
            isDark = isDark,
            isBookmarked = openNotice.id in prefs.bookmarkedIds,
            isPdfCached = openNotice.id in uiState.cachedPdfIds,
            isPdfDownloading = uiState.activePdfLoadingId == openNotice.id,
            onBack = { activeNoticeId = null },
            onToggleBookmark = { vm.toggleBookmark(openNotice.id) },
            onOpenCachedPdf = {
                vm.downloadAndOpenPdf(
                    notice = openNotice,
                    onReady = { file -> activePdf = Pair(openNotice.notificationTitle, file) },
                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
                )
            },
        )
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                NavigationBarItem(
                    selected = currentTab == TopTab.HOME,
                    onClick = { currentTab = TopTab.HOME },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = "Home", modifier = Modifier.size(21.dp)) },
                    label = { Text(TopTab.HOME.label, style = MaterialTheme.typography.labelSmall) },
                )
                NavigationBarItem(
                    selected = currentTab == TopTab.DATES,
                    onClick = { currentTab = TopTab.DATES },
                    icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = "Dates", modifier = Modifier.size(21.dp)) },
                    label = { Text(TopTab.DATES.label, style = MaterialTheme.typography.labelSmall) },
                )
                NavigationBarItem(
                    selected = currentTab == TopTab.SETTINGS,
                    onClick = { currentTab = TopTab.SETTINGS },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings", modifier = Modifier.size(21.dp)) },
                    label = { Text(TopTab.SETTINGS.label, style = MaterialTheme.typography.labelSmall) },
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
