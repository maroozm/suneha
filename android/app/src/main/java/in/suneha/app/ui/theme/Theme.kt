package `in`.suneha.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import `in`.suneha.app.data.store.ThemeMode

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFB7F34D),
    onPrimary = Color(0xFF142000),
    primaryContainer = Color(0xFF283B0B),
    onPrimaryContainer = Color(0xFFD7FF8E),
    secondary = Color(0xFFAE8CFF),
    onSecondary = Color(0xFF1D0D45),
    secondaryContainer = Color(0xFF2B1F4D),
    onSecondaryContainer = Color(0xFFE5DAFF),
    tertiary = Color(0xFF64B5F6),
    onTertiary = Color(0xFF00213D),
    background = Color(0xFF0C0E11),
    onBackground = Color(0xFFF2F4F7),
    surface = Color(0xFF0C0E11),
    onSurface = Color(0xFFF2F4F7),
    surfaceVariant = Color(0xFF1B1E24),
    onSurfaceVariant = Color(0xFFB0B7C3),
    surfaceContainerLowest = Color(0xFF07080A),
    surfaceContainerLow = Color(0xFF121418),
    surfaceContainer = Color(0xFF181B20),
    surfaceContainerHigh = Color(0xFF21252C),
    surfaceContainerHighest = Color(0xFF2A2F38),
    outline = Color(0xFF3A404B),
    outlineVariant = Color(0xFF252932),
)

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF3E6800),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCBFA74),
    onPrimaryContainer = Color(0xFF102000),
    secondary = Color(0xFF5D3FD3),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DDFF),
    onSecondaryContainer = Color(0xFF1B0062),
    tertiary = Color(0xFF0D5DA6),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF141619),
    surface = Color(0xFFF7F8FA),
    onSurface = Color(0xFF141619),
    surfaceVariant = Color(0xFFE6E9EF),
    onSurfaceVariant = Color(0xFF4B525E),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F2F6),
    surfaceContainerHigh = Color(0xFFE8EBF1),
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
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> FallbackDarkColors
        else -> FallbackLightColors
    }

    val colorScheme = if (isDark && amoledBlack) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF111216),
            surfaceContainer = Color(0xFF17191E),
            surfaceContainerHigh = Color(0xFF20232A),
            surfaceContainerHighest = Color(0xFF292D36),
        )
    } else {
        baseScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
