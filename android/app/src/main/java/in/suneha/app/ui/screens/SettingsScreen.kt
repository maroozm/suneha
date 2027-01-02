package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import `in`.suneha.app.notifications.hasNotificationPermission
import `in`.suneha.app.notifications.openAppNotificationSettings
import `in`.suneha.app.ui.SunehaUiState
import `in`.suneha.app.ui.components.MaterialYouWebsiteButton
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.update.AlphaApkUpdater
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: SunehaUiState,
    prefs: UserPreferences,
    onSetUserName: (String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetAmoledBlack: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onToggleAlertSite: (String) -> Unit = {},
    onReplayIntro: () -> Unit = {},
    onClearCache: () -> Unit,
    onCheckAlphaUpdate: () -> Unit = {},
    onDownloadAlphaUpdate: ((File) -> Unit) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    bottomDockPadding: Dp = 0.dp,
) {
    val colors = SunehaDesign.colors
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var osNotificationsAllowed by remember {
        mutableStateOf(hasNotificationPermission(context))
    }

    var nameDraft by remember { mutableStateOf(prefs.userName) }
    var isNameFocused by remember { mutableStateOf(false) }
    var pendingInstallPath by remember { mutableStateOf<String?>(null) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val pendingFile = pendingInstallPath?.let(::File)?.takeIf { it.exists() }
        if (pendingFile != null && AlphaApkUpdater.canRequestPackageInstalls(context)) {
            pendingInstallPath = null
            runCatching {
                AlphaApkUpdater.launchPackageInstaller(context, pendingFile)
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Couldn't open Android package installer",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val launchOrRequestApkInstall: (File) -> Unit = { apkFile ->
        if (!apkFile.exists()) {
            Toast.makeText(context, "Update file missing — please try again", Toast.LENGTH_SHORT).show()
        } else if (AlphaApkUpdater.canRequestPackageInstalls(context)) {
            pendingInstallPath = null
            runCatching {
                AlphaApkUpdater.launchPackageInstaller(context, apkFile)
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Couldn't open Android package installer",
                    Toast.LENGTH_LONG,
                ).show()
            }
        } else {
            pendingInstallPath = apkFile.absolutePath
            Toast.makeText(
                context,
                "Allow 'Install unknown apps' for JKettilah to install this update",
                Toast.LENGTH_LONG,
            ).show()
            runCatching {
                unknownSourcesLauncher.launch(
                    AlphaApkUpdater.buildUnknownSourcesSettingsIntent(context),
                )
            }
        }
    }

    LaunchedEffect(prefs.userName) {
        if (!isNameFocused && nameDraft != prefs.userName) {
            nameDraft = prefs.userName
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                osNotificationsAllowed = hasNotificationPermission(context)
                val pendingFile = pendingInstallPath?.let(::File)?.takeIf { it.exists() }
                if (pendingFile != null && AlphaApkUpdater.canRequestPackageInstalls(context)) {
                    pendingInstallPath = null
                    runCatching { AlphaApkUpdater.launchPackageInstaller(context, pendingFile) }
                }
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
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
            )
            Surface(
                shape = CircleShape,
                color = colors.subtle,
                border = BorderStroke(1.dp, colors.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onReplayIntro),
            ) {
                Text(
                    text = "App Intro",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.secondaryInk,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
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
            // 1) Greeting / Display Name Card
            item(key = "profile") {
                val borderColor by animateColorAsState(
                    targetValue = if (isNameFocused) colors.selectedBg else colors.hairline,
                    animationSpec = tween(180),
                    label = "settingsNameBorder",
                )
                val cleanDraft = UserPreferences.sanitizeUserName(nameDraft)
                SettingsCard(title = "Your Name", icon = Icons.Rounded.Person) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.subtle,
                        border = BorderStroke(if (isNameFocused) 1.5.dp else 1.dp, borderColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BasicTextField(
                                value = nameDraft,
                                onValueChange = { raw ->
                                    if (raw.length <= 32) {
                                        val cleaned = raw.replace('\n', ' ')
                                        nameDraft = cleaned
                                        onSetUserName(cleaned)
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                ),
                                cursorBrush = SolidColor(colors.selectedBg),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        onSetUserName(nameDraft)
                                    },
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { isNameFocused = it.isFocused },
                                decorationBox = { innerTextField ->
                                    if (nameDraft.isEmpty()) {
                                        Text(
                                            text = "Shown below JKettilah on Home",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.mutedInk,
                                        )
                                    }
                                    innerTextField()
                                },
                            )
                            if (cleanDraft.isNotEmpty()) {
                                Text(
                                    text = "Hi, $cleanDraft",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.secondaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 2) Website Subscriptions Card (Clean Material You website buttons, zero category/FCM clutter)
            item(key = "subscriptions") {
                SettingsCard(title = "Subscribed Websites", icon = Icons.Rounded.NotificationsActive) {
                    Text(
                        text = "Unsubscribed websites are hidden from Home, Dates, Search, Saved & Alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryInk,
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        availablePortals.forEach { portal ->
                            MaterialYouWebsiteButton(
                                portal = portal,
                                subscribed = prefs.isSiteSubscribed(portal.siteKey),
                                enabled = true,
                                compact = false,
                                onClick = { onToggleAlertSite(portal.siteKey) },
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = colors.hairline)
                    Spacer(Modifier.height(6.dp))

                    ToggleRow(
                        title = "Push Notifications",
                        subtitle = if (osNotificationsAllowed) {
                            "Instant phone alerts for your subscribed websites"
                        } else {
                            "Disabled in Android system settings"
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
                }
            }

            // 2.5) Alpha Testing In-App APK Updater (automatically excluded from final Play Store release)
            if (BuildConfig.ALPHA_UPDATER_ENABLED) {
                item(key = "alpha_updater") {
                    val alphaState = uiState.alphaUpdate
                    val remoteUpdate = alphaState.availableUpdate
                    val readyApkFile = alphaState.readyApkPath
                        ?.let(::File)
                        ?.takeIf { it.exists() && it.length() > 50_000L }

                    SettingsCard(
                        title = "Alpha App Updates",
                        icon = Icons.Rounded.SystemUpdateAlt,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Installed: v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                )
                                Text(
                                    text = "Build ${BuildConfig.VERSION_CODE} · ${BuildConfig.GIT_COMMIT_SHA} (alpha testing)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryInk,
                                )
                            }

                            Surface(
                                shape = CircleShape,
                                color = if (remoteUpdate != null) colors.selectedSoftBg else colors.subtle,
                            ) {
                                Text(
                                    text = if (remoteUpdate != null) "Update Ready" else "Alpha",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (remoteUpdate != null) colors.selectedSoftInk else colors.secondaryInk,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        if (remoteUpdate != null) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = colors.selectedSoftBg.copy(
                                    alpha = if (colors.isDark) 0.42f else 0.58f,
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    colors.selectedBg.copy(alpha = 0.35f),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "New version · v${remoteUpdate.versionName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.ink,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (remoteUpdate.apkSizeBytes > 0L) {
                                            Text(
                                                text = AlphaApkUpdater.formatMegabytes(remoteUpdate.apkSizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.secondaryInk,
                                            )
                                        }
                                    }

                                    if (remoteUpdate.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = remoteUpdate.releaseNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryInk,
                                        )
                                    }

                                    if (alphaState.isDownloading) {
                                        val progress = alphaState.downloadProgress
                                        if (progress != null) {
                                            LinearProgressIndicator(
                                                progress = { progress },
                                                color = colors.selectedBg,
                                                trackColor = colors.hairline,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(CircleShape),
                                            )
                                            val pct = (progress * 100f).toInt().coerceIn(0, 100)
                                            Text(
                                                text = "Downloading… ${AlphaApkUpdater.formatMegabytes(alphaState.downloadedBytes)} / ${AlphaApkUpdater.formatMegabytes(alphaState.totalBytes)} ($pct%)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                color = colors.selectedBg,
                                                trackColor = colors.hairline,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(CircleShape),
                                            )
                                            Text(
                                                text = "Downloading… ${AlphaApkUpdater.formatMegabytes(alphaState.downloadedBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.secondaryInk,
                                            )
                                        }
                                    }

                                    if (alphaState.errorMessage != null) {
                                        Text(
                                            text = alphaState.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (alphaState.isDownloading) {
                                                colors.selectedBg.copy(alpha = 0.6f)
                                            } else {
                                                colors.selectedBg
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(CircleShape)
                                                .clickable(enabled = !alphaState.isDownloading) {
                                                    if (readyApkFile != null) {
                                                        launchOrRequestApkInstall(readyApkFile)
                                                    } else {
                                                        onDownloadAlphaUpdate(launchOrRequestApkInstall)
                                                    }
                                                },
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(
                                                    horizontal = 16.dp,
                                                    vertical = 10.dp,
                                                ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = when {
                                                        alphaState.isDownloading -> "Downloading…"
                                                        readyApkFile != null -> "Install Update"
                                                        else -> "Download & Install Update"
                                                    },
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.selectedInk,
                                                )
                                            }
                                        }

                                        if (!alphaState.isDownloading) {
                                            Surface(
                                                shape = CircleShape,
                                                color = colors.elevated,
                                                border = BorderStroke(1.dp, colors.hairline),
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .clickable(
                                                        enabled = !alphaState.isChecking,
                                                        onClick = onCheckAlphaUpdate,
                                                    ),
                                            ) {
                                                Text(
                                                    text = "Recheck",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.ink,
                                                    modifier = Modifier.padding(
                                                        horizontal = 13.dp,
                                                        vertical = 10.dp,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (alphaState.isChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.selectedBg,
                                    )
                                }
                                Text(
                                    text = when {
                                        alphaState.isChecking -> "Checking for new alpha builds…"
                                        alphaState.errorMessage != null -> alphaState.errorMessage
                                        alphaState.isUpToDate -> "You're running the latest alpha build."
                                        else -> "Get new alpha test builds directly inside JKettilah."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (alphaState.errorMessage != null) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        colors.secondaryInk
                                    },
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            OutlinedButton(
                                onClick = onCheckAlphaUpdate,
                                enabled = !alphaState.isChecking,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, colors.hairline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = colors.subtle,
                                    contentColor = colors.ink,
                                    disabledContentColor = colors.mutedInk,
                                ),
                            ) {
                                Text(if (alphaState.isChecking) "Checking…" else "Check for Updates")
                            }
                        }
                    }
                }
            }

            // 3) Appearance Card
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
                            subtitle = "Color active buttons, tabs & switches from your wallpaper",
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

            // 4) Saved PDFs on Device Card
            item(key = "storage") {
                val sizeMb = String.format(
                    Locale.US,
                    "%.2f MB",
                    uiState.cacheStats.totalBytes / (1024.0 * 1024.0),
                )
                SettingsCard(title = "Saved PDFs on Device", icon = Icons.Rounded.DeleteOutline) {
                    Text(
                        text = "${uiState.cacheStats.pdfCount} saved PDF(s) • $sizeMb on device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryInk,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Auto-managed up to 120 MB; bookmarked notices are always kept.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedInk,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onClearCache()
                            Toast.makeText(context, "Cleared saved PDFs", Toast.LENGTH_SHORT).show()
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
                        Text("Clear Saved PDFs")
                    }
                }
            }

            // 5) Official Sources & Google Play Disclaimer Card
            item(key = "disclaimer") {
                SettingsCard(title = "Official Sources & Disclaimer", icon = Icons.Rounded.Shield) {
                    Text(
                        text = "JKettilah is an independent community app and does NOT represent, nor is it affiliated with or endorsed by JKSSB, JKPSC, JKHED, JKSED, or any government or university entity.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "All notices and PDFs are sourced from publicly available official portals. Always verify dates and eligibility against the original official PDF.",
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
                                id = "jkpsc_home",
                                siteKey = "jkpsc",
                                displayName = "JKPSC — Official Portal",
                                sourceUrl = "https://jkpsc.nic.in",
                            ),
                            OfficialSource(
                                id = "jkhed_notifications",
                                siteKey = "jkhed",
                                displayName = "JKHED — Notifications",
                                sourceUrl = "https://highereducation.jk.gov.in/notification.html",
                            ),
                            OfficialSource(
                                id = "jkhed_orders",
                                siteKey = "jkhed",
                                displayName = "JKHED — Government Orders",
                                sourceUrl = "https://highereducation.jk.gov.in/order.html",
                            ),
                            OfficialSource(
                                id = "jksed_orders",
                                siteKey = "jksed",
                                displayName = "JKSED — Government Orders",
                                sourceUrl = "https://schooleducation.jk.gov.in/gOrder2026.html",
                            ),
                            OfficialSource(
                                id = "jksed_notifications",
                                siteKey = "jksed",
                                displayName = "JKSED — Notifications",
                                sourceUrl = "https://schooleducation.jk.gov.in/notification.html",
                            ),
                            OfficialSource(
                                id = "jksed_circulars",
                                siteKey = "jksed",
                                displayName = "JKSED — Circulars & Notices",
                                sourceUrl = "https://schooleducation.jk.gov.in/circular.html",
                            ),
                            OfficialSource(
                                id = "jksed_home",
                                siteKey = "jksed",
                                displayName = "JKSED — Homepage Flash & Alerts",
                                sourceUrl = "https://schooleducation.jk.gov.in/home.html",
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
                        text = "JKettilah v${BuildConfig.VERSION_NAME}",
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
