package `in`.suneha.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.rememberReducedMotion

@Composable
fun SkeletonNoticeRows(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val colors = SunehaDesign.colors
    val reducedMotion = rememberReducedMotion()

    val pulseAlpha = if (reducedMotion) {
        0.65f
    } else {
        val transition = rememberInfiniteTransition(label = "skeletonPulse")
        val animatedAlpha by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonAlpha",
        )
        animatedAlpha
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(count.coerceAtLeast(1)) { index ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = pulseAlpha },
                shape = RoundedCornerShape(20.dp),
                color = colors.elevated,
                border = BorderStroke(1.dp, colors.hairline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 38dp squircle placeholder matching ExpandableNoticeCard
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.subtle),
                    )

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (index % 2 == 0) 0.90f else 0.80f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.subtle),
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (index % 3 == 0) 0.56f else 0.42f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.subtle),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(15.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(colors.subtle),
                            )
                            Box(
                                modifier = Modifier
                                    .width(92.dp)
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(colors.subtle),
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(colors.subtle),
                    )
                }
            }
        }
    }
}
