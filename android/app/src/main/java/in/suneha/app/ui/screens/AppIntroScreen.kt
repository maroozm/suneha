package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.hasNotificationPermission
import `in`.suneha.app.ui.components.MaterialYouWebsiteButton
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.components.PortalDisplayInfo
import `in`.suneha.app.ui.components.SunehaLogoBadge
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.hypot

private data class IntroSceneMeta(
    val badge: String,
    val title: String,
    val subtitle: String,
    val progress: Float,
)

private val INTRO_SCENES = listOf(
    IntroSceneMeta(
        badge = "1 of 4 · JKettilah",
        title = "Tidings that reach you first.",
        subtitle = "Instant exam, university & recruitment notices across J&K, distilled into calm clarity.",
        progress = 0.25f,
    ),
    IntroSceneMeta(
        badge = "2 of 4 · Continuous Scan",
        title = "Official portals, watched 24/7.",
        subtitle = "Universities, commissions & public portals — scanned quietly so you never have to refresh again.",
        progress = 0.50f,
    ),
    IntroSceneMeta(
        badge = "3 of 4 · Your Websites",
        title = "Pick your websites. Zero clutter.",
        subtitle = "No confusing category checkboxes — just subscribe to the websites you follow.",
        progress = 0.75f,
    ),
    IntroSceneMeta(
        badge = "4 of 4 · Ready",
        title = "Make JKettilah yours.",
        subtitle = "Enter your name below so JKettilah greets you personally right on Home.",
        progress = 1.0f,
    ),
)

private data class OrbitSlot(
    val offsetX: Float,
    val offsetY: Float,
    val scale: Float,
    val rotationDeg: Float,
    val baseZ: Float,
    val alpha: Float,
)

private val ORBIT_SLOTS = listOf(
    OrbitSlot(offsetX = 0f, offsetY = 0f, scale = 1.04f, rotationDeg = 0f, baseZ = 30f, alpha = 1f),
    OrbitSlot(offsetX = 94f, offsetY = -48f, scale = 0.54f, rotationDeg = 16f, baseZ = 14f, alpha = 0.92f),
    OrbitSlot(offsetX = 86f, offsetY = 58f, scale = 0.56f, rotationDeg = -14f, baseZ = 16f, alpha = 0.94f),
    OrbitSlot(offsetX = -86f, offsetY = 56f, scale = 0.52f, rotationDeg = 13f, baseZ = 15f, alpha = 0.92f),
    OrbitSlot(offsetX = -94f, offsetY = -50f, scale = 0.55f, rotationDeg = -17f, baseZ = 13f, alpha = 0.92f),
)

private val MICRO_INSTITUTION_LINES = listOf(
    "University of Jammu · IUST" to 0.36f,
    "Kashmir University · JKPSC" to 0.48f,
    "Cluster University of Kashmir" to 0.44f,
    "JKSSB · SKUAST · SMVDU" to 0.54f,
    "Cluster University of Jammu" to 0.44f,
    "BGSBU · NIT · JKBOPEE" to 0.46f,
    "JKBOSE · IUST · Secretariat" to 0.36f,
)

private data class BuildingNode(
    val xFrac: Float,
    val yFrac: Float,
    val style: Int,
)

private val SCAN_BUILDING_NODES = listOf(
    BuildingNode(xFrac = 0.236f, yFrac = 0.518f, style = 0), // Pillared Hall
    BuildingNode(xFrac = 0.500f, yFrac = 0.377f, style = 1), // Domed University
    BuildingNode(xFrac = 0.764f, yFrac = 0.518f, style = 2), // Civic Block
    BuildingNode(xFrac = 0.358f, yFrac = 0.737f, style = 3), // Modern Campus
    BuildingNode(xFrac = 0.648f, yFrac = 0.737f, style = 4), // Archive Hall
)

