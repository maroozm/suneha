package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.notifications.hasNotificationPermission
import `in`.suneha.app.notifications.openAppNotificationSettings
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.theme.SunehaDesign
import java.util.Locale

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetAmoledBlack: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onToggleAlertCategory: (String) -> Unit,
    onToggleAlertSite: (String) -> Unit = {},
    onClearCache: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    bottomDockPadding: Dp = 0.dp,
) {
    val colors = SunehaDesign.colors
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
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = contentPadding.calculateBottomPadding() + bottomDockPadding + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Appearance Card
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
                                color = if (selected) colors.selectedBg else colors.subtle,
                                border = if (selected) null else BorderStroke(1.dp, colors.hairline),
                            ) {
                                Text(
                                    text = mode.name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) colors.selectedInk else colors.ink,
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ToggleRow(
                            title = "Material You Selection Accent",
                            subtitle = "Color active tabs, pills & switches from your wallpaper",
                            checked = prefs.dynamicColor,
                            onCheckedChange = onSetDynamicColor,
                        )
                        HorizontalDivider(color = colors.hairline)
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
                            else -> "Checks for new portal updates every 30 min"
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
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { openAppNotificationSettings(context) },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, colors.hairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.subtle,
                                contentColor = colors.ink,
                            ),
                        ) {
                            Text("Open System Notification Settings")
                        }
                    }

                    if (notificationsActive) {
                        val availableSites = remember(
                            uiState.sources,
                            uiState.notices,
                            prefs.knownAlertSites,
                            prefs.mutedAlertSites,
                        ) {
                            (
                                uiState.sources.map { it.siteKey } +
                                    uiState.notices.map { it.siteKey } +
                                    prefs.knownAlertSites +
                                    prefs.mutedAlertSites +
                                    FcmTopicManager.DEFAULT_SITE_KEY
                                )
                                .map { it.trim().lowercase(Locale.ROOT) }
                                .filter { it.isNotEmpty() }
                                .distinct()
                                .sortedWith(
                                    compareBy<String> { it != FcmTopicManager.DEFAULT_SITE_KEY }
                                        .thenBy { it },
                                )
                        }

                        HorizontalDivider(color = colors.hairline)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Official Portals",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.ink,
                        )
                        Text(
                            text = "New portals deliver instant pushes automatically — tap a portal to mute or unmute it",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryInk,
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            availableSites.forEach { siteKey ->
                                val siteEnabled = siteKey !in prefs.mutedAlertSites
                                Surface(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onToggleAlertSite(siteKey) },
                                    shape = CircleShape,
                                    color = if (siteEnabled) colors.selectedBg else colors.subtle,
                                    border = if (siteEnabled) null else BorderStroke(1.dp, colors.hairline),
                                ) {
                                    Text(
                                        text = siteKey.uppercase(Locale.ROOT),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (siteEnabled) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (siteEnabled) colors.selectedInk else colors.secondaryInk,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        ALERT_CATEGORIES.forEach { (key, label) ->
                            HorizontalDivider(color = colors.hairline)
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
                val sizeMb = String.format(
                    Locale.US,
                    "%.2f MB",
                    uiState.cacheStats.totalBytes / (1024.0 * 1024.0),
                )
                SettingsCard(title = "Offline PDF Cache", icon = Icons.Rounded.DeleteOutline) {
                    Text(
                        text = "${uiState.cacheStats.pdfCount} cached PDF(s) • $sizeMb on device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryInk,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onClearCache()
                            Toast.makeText(context, "Cleared cached PDFs", Toast.LENGTH_SHORT).show()
                        },
                        enabled = uiState.cacheStats.pdfCount > 0,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, colors.hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.subtle,
                            contentColor = colors.ink,
                            disabledContentColor = colors.mutedInk,
                        ),
                    ) {
                        Text("Clear Cached PDFs")
                    }
                }
            }

            // Official Sources & Google Play Disclaimer Card
            item(key = "disclaimer") {
                SettingsCard(title = "Official Sources & Disclaimer", icon = Icons.Rounded.Shield) {
                    Text(
                        text = "Suneha is an independent community app and does NOT represent, nor is it affiliated with or endorsed by JKSSB, JKPSC, or any government entity.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "All notices and PDFs are sourced from publicly available official government portals. Always verify dates and eligibility against the original official PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                    )

                    Spacer(Modifier.height(12.dp))
                    val sources = uiState.sources.ifEmpty {
                        listOf(
                            OfficialSource(
                                id = "jkssb_whatsnew",
                                siteKey = "jkssb",
                                displayName = "JKSSB — What's New",
                                sourceUrl = "https://jkssb.nic.in/Whatsnew.html",
                            ),
                            OfficialSource(
                                id = "jkssb_advertisements",
                                siteKey = "jkssb",
                                displayName = "JKSSB — Advertisements",
                                sourceUrl = "https://jkssb.nic.in/Advertisement.html",
                            ),
                            OfficialSource(
                                id = "jkpsc_whatsnew",
                                siteKey = "jkpsc",
                                displayName = "JKPSC — What's New & Notifications",
                                sourceUrl = "https://jkpsc.nic.in/",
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
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = src.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                )
                                Text(
                                    text = src.sourceUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.selectedBg,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = colors.selectedBg,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Suneha v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedInk,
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
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.elevated,
        border = BorderStroke(1.dp, colors.hairline),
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
                    tint = colors.selectedBg,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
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
    val colors = SunehaDesign.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.ink,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryInk,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.selectedInk,
                checkedTrackColor = colors.selectedBg,
                uncheckedThumbColor = colors.secondaryInk,
                uncheckedTrackColor = colors.subtle,
                uncheckedBorderColor = colors.hairline,
            ),
        )
    }
}
