package `in`.suneha.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import `in`.suneha.app.data.store.ThemeMode

// Mobile UI typography hierarchy calibrated to @adriankuleszo's mobile font-size standards
private val SunehaTypography = Typography(
    // Slide 02: Large Page Title & Hero Bento Numerals (24-28sp Medium-Bold)
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    // Slide 03: Centered Toolbar & Modal Title (15-17sp Medium-SemiBold)
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.15).sp,
    ),
    // Section Headers (16sp SemiBold)
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp,
    ),
    // Slide 05: List View Item Main Title (14-15sp SemiBold)
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 19.5.sp,
        letterSpacing = (-0.05).sp,
    ),
    // Slide 04: Primary Body Copy (14-16sp Regular-Medium)
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.5.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.5.sp,
        letterSpacing = 0.sp,
    ),
    // Slide 05: List View Item Secondary Metadata (12-13sp Regular, tabular numerals)
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    // Slide 08: Primary Button Text (15-17sp Medium-Bold)
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    // Compact Segment & Action Pill Text (12.5sp Medium)
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 16.5.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    // Slide 06 & 07: Tertiary Captions, Source Tags & Tab Labels (11-12sp floor)
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
)

private val AirformFallbackDark = darkColorScheme(
    primary = Color(0xFFB8B5FF),
    onPrimary = Color(0xFF191366),
    primaryContainer = Color(0xFF2C2778),
    onPrimaryContainer = Color(0xFFE5E3FF),
    secondary = Color(0xFF8FD8B5),
    onSecondary = Color(0xFF073521),
    secondaryContainer = Color(0xFF163828),
    onSecondaryContainer = Color(0xFFD2F7E3),
    tertiary = Color(0xFF78BDFE),
    onTertiary = Color(0xFF072748),
    tertiaryContainer = Color(0xFF173427),
    onTertiaryContainer = Color(0xFFD9F7E6),
)

private val AirformFallbackLight = lightColorScheme(
    primary = Color(0xFF3F37C9),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE5E4FF),
    onPrimaryContainer = Color(0xFF17115E),
    secondary = Color(0xFF156D43),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCF6E6),
    onSecondaryContainer = Color(0xFF072E1B),
    tertiary = Color(0xFF0F5CA8),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE5F3D8),
    onTertiaryContainer = Color(0xFF172C0B),
)

@Composable
fun SunehaTheme(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    amoledBlack: Boolean,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val context = LocalContext.current
    val accentScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> AirformFallbackDark
        else -> AirformFallbackLight
    }

    val sunehaColors = buildSunehaColors(
        isDark = isDark,
        amoledBlack = amoledBlack,
        dynamicPrimary = accentScheme.primary,
        dynamicOnPrimary = accentScheme.onPrimary,
        dynamicPrimaryContainer = accentScheme.primaryContainer,
        dynamicOnPrimaryContainer = accentScheme.onPrimaryContainer,
        dynamicTertiaryContainer = accentScheme.tertiaryContainer,
    )

    // Keep architectural neutral canvases clean while letting Material You drive primary/selection roles
    val materialScheme = accentScheme.copy(
        background = sunehaColors.canvas,
        onBackground = sunehaColors.ink,
        surface = sunehaColors.canvas,
        onSurface = sunehaColors.ink,
        surfaceVariant = sunehaColors.subtle,
        onSurfaceVariant = sunehaColors.secondaryInk,
        surfaceContainerLowest = sunehaColors.canvas,
        surfaceContainerLow = sunehaColors.elevated,
        surfaceContainer = sunehaColors.elevated,
        surfaceContainerHigh = sunehaColors.subtle,
        surfaceContainerHighest = sunehaColors.subtle,
        outline = sunehaColors.hairline,
        outlineVariant = sunehaColors.hairline,
    )

    CompositionLocalProvider(LocalSunehaColors provides sunehaColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = SunehaTypography,
            content = content,
        )
    }
}