@Composable
fun AppIntroScreen(
    sources: List<OfficialSource>,
    initialUserName: String,
    initialMutedSites: Set<String>,
    knownSites: Set<String>,
    isReplayPreview: Boolean = false,
    onComplete: (notificationsEnabled: Boolean, userName: String, mutedSites: Set<String>) -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val colors = SunehaDesign.colors
    val reducedMotion = rememberReducedMotion()

    val portals = remember(sources, knownSites, initialMutedSites) {
        PortalCatalog.resolvePortals(
            sources = sources,
            extraSiteKeys = knownSites + initialMutedSites,
        )
    }

    var sceneIndex by rememberSaveable { mutableIntStateOf(0) }
    var nameInput by rememberSaveable { mutableStateOf(initialUserName) }
    var mutedSites by rememberSaveable { mutableStateOf(initialMutedSites.toList()) }
    var isNameFocused by remember { mutableStateOf(false) }
    var ctaSheenTick by remember { mutableIntStateOf(0) }

    val cleanName = remember(nameInput) { UserPreferences.sanitizeUserName(nameInput) }
    val mutedSet = remember(mutedSites) { mutedSites.toSet() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val enabled = granted && hasNotificationPermission(context)
        if (!enabled) {
            Toast.makeText(
                context,
                "Alerts off — you can enable them anytime in Settings",
                Toast.LENGTH_SHORT,
            ).show()
        }
        onComplete(enabled, cleanName, mutedSet)
    }

    val completeIntro: () -> Unit = {
        focusManager.clearFocus()
        if (isReplayPreview) {
            onComplete(hasNotificationPermission(context), cleanName, mutedSet)
        } else {
            val needsPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPrompt) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onComplete(hasNotificationPermission(context), cleanName, mutedSet)
            }
        }
    }

    val scene = INTRO_SCENES[sceneIndex]
    val progressAnim by animateFloatAsState(
        targetValue = scene.progress,
        animationSpec = if (reducedMotion) tween(0) else tween(480, easing = FastOutSlowInEasing),
        label = "introTopProgress",
    )
    val backAlpha by animateFloatAsState(
        targetValue = if (sceneIndex == 0) 0f else 1f,
        animationSpec = tween(if (reducedMotion) 0 else 260),
        label = "backAlpha",
    )
    val backOffset by animateDpAsState(
        targetValue = if (sceneIndex == 0) (-6).dp else 0.dp,
        animationSpec = tween(if (reducedMotion) 0 else 260),
        label = "backOffset",
    )

    val topInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
    val horizontalInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

    var dragAccum by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onDragEnd = {
                        if (dragAccum < -72f && sceneIndex < INTRO_SCENES.lastIndex) {
                            sceneIndex++
                            ctaSheenTick++
                        } else if (dragAccum > 72f && sceneIndex > 0) {
                            sceneIndex--
                            ctaSheenTick++
                        }
                        dragAccum = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                )
            },
    ) {
        // Subtle ambient radial glow harmonized with Material You accent
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .align(Alignment.TopCenter),
        ) {
            val glowColor = when (sceneIndex) {
                0, 3 -> if (colors.isDark) Color(0xFF5B7AD4) else Color(0xFF7697E3)
                else -> colors.selectedBg
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = if (colors.isDark) 0.24f else 0.16f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.58f),
                    radius = size.width * 0.58f,
                ),
                radius = size.width * 0.58f,
                center = Offset(size.width * 0.5f, size.height * 0.58f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(topInsets)
                .windowInsetsPadding(horizontalInsets)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1) Top Slim Glowing Progress Bar + Back / Step Badge / Skip Row
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(172.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(colors.hairline),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressAnim)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(colors.selectedBg),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier
                            .size(34.dp)
                            .offset(x = backOffset)
                            .alpha(backAlpha)
                            .clip(CircleShape)
                            .clickable(enabled = sceneIndex > 0) {
                                sceneIndex = (sceneIndex - 1).coerceAtLeast(0)
                                ctaSheenTick++
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Previous step",
                                tint = colors.ink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = colors.subtle,
                    ) {
                        Text(
                            text = scene.badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.secondaryInk,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }

                    Text(
                        text = if (isReplayPreview) "Done" else "Skip",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.secondaryInk,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = completeIntro)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // 2) Upper Hero Visual Stage (4 Cinematic Scenes)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(262.dp)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = sceneIndex,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                scaleIn(initialScale = 0.93f, animationSpec = tween(460, easing = FastOutSlowInEasing)))
                                .togetherWith(
                                    fadeOut(tween(260)) +
                                        scaleOut(targetScale = 0.93f, animationSpec = tween(260)),
                                )
                        }
                    },
                    label = "introHeroStage",
                ) { activeScene ->
                    when (activeScene) {
                        0 -> OrbitalClusterStage(reducedMotion = reducedMotion)
                        1 -> ArchitecturalScannerStage(reducedMotion = reducedMotion)
                        2 -> WebsitePickerBeaconStage(
                            portals = portals,
                            mutedSites = mutedSet,
                            reducedMotion = reducedMotion,
                            onToggleSite = { key ->
                                mutedSites = if (key in mutedSet) {
                                    (mutedSet - key).toList()
                                } else {
                                    (mutedSet + key).toList()
                                }
                            },
                        )
                        else -> GleamingEmblemStage(
                            cleanName = cleanName,
                            reducedMotion = reducedMotion,
                        )
                    }
                }
            }

            // 3) Middle Copy Block: Expanding Capsules + Animated Title & Subtitle
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Kavsoft Expanding Capsule Indicators (6dp <-> 28dp)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 14.dp),
                ) {
                    INTRO_SCENES.indices.forEach { idx ->
                        val isActive = idx == sceneIndex
                        val pillWidth by animateDpAsState(
                            targetValue = if (isActive) 28.dp else 6.dp,
                            animationSpec = spring(
                                dampingRatio = 0.62f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "capsuleWidth_$idx",
                        )
                        val pillColor by animateColorAsState(
                            targetValue = if (isActive) colors.selectedBg else colors.mutedInk.copy(alpha = 0.45f),
                            animationSpec = tween(240),
                            label = "capsuleColor_$idx",
                        )
                        Box(
                            modifier = Modifier
                                .width(pillWidth)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(pillColor)
                                .clickable {
                                    if (sceneIndex != idx) {
                                        sceneIndex = idx
                                        ctaSheenTick++
                                    }
                                },
                        )
                    }
                }

                AnimatedContent(
                    targetState = sceneIndex,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(380, easing = FastOutSlowInEasing)) +
                                slideInVertically(tween(400, easing = FastOutSlowInEasing)) { it / 3 })
                                .togetherWith(
                                    fadeOut(tween(200)) +
                                        slideOutVertically(tween(200)) { -it / 4 },
                                )
                        }
                    },
                    label = "introCopyTransition",
                ) { activeScene ->
                    val meta = INTRO_SCENES[activeScene]
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = meta.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = meta.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryInk,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 4) Bottom Personalization Dock: Name Input + Material You CTA + Non-Govt Disclaimer
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val inputBorderColor by animateColorAsState(
                    targetValue = if (isNameFocused) colors.selectedBg else colors.hairline,
                    animationSpec = tween(180),
                    label = "nameBorder",
                )
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.elevated,
                    border = BorderStroke(if (isNameFocused) 1.5.dp else 1.dp, inputBorderColor),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = colors.selectedSoftBg,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = colors.selectedSoftInk,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "YOUR NAME",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                                color = colors.mutedInk,
                            )
                            BasicTextField(
                                value = nameInput,
                                onValueChange = { raw ->
                                    if (raw.length <= 32) {
                                        nameInput = raw.replace('\n', ' ')
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleSmall.copy(
                                    color = colors.ink,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                cursorBrush = SolidColor(colors.selectedBg),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    imeAction = if (sceneIndex < INTRO_SCENES.lastIndex) {
                                        ImeAction.Next
                                    } else {
                                        ImeAction.Done
                                    },
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = {
                                        focusManager.clearFocus()
                                        if (sceneIndex < INTRO_SCENES.lastIndex) {
                                            sceneIndex++
                                            ctaSheenTick++
                                        }
                                    },
                                    onDone = {
                                        focusManager.clearFocus()
                                        if (sceneIndex == INTRO_SCENES.lastIndex) {
                                            completeIntro()
                                        }
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isNameFocused = it.isFocused },
                                decorationBox = { innerTextField ->
                                    if (nameInput.isEmpty()) {
                                        Text(
                                            text = "Enter your name",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.mutedInk,
                                        )
                                    }
                                    innerTextField()
                                },
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = colors.subtle,
                        ) {
                            Text(
                                text = if (cleanName.isNotEmpty()) "Hi, $cleanName" else "Optional",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                // Full-width Material You Capsule CTA with diagonal -12deg sheen & spring press
                MaterialYouPrimaryCtaButton(
                    label = when {
                        sceneIndex < INTRO_SCENES.lastIndex -> "Next"
                        cleanName.isNotEmpty() -> "Enter JKettilah as $cleanName"
                        else -> "Enter JKettilah"
                    },
                    sheenTick = ctaSheenTick,
                    reducedMotion = reducedMotion,
                    onClick = {
                        if (sceneIndex < INTRO_SCENES.lastIndex) {
                            sceneIndex++
                            ctaSheenTick++
                        } else {
                            completeIntro()
                        }
                    },
                )

                Text(
                    text = "Independent community app · Not affiliated with any government or university body",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedInk,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun MaterialYouPrimaryCtaButton(
    label: String,
    sheenTick: Int,
    reducedMotion: Boolean,
    onClick: () -> Unit,
) {
    val colors = SunehaDesign.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "ctaPressScale",
    )
    val sheenProgress = remember { Animatable(-0.35f) }

    LaunchedEffect(sheenTick) {
        if (!reducedMotion && sheenTick > 0) {
            sheenProgress.snapTo(-0.35f)
            sheenProgress.animateTo(
                targetValue = 1.35f,
                animationSpec = tween(420, easing = FastOutSlowInEasing),
            )
        }
    }

    Surface(
        shape = CircleShape,
        color = colors.selectedBg,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Diagonal -12deg light sheen wipe (ardia.dev inspiration)
            if (!reducedMotion && sheenProgress.value in -0.3f..1.3f) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bandW = size.width * 0.28f
                    val x = size.width * sheenProgress.value
                    val skew = size.height * 0.22f
                    val path = Path().apply {
                        moveTo(x - bandW * 0.5f + skew, 0f)
                        lineTo(x + bandW * 0.5f + skew, 0f)
                        lineTo(x + bandW * 0.5f - skew, size.height)
                        lineTo(x - bandW * 0.5f - skew, size.height)
                        close()
                    }
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                colors.selectedInk.copy(alpha = 0.22f),
                                Color.Transparent,
                            ),
                            startX = x - bandW * 0.5f,
                            endX = x + bandW * 0.5f,
                        ),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.selectedInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = colors.selectedInk,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun OrbitalClusterStage(reducedMotion: Boolean) {
    val colors = SunehaDesign.colors
    var leadIndex by remember { mutableIntStateOf(0) }
    var prevLeadIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        while (true) {
            delay(2500L)
            prevLeadIndex = leadIndex
            leadIndex = (leadIndex + 1) % 5
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "kiteHover")
    val kiteFloatOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (reducedMotion) 0f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "kiteFloat",
    )

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // Subtle dashed orbital guide ellipse
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawOval(
                color = colors.ink.copy(alpha = 0.11f),
                topLeft = Offset(size.width * 0.14f, size.height * 0.19f),
                size = Size(size.width * 0.72f, size.height * 0.62f),
                style = Stroke(
                    width = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f)),
                ),
            )
        }

        for (tileIdx in 0 until 5) {
            val relSlot = (tileIdx - leadIndex + 5) % 5
            val slot = ORBIT_SLOTS[relSlot]
            val springSpec = if (reducedMotion) {
                tween<Float>(0)
            } else {
                spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessLow)
            }

            val animX by animateFloatAsState(slot.offsetX, springSpec, label = "orbX_$tileIdx")
            val animY by animateFloatAsState(slot.offsetY, springSpec, label = "orbY_$tileIdx")
            val animScale by animateFloatAsState(slot.scale, springSpec, label = "orbS_$tileIdx")
            val animRot by animateFloatAsState(slot.rotationDeg, springSpec, label = "orbR_$tileIdx")

            val zOrder = when (tileIdx) {
                leadIndex -> 35f
                prevLeadIndex -> if (prevLeadIndex != leadIndex) 25f else slot.baseZ
                else -> slot.baseZ
            }

            Box(
                modifier = Modifier
                    .zIndex(zOrder)
                    .size(100.dp)
                    .graphicsLayer {
                        translationX = animX.dp.toPx()
                        translationY = animY.dp.toPx()
                        scaleX = animScale
                        scaleY = animScale
                        rotationZ = animRot
                        alpha = slot.alpha
                    }
                    .shadow(
                        elevation = if (tileIdx == leadIndex) 16.dp else 6.dp,
                        shape = RoundedCornerShape(30.dp),
                        ambientColor = Color.Black.copy(alpha = 0.25f),
                        spotColor = Color.Black.copy(alpha = 0.28f),
                    )
                    .clip(RoundedCornerShape(30.dp))
                    .background(colors.elevated)
                    .clickable {
                        if (leadIndex != tileIdx) {
                            prevLeadIndex = leadIndex
                            leadIndex = tileIdx
                        }
                    }
                    .padding(4.dp),
            ) {
                OrbitalTileContent(
                    tileIdx = tileIdx,
                    counterRotation = -animRot,
                    kiteFloat = kiteFloatOffset,
                )
            }
        }
    }
}

