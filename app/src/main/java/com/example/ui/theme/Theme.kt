package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}

@Immutable
data class MagicTunnelColors(
    val emerald: Color,
    val emeraldContainer: Color,
    val amber: Color,
    val amberContainer: Color,
    val rose: Color,
    val roseContainer: Color,
    val border: Color,
    val mutedText: Color,
    val isDark: Boolean,
)

private val DarkExtendedColors = MagicTunnelColors(
    emerald = SignalEmerald,
    emeraldContainer = SignalEmeraldContainer,
    amber = SignalAmber,
    amberContainer = SignalAmberContainer,
    rose = SignalRose,
    roseContainer = SignalRoseContainer,
    border = ObsidianBorder,
    mutedText = TextMutedDark,
    isDark = true,
)

private val LightExtendedColors = MagicTunnelColors(
    emerald = Color(0xFF059669),
    emeraldContainer = Color(0xFFD1FAE5),
    amber = Color(0xFFD97706),
    amberContainer = Color(0xFFFEF3C7),
    rose = Color(0xFFE11D48),
    roseContainer = Color(0xFFFFE4E6),
    border = CloudBorder,
    mutedText = TextMutedLight,
    isDark = false,
)

val LocalMagicColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = ObsidianBackground,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanPulse,
    secondary = IndigoElectric,
    onSecondary = ObsidianBackground,
    secondaryContainer = IndigoContainer,
    onSecondaryContainer = IndigoElectric,
    tertiary = SignalEmerald,
    onTertiary = ObsidianBackground,
    background = ObsidianBackground,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF212C40),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1D283A),
    error = SignalRose,
    onError = Color.White,
    errorContainer = SignalRoseContainer,
    onErrorContainer = SignalRose,
)

private val LightColorScheme = lightColorScheme(
    primary = CyanDeep,
    onPrimary = Color.White,
    primaryContainer = CyanDeepContainer,
    onPrimaryContainer = Color(0xFF0E7490),
    secondary = IndigoDeep,
    onSecondary = Color.White,
    secondaryContainer = IndigoDeepContainer,
    onSecondaryContainer = IndigoDeep,
    tertiary = Color(0xFF059669),
    onTertiary = Color.White,
    background = CloudBackground,
    onBackground = TextPrimaryLight,
    surface = CloudSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = CloudSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = CloudSurface,
    surfaceContainerLow = CloudBackground,
    surfaceContainer = CloudSurface,
    surfaceContainerHigh = CloudSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDFE7F2),
    outline = CloudBorder,
    outlineVariant = Color(0xFFE5ECF5),
    error = Color(0xFFE11D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFFBE123C),
)

private val MagicShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MagicTunnelTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDark
                    isAppearanceLightNavigationBars = !useDark
                }
            }
        }
    }

    CompositionLocalProvider(LocalMagicColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = MagicShapes,
            content = content,
        )
    }
}
