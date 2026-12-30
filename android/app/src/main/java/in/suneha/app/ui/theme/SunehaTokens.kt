package `in`.suneha.app.ui.theme

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext

@Immutable
data class SunehaColors(
    val isDark: Boolean,
    val canvas: Color,
    val elevated: Color,
    val subtle: Color,
    val hairline: Color,
    val ink: Color,
    val secondaryInk: Color,
    val mutedInk: Color,
    // Material You dynamic selection roles (wallpaper-driven when enabled)
    val selectedBg: Color,
    val selectedInk: Color,
    val selectedSoftBg: Color,
    val selectedSoftInk: Color,
    // Dashboard bento & grouped containers
    val bentoWashA: Color,
    val bentoWashB: Color,
    val groupedCardBg: Color,
    val groupedCardInk: Color,
    val dockBg: Color,
    // Distinct semantic calendar event roles
    val deadlineDot: Color,
    val deadlineTint: Color,
    val examDot: Color,
    val examTint: Color,
)

fun buildSunehaColors(
    isDark: Boolean,
    amoledBlack: Boolean,
    dynamicPrimary: Color,
    dynamicOnPrimary: Color,
    dynamicPrimaryContainer: Color,
    dynamicOnPrimaryContainer: Color,
    dynamicTertiaryContainer: Color,
): SunehaColors {
    if (!isDark) {
        val elevated = Color(0xFFFFFFFF)
        return SunehaColors(
            isDark = false,
            canvas = Color(0xFFF6F7F9),
            elevated = elevated,
            subtle = Color(0xFFECEEF3),
            hairline = Color(0xFFE4E7EE),
            ink = Color(0xFF1A192B),
            secondaryInk = Color(0xFF5A5F73),
            mutedInk = Color(0xFF8A90A3),
            selectedBg = dynamicPrimary,
            selectedInk = dynamicOnPrimary,
            selectedSoftBg = dynamicPrimaryContainer,
            selectedSoftInk = dynamicOnPrimaryContainer,
            bentoWashA = lerp(elevated, dynamicPrimaryContainer, 0.58f),
            bentoWashB = lerp(elevated, dynamicTertiaryContainer, 0.52f),
            groupedCardBg = Color(0xFFEBF1FF),
            groupedCardInk = Color(0xFF162A52),
            dockBg = Color(0xF5FFFFFF),
            deadlineDot = Color(0xFFE06D06),
            deadlineTint = Color(0xFFFFF2E2),
            examDot = Color(0xFF1D68E8),
            examTint = Color(0xFFE6F1FF),
        )
    }

    val canvas = if (amoledBlack) Color(0xFF000000) else Color(0xFF0D0F14)
    val elevated = if (amoledBlack) Color(0xFF101218) else Color(0xFF151821)
    val subtle = if (amoledBlack) Color(0xFF181B24) else Color(0xFF1D212E)
    val hairline = if (amoledBlack) Color(0xFF222633) else Color(0xFF252A38)

    return SunehaColors(
        isDark = true,
        canvas = canvas,
        elevated = elevated,
        subtle = subtle,
        hairline = hairline,
        ink = Color(0xFFF3F5F8),
        secondaryInk = Color(0xFF9CA4B8),
        mutedInk = Color(0xFF6B7387),
        selectedBg = dynamicPrimary,
        selectedInk = dynamicOnPrimary,
        selectedSoftBg = dynamicPrimaryContainer,
        selectedSoftInk = dynamicOnPrimaryContainer,
        bentoWashA = lerp(elevated, dynamicPrimaryContainer, 0.42f),
        bentoWashB = lerp(elevated, dynamicTertiaryContainer, 0.38f),
        groupedCardBg = Color(0xFF152036),
        groupedCardInk = Color(0xFFDCE8FF),
        dockBg = if (amoledBlack) Color(0xF511131A) else Color(0xF5161923),
        deadlineDot = Color(0xFFFFB547),
        deadlineTint = Color(0xFF2D2110),
        examDot = Color(0xFF6EB6FF),
        examTint = Color(0xFF13263E),
    )
}

val DefaultSunehaColors = buildSunehaColors(
    isDark = true,
    amoledBlack = false,
    dynamicPrimary = Color(0xFFB8B5FF),
    dynamicOnPrimary = Color(0xFF191366),
    dynamicPrimaryContainer = Color(0xFF2C2778),
    dynamicOnPrimaryContainer = Color(0xFFE5E3FF),
    dynamicTertiaryContainer = Color(0xFF1B3529),
)

val LocalSunehaColors = staticCompositionLocalOf { DefaultSunehaColors }

object SunehaDesign {
    val colors: SunehaColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSunehaColors.current
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
        scale == 0f
    }
}