@Composable
private fun OrbitalTileContent(
    tileIdx: Int,
    counterRotation: Float,
    kiteFloat: Float,
) {
    val tileShape = RoundedCornerShape(26.dp)
    when (tileIdx) {
        0 -> {
            // New Suneha 3D Porcelain Kite Logo with gentle 45deg aerodynamic float
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(tileShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF4A68CA),
                                Color(0xFF7697E3),
                                Color(0xFF97B8EE),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                SunehaLogoBadge(
                    size = 92.dp,
                    cornerRadius = 26.dp,
                    artworkScale = 1.56f,
                    modifier = Modifier.graphicsLayer {
                        rotationZ = counterRotation
                        translationX = kiteFloat * 2.5.dp.toPx()
                        translationY = -kiteFloat * 2.5.dp.toPx()
                    },
                )
            }
        }

        1 -> {
            // Whisper-small institutional micro-text collage across J&K universities & boards
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(tileShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF272275), Color(0xFF4C42D6)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = counterRotation - 7f }
                        .padding(horizontal = 3.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MICRO_INSTITUTION_LINES.forEach { (line, alphaVal) ->
                        Text(
                            text = line,
                            fontSize = 5.4.sp,
                            lineHeight = 6.4.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = alphaVal),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        else -> {
            val (gradient, icon) = when (tileIdx) {
                2 -> listOf(Color(0xFF0C5E3A), Color(0xFF20A76C)) to Icons.Rounded.Description
                3 -> listOf(Color(0xFFB54D05), Color(0xFFF0871D)) to Icons.Rounded.EventAvailable
                else -> listOf(Color(0xFF10469E), Color(0xFF2B7FFF)) to Icons.Rounded.VerifiedUser
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(tileShape)
                    .background(Brush.linearGradient(colors = gradient)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(40.dp)
                        .graphicsLayer { rotationZ = counterRotation },
                )
            }
        }
    }
}

@Composable
private fun ArchitecturalScannerStage(reducedMotion: Boolean) {
    val colors = SunehaDesign.colors
    var targetIdx by remember { mutableIntStateOf(1) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        while (true) {
            delay(2300L)
            targetIdx = (targetIdx + 1) % SCAN_BUILDING_NODES.size
        }
    }

    val targetNode = SCAN_BUILDING_NODES[targetIdx]
    val lensAnimSpec = if (reducedMotion) {
        tween<Float>(0)
    } else {
        spring(dampingRatio = 0.82f, stiffness = 95f)
    }
    val lensXFrac by animateFloatAsState(targetNode.xFrac, lensAnimSpec, label = "lensX")
    val lensYFrac by animateFloatAsState(targetNode.yFrac, lensAnimSpec, label = "lensY")
    val isLocked = hypot(targetNode.xFrac - lensXFrac, targetNode.yFrac - lensYFrac) < 0.025f

    val infinite = rememberInfiniteTransition(label = "scannerMotion")
    val sweepFrac by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lensSweep",
    )
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lensSpinner",
    )
    val radarFrac by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lensRadar",
    )

    val cardBg = if (colors.isDark) Color(0xFF0A0E1B) else Color(0xFFEAEFF8)
    val baseFill = if (colors.isDark) Color(0xFF162244) else Color(0xFFD7E1F5)
    val baseStroke = if (colors.isDark) Color(0xFF3E5CA6) else Color(0xFF8CA4D4)
    val lensBg = if (colors.isDark) Color(0xF00D152E) else Color(0xEDF6F8FF)
    val lensFill = colors.selectedSoftBg
    val lensIconStroke = if (colors.isDark) Color.White else colors.selectedBg
    val accent = colors.selectedBg

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cardBg,
            border = BorderStroke(1.dp, colors.hairline),
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { tapOffset ->
                            val tx = tapOffset.x / size.width.coerceAtLeast(1)
                            val ty = tapOffset.y / size.height.coerceAtLeast(1)
                            val nearest = SCAN_BUILDING_NODES.indices.minByOrNull { idx ->
                                val node = SCAN_BUILDING_NODES[idx]
                                hypot(node.xFrac - tx, node.yFrac - ty)
                            }
                            if (nearest != null) targetIdx = nearest
                        }
                    },
            ) {
                // 1) Base architectural blueprint grid & muted building silhouettes
                drawBlueprintGrid(accent.copy(alpha = 0.09f))
                drawBuildingArcs(accent.copy(alpha = 0.18f), dashed = true)
                SCAN_BUILDING_NODES.forEach { node ->
                    val center = Offset(size.width * node.xFrac, size.height * node.yFrac)
                    drawBuildingTile(
                        center = center,
                        tileFill = baseFill,
                        tileStroke = baseStroke.copy(alpha = 0.6f),
                        iconStroke = baseStroke,
                        highlighted = false,
                    )
                }

                // 2) Optical Magnifying Glass Lens (1.48x real geometric magnification!)
                val lensCenter = Offset(size.width * lensXFrac, size.height * lensYFrac)
                val lensRadius = 46.dp.toPx()

                // Angled metallic magnifier handle (45deg bottom-right)
                val handleStart = Offset(
                    lensCenter.x + lensRadius * 0.72f,
                    lensCenter.y + lensRadius * 0.72f,
                )
                val handleEnd = Offset(
                    lensCenter.x + lensRadius * 1.24f,
                    lensCenter.y + lensRadius * 1.24f,
                )
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF5D6885), Color(0xFFD0D8EC), Color(0xFF5D6885)),
                        start = handleStart,
                        end = handleEnd,
                    ),
                    start = handleStart,
                    end = handleEnd,
                    strokeWidth = 9.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                val lensOvalPath = Path().apply {
                    addOval(Rect(center = lensCenter, radius = lensRadius))
                }

                clipPath(lensOvalPath) {
                    drawRect(color = lensBg)

                    // Magnified 1.48x illuminated buildings & grid inside loupe
                    scale(scaleX = 1.48f, scaleY = 1.48f, pivot = lensCenter) {
                        drawBlueprintGrid(accent.copy(alpha = 0.14f))
                        drawBuildingArcs(accent.copy(alpha = 0.42f), dashed = false)
                        SCAN_BUILDING_NODES.forEach { node ->
                            val center = Offset(size.width * node.xFrac, size.height * node.yFrac)
                            drawBuildingTile(
                                center = center,
                                tileFill = lensFill,
                                tileStroke = accent,
                                iconStroke = lensIconStroke,
                                highlighted = true,
                            )
                        }
                    }

                    // Horizontal scan shimmer beam
                    if (!reducedMotion) {
                        val beamY = lensCenter.y + sweepFrac * lensRadius
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.55f),
                                    Color.Transparent,
                                ),
                                startY = beamY - 9.dp.toPx(),
                                endY = beamY + 9.dp.toPx(),
                            ),
                            topLeft = Offset(lensCenter.x - lensRadius, beamY - 9.dp.toPx()),
                            size = Size(lensRadius * 2f, 18.dp.toPx()),
                        )
                    }

                    // Orbiting search spinner while moving -> locked Material You radar pulse on arrival
                    if (!reducedMotion) {
                        if (!isLocked) {
                            val arcRadius = 15.dp.toPx()
                            drawArc(
                                color = accent,
                                startAngle = spinDeg,
                                sweepAngle = 115f,
                                useCenter = false,
                                topLeft = Offset(lensCenter.x - arcRadius, lensCenter.y - arcRadius),
                                size = Size(arcRadius * 2f, arcRadius * 2f),
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                            )
                        } else {
                            val r1 = (10f + radarFrac * 34f).dp.toPx()
                            val r2Frac = (radarFrac + 0.5f) % 1f
                            val r2 = (10f + r2Frac * 34f).dp.toPx()
                            drawCircle(
                                color = accent.copy(alpha = (1f - radarFrac) * 0.7f),
                                radius = r1,
                                center = lensCenter,
                                style = Stroke(width = 1.6.dp.toPx()),
                            )
                            drawCircle(
                                color = accent.copy(alpha = (1f - r2Frac) * 0.65f),
                                radius = r2,
                                center = lensCenter,
                                style = Stroke(width = 1.6.dp.toPx()),
                            )
                        }
                    }

                    // Curved glass specular highlight
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.26f), Color.Transparent),
                            center = Offset(lensCenter.x - lensRadius * 0.35f, lensCenter.y - lensRadius * 0.38f),
                            radius = lensRadius * 0.85f,
                        ),
                        radius = lensRadius,
                        center = lensCenter,
                    )
                }

                // Crisp loupe glass rim
                drawCircle(
                    color = accent.copy(alpha = 0.68f),
                    radius = lensRadius,
                    center = lensCenter,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Calm understated status pill (simply "Scanning…", no flashy board names)
        Surface(
            shape = CircleShape,
            color = colors.elevated,
            border = BorderStroke(1.dp, colors.hairline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.selectedBg),
                )
                Text(
                    text = "Scanning…",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
                )
            }
        }
    }
}

