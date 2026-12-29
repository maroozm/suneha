package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.notifications.hasNotificationPermission
import `in`.suneha.app.notifications.openAppNotificationSettings
import `in`.suneha.app.ui.SunehaUiState

private val ALERT_CATEGORIES = listOf(
    "advertisement" to "New Advertisements",
    "date_extension" to "Deadline Extensions",
    "selection_list" to "Selection Lists",
    "waiting_list" to "Waiting Lists",
    "result" to "Results",
    "exam_update" to "Exam Dates & Postponements",
    "admit_card" to "Admit Cards",
    "dv_notice" to "Document Verification (DV)",
    "answer_key" to "Answer Keys",
    "syllabus" to "Syllabi",
    "general" to "General Notices",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetAmoledBlack: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onToggleAlertCategory: (String) -> Unit,
    onClearCache: () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var osNotificationsAllowed by remember {
        mutableStateOf(hasNotificationPermission(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                osNotificationsAllowed = hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val allowed = granted && hasNotificationPermission(context)
        osNotificationsAllowed = allowed
        onSetNotificationsEnabled(allowed)
        if (allowed) {
            Toast.makeText(context, "Notifications enabled", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                context,
                "Permission denied — enable alerts in System Settings",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val notificationsActive = prefs.notificationsEnabled && osNotificationsAllowed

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
                        text = "Settings",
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
                top = innerPadding.calculateTopPadding() + 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // BakaSU-style Expressive Appearance Card
            item(key = "appearance") {
                SettingsCard(title = "Appearance", icon = Icons.Rounded.Palette) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = prefs.themeMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable { onSetThemeMode(mode) },
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ToggleRow(
                            title = "Material You Dynamic Color",
                            subtitle = "Match app surfaces and accents to your wallpaper",
                            checked = prefs.dynamicColor,
                            onCheckedChange = onSetDynamicColor,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }

                    ToggleRow(
                        title = "AMOLED Pure Black",
                        subtitle = "Pitch-black canvas in dark mode",
                        checked = prefs.amoledBlack,
                        onCheckedChange = onSetAmoledBlack,
                    )
                }
            }

            // Notifications Card
            item(key = "alerts") {
                val fcmActive = remember(context) { FcmTopicManager.isFcmAvailable(context) }
                SettingsCard(title = "Alerts & Categories", icon = Icons.Rounded.NotificationsActive) {
                    ToggleRow(
                        title = if (fcmActive) "Instant Push Alerts" else "Background Notice Alerts",
                        subtitle = when {
                            !osNotificationsAllowed -> "Disabled in Android system settings"
                            fcmActive -> "Real-time FCM topic alerts • 6h background fallback"
                            else -> "Checks for new JKSSB updates every 30 min"
                        },
                        checked = notificationsActive,
                        onCheckedChange = { enable ->
                            if (enable && !osNotificationsAllowed) {
                                val needsRuntimePrompt =
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                if (needsRuntimePrompt) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openAppNotificationSettings(context)
                                }
                            } else {
                                onSetNotificationsEnabled(enable)
                            }
                        },
                    )

                    if (!osNotificationsAllowed) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { openAppNotificationSettings(context) },
                            shape = CircleShape,
                        ) {
                            Text("Open System Notification Settings")
                        }
                    }

                    if (notificationsActive) {
                        ALERT_CATEGORIES.forEach { (key, label) ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            ToggleRow(
                                title = label,
                                subtitle = null,
                                checked = key in prefs.enabledAlertCategories,
                                onCheckedChange = { onToggleAlertCategory(key) },
                            )
                        }
                    }
                }
            }

            // Offline PDF Cache Card
            item(key = "storage") {
                val sizeMb = String.format(java.util.Locale.US, "%.2f MB", uiState.cacheStats.totalBytes / (1024.0 * 1024.0))
                SettingsCard(title = "Offline PDF Cache", icon = Icons.Rounded.DeleteOutline) {
                    Text(
                        text = "${uiState.cacheStats.pdfCount} cached PDF(s) • $sizeMb on device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onClearCache()
                            Toast.makeText(context, "Cleared cached PDFs", Toast.LENGTH_SHORT).show()
                        },
                        enabled = uiState.cacheStats.pdfCount > 0,
                        shape = CircleShape,
                    ) {
                        Text("Clear Cached PDFs")
                    }
                }
            }

            // Official Sources & Google Play Disclaimer Card
            item(key = "disclaimer") {
                SettingsCard(title = "Official Sources & Disclaimer", icon = Icons.Rounded.Shield) {
                    Text(
                        text = "Suneha is an independent community app and does NOT represent, nor is it affiliated with or endorsed by, JKSSB or any government entity.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "All notices and PDFs are sourced from publicly available official government portals. Always verify dates and eligibility against the original official PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                    val sources = uiState.sources.ifEmpty {
                        listOf(
                            `in`.suneha.app.data.model.OfficialSource(
                                id = "jkssb_whatsnew",
                                siteKey = "jkssb",
                                displayName = "JKSSB — What's New",
                                sourceUrl = "https://jkssb.nic.in/Whatsnew.html",
                            ),
                            `in`.suneha.app.data.model.OfficialSource(
                                id = "jkssb_advertisements",
                                siteKey = "jkssb",
                                displayName = "JKSSB — Advertisements",
                                sourceUrl = "https://jkssb.nic.in/Advertisement.html",
                            ),
                        )
                    }

                    sources.forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.sourceUrl)))
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = src.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = src.sourceUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Suneha v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
