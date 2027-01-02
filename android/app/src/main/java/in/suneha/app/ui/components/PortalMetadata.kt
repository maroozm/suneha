package `in`.suneha.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.suneha.app.R
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.ui.theme.SunehaDesign
import java.net.URI
import java.util.Locale

data class PortalDisplayInfo(
    val siteKey: String,
    val label: String,
    val fullName: String,
    val domain: String,
)

object PortalCatalog {
    private val knownMetadata = mapOf(
        "jkssb" to PortalDisplayInfo(
            siteKey = "jkssb",
            label = "JKSSB",
            fullName = "J&K Services Selection Board",
            domain = "jkssb.nic.in",
        ),
        "jkpsc" to PortalDisplayInfo(
            siteKey = "jkpsc",
            label = "JKPSC",
            fullName = "J&K Public Service Commission",
            domain = "jkpsc.nic.in",
        ),
        "jkhed" to PortalDisplayInfo(
            siteKey = "jkhed",
            label = "JKHED",
            fullName = "J&K Higher Education Department",
            domain = "highereducation.jk.gov.in",
        ),
        "jksed" to PortalDisplayInfo(
            siteKey = "jksed",
            label = "JKSED",
            fullName = "J&K School Education Department",
            domain = "schooleducation.jk.gov.in",
        ),
    )

    fun resolvePortals(
        sources: List<OfficialSource>,
        extraSiteKeys: Collection<String> = emptyList(),
    ): List<PortalDisplayInfo> {
        val sourcesByKey = sources.groupBy { it.siteKey.trim().lowercase(Locale.ROOT) }
        val keys = buildList {
            addAll(UserPreferences.DEFAULT_KNOWN_SITES)
            addAll(sourcesByKey.keys)
            addAll(extraSiteKeys)
        }
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(
                compareBy<String> { key ->
                    when (key) {
                        FcmTopicManager.DEFAULT_SITE_KEY -> 0
                        "jkpsc" -> 1
                        "jkhed" -> 2
                        "jksed" -> 3
                        else -> 4
                    }
                }.thenBy { it },
            )

        return keys.map { key ->
            knownMetadata[key] ?: buildFallbackInfo(key, sourcesByKey[key].orEmpty())
        }
    }

    private fun buildFallbackInfo(
        siteKey: String,
        matchingSources: List<OfficialSource>,
    ): PortalDisplayInfo {
        val first = matchingSources.firstOrNull()
        val domain = first?.sourceUrl
            ?.let { raw -> runCatching { URI(raw).host?.removePrefix("www.") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
            ?: "$siteKey portal"
        val cleanName = first?.displayName
            ?.substringBefore("—")
            ?.substringBefore("-")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "${siteKey.uppercase(Locale.ROOT)} Official Portal"
        return PortalDisplayInfo(
            siteKey = siteKey,
            label = siteKey.uppercase(Locale.ROOT),
            fullName = cleanName,
            domain = domain,
        )
    }
}

@Composable
fun SunehaLogoBadge(
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    artworkScale: Float = 1.42f,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_background),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .scale(artworkScale),
        )
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = "JKettilah icon",
            modifier = Modifier
                .fillMaxSize()
                .scale(artworkScale),
        )
    }
}

/**
 * Tactile Material You website subscription button used in Settings and Intro Scene 3.
 * Uses [SunehaDesign.colors.selectedBg] / [SunehaDesign.colors.selectedSoftBg], which are
 * backed by Android 12+ Material You dynamic color schemes when enabled.
 */
@Composable
fun MaterialYouWebsiteButton(
    portal: PortalDisplayInfo,
    subscribed: Boolean,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "websiteButtonScale",
    )

    val active = subscribed && enabled
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            if (compact) colors.selectedBg else colors.selectedSoftBg
        } else {
            if (compact) colors.elevated else colors.subtle
        },
        animationSpec = tween(220),
        label = "websiteButtonBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) colors.selectedBg else colors.hairline,
        animationSpec = tween(220),
        label = "websiteButtonBorder",
    )
    val titleColor by animateColorAsState(
        targetValue = if (active) {
            if (compact) colors.selectedInk else colors.selectedSoftInk
        } else {
            colors.ink
        },
        animationSpec = tween(220),
        label = "websiteButtonTitle",
    )
    val subtitleColor by animateColorAsState(
        targetValue = if (active && compact) {
            colors.selectedInk.copy(alpha = 0.82f)
        } else {
            colors.secondaryInk
        },
        animationSpec = tween(220),
        label = "websiteButtonSub",
    )

    Surface(
        shape = RoundedCornerShape(if (compact) 18.dp else 18.dp),
        color = containerColor,
        border = BorderStroke(if (active) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        if (compact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = portal.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = if (active) Icons.Rounded.Check else Icons.Rounded.Add,
                        contentDescription = null,
                        tint = titleColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = portal.domain,
                    style = MaterialTheme.typography.labelSmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = portal.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = titleColor,
                            maxLines = 1,
                        )
                        Text(
                            text = "· ${portal.domain}",
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = portal.fullName,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = if (active) colors.selectedBg else colors.elevated,
                    border = if (active) null else BorderStroke(1.dp, colors.hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (active) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.selectedInk,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = if (active) "Subscribed" else "Subscribe",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) colors.selectedInk else colors.secondaryInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NoSubscribedWebsitesCard(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.elevated,
        border = BorderStroke(1.dp, colors.hairline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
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
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = colors.selectedSoftInk,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "No websites selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Subscribe to JKSSB, JKPSC, or other official websites in Settings to see notices and schedules.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryInk,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = CircleShape,
                color = colors.selectedBg,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSettings),
            ) {
                Text(
                    text = "Open Settings",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.selectedInk,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }
    }
}