private fun DrawScope.drawBlueprintGrid(gridColor: Color) {
    val step = 22.dp.toPx()
    var x = step
    while (x < size.width) {
        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8.dp.toPx())
        x += step
    }
    var y = step
    while (y < size.height) {
        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8.dp.toPx())
        y += step
    }
}

private fun DrawScope.drawBuildingArcs(arcColor: Color, dashed: Boolean) {
    val stroke = Stroke(
        width = 1.3.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 10f)) else null,
    )
    val p0 = Offset(size.width * SCAN_BUILDING_NODES[0].xFrac, size.height * SCAN_BUILDING_NODES[0].yFrac)
    val p1 = Offset(size.width * SCAN_BUILDING_NODES[1].xFrac, size.height * SCAN_BUILDING_NODES[1].yFrac)
    val p2 = Offset(size.width * SCAN_BUILDING_NODES[2].xFrac, size.height * SCAN_BUILDING_NODES[2].yFrac)
    val p3 = Offset(size.width * SCAN_BUILDING_NODES[3].xFrac, size.height * SCAN_BUILDING_NODES[3].yFrac)
    val p4 = Offset(size.width * SCAN_BUILDING_NODES[4].xFrac, size.height * SCAN_BUILDING_NODES[4].yFrac)

    val topArc = Path().apply {
        moveTo(p0.x, p0.y)
        quadraticTo(size.width * 0.37f, p1.y, p1.x, p1.y)
        quadraticTo(size.width * 0.63f, p1.y, p2.x, p2.y)
    }
    val bottomArc = Path().apply {
        moveTo(p0.x, p0.y)
        quadraticTo(size.width * 0.28f, p3.y, p3.x, p3.y)
        lineTo(p4.x, p4.y)
        quadraticTo(size.width * 0.72f, p4.y, p2.x, p2.y)
    }
    drawPath(topArc, color = arcColor, style = stroke)
    drawPath(bottomArc, color = arcColor, style = stroke)
}

