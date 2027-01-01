package `in`.suneha.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.rememberReducedMotion

enum class SunehaDockTab(val label: String) {
    HOME("Home"),
    DATES("Dates"),
    SAVED("Saved"),
    SETTINGS("Settings"),
}

@Composable
fun FloatingNavDock(
    selectedTab: SunehaDockTab,
    savedCount: Int,
    onSelectTab: (SunehaDockTab) -> Unit,
    hasUpdateAvailable: Boolean = false,
    toastMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    val reducedMotion = rememberReducedMotion()

    var retainedToast by remember { mutableStateOf("") }
    if (!toastMessage.isNullOrBlank()) {
        retainedToast = toastMessage
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Non-clickable bottom vertical gradient fade scrim behind the dock
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(76.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            colors.canvas.copy(alpha = 0.94f),
                            colors.canvas,
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // @UxDamini_ micro-toast pill above the dock
            val toastEnter = if (reducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 }
            }
            val toastExit = if (reducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 }
            }

            AnimatedVisibility(
                visible = !toastMessage.isNullOrBlank(),
                enter = toastEnter,
                exit = toastExit,
            ) {
                Surface(
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF191926),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    shadowElevation = 8.dp,
                ) {
                    Text(
                        text = retainedToast,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }

            // Centered floating capsule dock
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.dockBg,
                border = BorderStroke(1.dp, colors.hairline),
                shadowElevation = if (colors.isDark) 4.dp else 10.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SunehaDockTab.entries.forEach { tab ->
                        val isSelected = tab == selectedTab
                        val itemBg by animateColorAsState(
                            targetValue = if (isSelected) colors.selectedBg else Color.Transparent,
                            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 200),
                            label = "dockTabBg",
                        )
                        val itemFg by animateColorAsState(
                            targetValue = if (isSelected) colors.selectedInk else colors.secondaryInk,
                            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 200),
                            label = "dockTabFg",
                        )

                        val labelEnter = if (reducedMotion) {
                            EnterTransition.None
                        } else {
                            expandHorizontally(
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = 450f,
                                    visibilityThreshold = IntSize.VisibilityThreshold,
                                ),
                            ) + fadeIn(tween(170))
                        }
                        val labelExit = if (reducedMotion) {
                            ExitTransition.None
                        } else {
                            shrinkHorizontally() + fadeOut(tween(120))
                        }

                        Surface(
                            modifier = Modifier
                                .height(44.dp)
                                .widthIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .selectable(
                                    selected = isSelected,
                                    onClick = { onSelectTab(tab) },
                                    role = Role.Tab,
                                ),
                            shape = RoundedCornerShape(999.dp),
                            color = itemBg,
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = if (isSelected) 15.dp else 14.dp,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Box {
                                    Icon(
                                        imageVector = tab.icon(selected = isSelected),
                                        contentDescription = tab.label,
                                        tint = itemFg,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (tab == SunehaDockTab.SETTINGS && hasUpdateAvailable && !isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(colors.selectedBg),
                                        )
                                    }
                                }

                                AnimatedVisibility(
                                    visible = isSelected,
                                    enter = labelEnter,
                                    exit = labelExit,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.selectedInk,
                                            maxLines = 1,
                                        )
                                        if (tab == SunehaDockTab.SAVED && savedCount > 0) {
                                            Spacer(Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = colors.selectedInk.copy(alpha = 0.16f),
                                            ) {
                                                Text(
                                                    text = "$savedCount",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.selectedInk,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(
                                                        horizontal = 6.dp,
                                                        vertical = 1.dp,
                                                    ),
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
        }
    }
}

private fun SunehaDockTab.icon(selected: Boolean): ImageVector = when (this) {
    SunehaDockTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
    SunehaDockTab.DATES -> if (selected) Icons.Rounded.CalendarMonth else Icons.Outlined.CalendarMonth
    SunehaDockTab.SAVED -> if (selected) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder
    SunehaDockTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}
