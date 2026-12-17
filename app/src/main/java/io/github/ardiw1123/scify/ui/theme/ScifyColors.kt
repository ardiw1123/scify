package io.github.ardiw1123.scify.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ScifyExtendedColors(
    val primaryText: Color,
    val adAmberFill: Color,
    val onAdAmber: Color,
    val adAmberContainer: Color,
    val adAmberText: Color,
    val errorFill: Color,
    val onError: Color,
    val errorContainer: Color,
    val errorText: Color,
    val outlinePrimary: Color,
    val outlineSubtle: Color,
    val isDark: Boolean,
)

private val DarkBackground = Color(0xFF0B0D0C)
private val DarkOnBackground = Color(0xFFF3F6F4)
private val DarkSurface = Color(0xFF151917)
private val DarkOnSurface = Color(0xFFF3F6F4)
private val DarkSurfaceContainerHigh = Color(0xFF1E2420)
private val DarkOnSurfaceVariant = Color(0xFFA6B2AA)
private val DarkPrimary = Color(0xFF1DB954)
private val DarkOnPrimary = Color(0xFF041409)
private val DarkPrimaryText = Color(0xFF1ED760)
private val DarkAdAmberFill = Color(0xFFF5B82E)
private val DarkOnAdAmber = Color(0xFF1F1400)
private val DarkAdAmberContainer = Color(0xFF151917)
private val DarkAdAmberText = Color(0xFFF5B82E)
private val DarkErrorFill = Color(0xFFF87171)
private val DarkOnError = Color(0xFF2B0707)
private val DarkErrorContainer = Color(0xFF151917)
private val DarkErrorText = Color(0xFFFCA5A5)
private val DarkOutlinePrimary = Color(0xFF637368)
private val DarkOutlineSubtle = Color(0xFF637368)

private val LightBackground = Color(0xFFF4F6F4)
private val LightOnBackground = Color(0xFF0D120F)
private val LightSurface = Color(0xFFFFFFFF)
private val LightOnSurface = Color(0xFF0D120F)
private val LightSurfaceContainerHigh = Color(0xFFE7ECE9)
private val LightOnSurfaceVariant = Color(0xFF4A564E)
private val LightPrimary = Color(0xFF1DB954)
private val LightOnPrimary = Color(0xFF041409)
private val LightPrimaryText = Color(0xFF117A37)
private val LightAdAmberFill = Color(0xFFB45309)
private val LightOnAdAmber = Color(0xFFFFFFFF)
private val LightAdAmberContainer = Color(0xFFFEF3C7)
private val LightAdAmberText = Color(0xFF92400E)
private val LightErrorFill = Color(0xFFC81E1E)
private val LightOnError = Color(0xFFFFFFFF)
private val LightErrorContainer = Color(0xFFFEE2E2)
private val LightErrorText = Color(0xFFB91C1C)
private val LightOutlinePrimary = Color(0xFF121714)
private val LightOutlineSubtle = Color(0xFF59665E)

val ScifyDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkSurfaceContainerHigh,
    onPrimaryContainer = DarkPrimaryText,
    secondary = DarkSurfaceContainerHigh,
    onSecondary = DarkOnSurface,
    secondaryContainer = DarkSurfaceContainerHigh,
    onSecondaryContainer = DarkOnSurface,
    tertiary = DarkAdAmberFill,
    onTertiary = DarkOnAdAmber,
    tertiaryContainer = DarkAdAmberContainer,
    onTertiaryContainer = DarkAdAmberText,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHigh,
    error = DarkErrorFill,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkErrorText,
    outline = DarkOutlinePrimary,
    outlineVariant = DarkOutlineSubtle,
)

val ScifyLightColorScheme: ColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightSurfaceContainerHigh,
    onPrimaryContainer = LightPrimaryText,
    secondary = LightSurfaceContainerHigh,
    onSecondary = LightOnSurface,
    secondaryContainer = LightSurfaceContainerHigh,
    onSecondaryContainer = LightOnSurface,
    tertiary = LightAdAmberFill,
    onTertiary = LightOnAdAmber,
    tertiaryContainer = LightAdAmberContainer,
    onTertiaryContainer = LightAdAmberText,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHigh,
    error = LightErrorFill,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightErrorText,
    outline = LightOutlinePrimary,
    outlineVariant = LightOutlineSubtle,
)

val ScifyDarkExtendedColors = ScifyExtendedColors(
    primaryText = DarkPrimaryText,
    adAmberFill = DarkAdAmberFill,
    onAdAmber = DarkOnAdAmber,
    adAmberContainer = DarkAdAmberContainer,
    adAmberText = DarkAdAmberText,
    errorFill = DarkErrorFill,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    errorText = DarkErrorText,
    outlinePrimary = DarkOutlinePrimary,
    outlineSubtle = DarkOutlineSubtle,
    isDark = true,
)

val ScifyLightExtendedColors = ScifyExtendedColors(
    primaryText = LightPrimaryText,
    adAmberFill = LightAdAmberFill,
    onAdAmber = LightOnAdAmber,
    adAmberContainer = LightAdAmberContainer,
    adAmberText = LightAdAmberText,
    errorFill = LightErrorFill,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    errorText = LightErrorText,
    outlinePrimary = LightOutlinePrimary,
    outlineSubtle = LightOutlineSubtle,
    isDark = false,
)

val LocalScifyColors = staticCompositionLocalOf { ScifyDarkExtendedColors }