private fun DrawScope.drawBuildingTile(
    center: Offset,
    tileFill: Color,
    tileStroke: Color,
    iconStroke: Color,
    highlighted: Boolean,
) {
    val half = 21.dp.toPx()
    val corner = 12.dp.toPx()
    drawRoundRect(
        color = tileFill,
        topLeft = Offset(center.x - half, center.y - half),
        size = Size(half * 2f, half * 2f),
        cornerRadius = CornerRadius(corner, corner),
    )
    drawRoundRect(
        color = tileStroke,
        topLeft = Offset(center.x - half, center.y - half),
        size = Size(half * 2f, half * 2f),
        cornerRadius = CornerRadius(corner, corner),
        style = Stroke(width = if (highlighted) 1.6.dp.toPx() else 1.dp.toPx()),
    )

    val sw = if (highlighted) 1.7.dp.toPx() else 1.3.dp.toPx()
    val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val u = 1.dp.toPx()

    // Minimalist building vector icons centered at `center`
    when (
        SCAN_BUILDING_NODES.minByOrNull {
            hypot(size.width * it.xFrac - center.x, size.height * it.yFrac - center.y)
        }?.style ?: 0
    ) {
        0 -> {
            // Pillared Hall
            val roof = Path().apply {
                moveTo(center.x, center.y - 11f * u)
                lineTo(center.x - 11f * u, center.y - 4f * u)
                lineTo(center.x + 11f * u, center.y - 4f * u)
                close()
            }
            drawPath(roof, iconStroke, style = st)
            for (dx in listOf(-7.5f, -2.5f, 2.5f, 7.5f)) {
                drawLine(iconStroke, Offset(center.x + dx * u, center.y - 4f * u), Offset(center.x + dx * u, center.y + 8f * u), sw, StrokeCap.Round)
            }
            drawLine(iconStroke, Offset(center.x - 12f * u, center.y + 9.5f * u), Offset(center.x + 12f * u, center.y + 9.5f * u), sw, StrokeCap.Round)
        }
        1 -> {
            // Domed University
            drawLine(iconStroke, Offset(center.x, center.y - 12f * u), Offset(center.x, center.y - 9f * u), sw, StrokeCap.Round)
            drawArc(
                color = iconStroke,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(center.x - 6f * u, center.y - 9f * u),
                size = Size(12f * u, 12f * u),
                style = st,
            )
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x - 10f * u, center.y - 3f * u),
                size = Size(20f * u, 13f * u),
                cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
                style = st,
            )
            drawLine(iconStroke, Offset(center.x, center.y + 4f * u), Offset(center.x, center.y + 10f * u), sw, StrokeCap.Round)
        }
        2 -> {
            // Civic Block
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x - 6f * u, center.y - 10f * u),
                size = Size(12f * u, 4.5f * u),
                cornerRadius = CornerRadius(1f * u, 1f * u),
                style = st,
            )
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x - 11f * u, center.y - 5.5f * u),
                size = Size(22f * u, 15.5f * u),
                cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
                style = st,
            )
            drawLine(iconStroke, Offset(center.x - 7f * u, center.y - 1f * u), Offset(center.x - 4f * u, center.y - 1f * u), sw, StrokeCap.Round)
            drawLine(iconStroke, Offset(center.x + 4f * u, center.y - 1f * u), Offset(center.x + 7f * u, center.y - 1f * u), sw, StrokeCap.Round)
            drawLine(iconStroke, Offset(center.x, center.y + 4f * u), Offset(center.x, center.y + 10f * u), sw, StrokeCap.Round)
        }
        3 -> {
            // Modern Campus
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x - 10f * u, center.y - 9f * u),
                size = Size(11f * u, 19f * u),
                cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
                style = st,
            )
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x + 1f * u, center.y - 3f * u),
                size = Size(9f * u, 13f * u),
                cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
                style = st,
            )
            drawLine(iconStroke, Offset(center.x - 6.5f * u, center.y - 4f * u), Offset(center.x - 2.5f * u, center.y - 4f * u), sw, StrokeCap.Round)
            drawLine(iconStroke, Offset(center.x - 6.5f * u, center.y + 1f * u), Offset(center.x - 2.5f * u, center.y + 1f * u), sw, StrokeCap.Round)
        }
        else -> {
            // Archive / Library Hall
            val gable = Path().apply {
                moveTo(center.x - 11.5f * u, center.y - 3f * u)
                lineTo(center.x, center.y - 10.5f * u)
                lineTo(center.x + 11.5f * u, center.y - 3f * u)
            }
            drawPath(gable, iconStroke, style = st)
            drawRoundRect(
                color = iconStroke,
                topLeft = Offset(center.x - 9.5f * u, center.y - 3f * u),
                size = Size(19f * u, 13f * u),
                cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
                style = st,
            )
            for (dx in listOf(-4.5f, 0f, 4.5f)) {
                drawLine(iconStroke, Offset(center.x + dx * u, center.y + 1f * u), Offset(center.x + dx * u, center.y + 7f * u), sw, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun WebsitePickerBeaconStage(
    portals: List<PortalDisplayInfo>,
    mutedSites: Set<String>,
    reducedMotion: Boolean,
    onToggleSite: (String) -> Unit,
) {
    val colors = SunehaDesign.colors
    val infinite = rememberInfiniteTransition(label = "beaconPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beaconFrac",
    )
    val cardBg = if (colors.isDark) Color(0xFF0A0E1B) else Color(0xFFEAEFF8)
    val gridStroke = if (colors.isDark) Color(0xFF2E4888) else Color(0xFFA7BAE2)

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cardBg,
        border = BorderStroke(1.dp, colors.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .height(246.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Stylized vector grid lines + pulsing Material You radar beacon
            Canvas(modifier = Modifier.fillMaxSize()) {
                val lineColor = gridStroke.copy(alpha = 0.28f)
                for (i in 1..4) {
                    val y = size.height * (i * 0.2f)
                    drawLine(lineColor, Offset(0f, y + 12f), Offset(size.width, y - 12f), 1.dp.toPx())
                }
                for (i in 1..4) {
                    val x = size.width * (i * 0.22f)
                    drawLine(lineColor, Offset(x - 10f, 0f), Offset(x + 14f, size.height), 1.dp.toPx())
                }
                val accentRoute = Path().apply {
                    moveTo(0f, size.height * 0.82f)
                    quadraticTo(size.width * 0.5f, size.height * 0.42f, size.width, size.height * 0.12f)
                }
                drawPath(
                    path = accentRoute,
                    color = colors.selectedBg.copy(alpha = 0.35f),
                    style = Stroke(width = 2.dp.toPx()),
                )

                if (!reducedMotion) {
                    val beaconCenter = Offset(size.width * 0.5f, size.height * 0.36f)
                    for (offset in listOf(0f, 0.33f, 0.66f)) {
                        val f = (pulse + offset) % 1f
                        drawCircle(
                            color = colors.selectedBg.copy(alpha = (1f - f) * 0.62f),
                            radius = (22f + f * 48f).dp.toPx(),
                            center = beaconCenter,
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.selectedBg,
                        border = BorderStroke(3.dp, colors.elevated),
                        shadowElevation = 8.dp,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = colors.selectedInk,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }

                // Material You Website Subscription Buttons (2x2 grid for 4+ portals, single row for <=3)
                val visiblePortals = portals.take(4)
                val rows = if (visiblePortals.size >= 4) {
                    visiblePortals.chunked(2)
                } else {
                    listOf(visiblePortals)
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rows.forEach { rowPortals ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowPortals.forEach { portal ->
                                MaterialYouWebsiteButton(
                                    portal = portal,
                                    subscribed = portal.siteKey !in mutedSites,
                                    compact = true,
                                    onClick = { onToggleSite(portal.siteKey) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class GhostBadgeSpec(
    val icon: ImageVector,
    val alignment: Alignment,
    val offsetX: Int,
    val offsetY: Int,
    val rotation: Float,
    val alpha: Float,
)

private val SYMBOLIC_GHOST_BADGES = listOf(
    GhostBadgeSpec(Icons.Rounded.NotificationsActive, Alignment.TopStart, 18, 22, -12f, 0.32f),
    GhostBadgeSpec(Icons.Rounded.School, Alignment.TopEnd, -20, 18, 14f, 0.32f),
    GhostBadgeSpec(Icons.Rounded.Description, Alignment.BottomStart, 26, -30, 10f, 0.28f),
    GhostBadgeSpec(Icons.Rounded.CalendarMonth, Alignment.BottomEnd, -26, -30, -10f, 0.28f),
    GhostBadgeSpec(Icons.Rounded.Bookmark, Alignment.CenterStart, 8, -4, -7f, 0.22f),
    GhostBadgeSpec(Icons.Rounded.AccountBalance, Alignment.CenterEnd, -8, -4, 8f, 0.22f),
)

@Composable
private fun GleamingEmblemStage(
    cleanName: String,
    reducedMotion: Boolean,
) {
    val colors = SunehaDesign.colors
    val infinite = rememberInfiniteTransition(label = "emblemFloat")
    val floatY by infinite.animateFloat(
        initialValue = 0f,
        targetValue = if (reducedMotion) 0f else -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "emblemY",
    )

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // 6 neutral symbolic ghost badges (zero board acronyms!)
        SYMBOLIC_GHOST_BADGES.forEachIndexed { idx, spec ->
            val drift = if (idx % 2 == 0) floatY * 0.65f else -floatY * 0.65f
            Surface(
                shape = RoundedCornerShape(15.dp),
                color = colors.elevated,
                border = BorderStroke(1.dp, colors.hairline),
                modifier = Modifier
                    .align(spec.alignment)
                    .offset(x = spec.offsetX.dp, y = (spec.offsetY + drift).dp)
                    .size(42.dp)
                    .graphicsLayer {
                        rotationZ = spec.rotation
                        alpha = spec.alpha
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = colors.secondaryInk,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Gleaming Center New Suneha Kite Emblem with Periwinkle & Apricot Pearl Rim
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.graphicsLayer { translationY = floatY.dp.toPx() },
        ) {
            Box(
                modifier = Modifier
                    .shadow(
                        elevation = 20.dp,
                        shape = RoundedCornerShape(34.dp),
                        ambientColor = Color(0xFF4A68CA).copy(alpha = 0.45f),
                        spotColor = Color(0xFF4A68CA).copy(alpha = 0.50f),
                    )
                    .clip(RoundedCornerShape(34.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFFFE4D2),
                                Color(0xFF7697E3),
                                Color(0xFFF4CEB8),
                            ),
                        ),
                    )
                    .padding(3.5.dp),
            ) {
                SunehaLogoBadge(
                    size = 114.dp,
                    cornerRadius = 31.dp,
                    artworkScale = 1.44f,
                )
            }

            Surface(
                shape = CircleShape,
                color = colors.selectedSoftBg,
            ) {
                Text(
                    text = if (cleanName.isNotEmpty()) "Welcome aboard, $cleanName" else "Ready for your updates",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.selectedSoftInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}
