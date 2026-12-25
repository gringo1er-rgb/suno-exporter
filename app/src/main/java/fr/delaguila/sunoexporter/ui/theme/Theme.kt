package fr.delaguila.sunoexporter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.delaguila.sunoexporter.ThemeMode

private val StudioDarkColors = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF1E0B4B),
    primaryContainer = Color(0xFF3B1E8A),
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = Color(0xFFF472B6),
    onSecondary = Color(0xFF430A2B),
    secondaryContainer = Color(0xFF5C1B43),
    onSecondaryContainer = Color(0xFFFCE7F3),
    tertiary = Color(0xFFFB923C),
    onTertiary = Color(0xFF431407),
    tertiaryContainer = Color(0xFF5A2B0E),
    onTertiaryContainer = Color(0xFFFFEDD5),
    background = Color(0xFF0B0914),
    onBackground = Color(0xFFF4F1FC),
    surface = Color(0xFF110E1D),
    onSurface = Color(0xFFF4F1FC),
    surfaceVariant = Color(0xFF211C36),
    onSurfaceVariant = Color(0xFFB5AEC9),
    surfaceContainerLowest = Color(0xFF08060F),
    surfaceContainerLow = Color(0xFF161226),
    surfaceContainer = Color(0xFF1C1730),
    surfaceContainerHigh = Color(0xFF251F3D),
    surfaceContainerHighest = Color(0xFF2F284D),
    outline = Color(0xFF473E66),
    outlineVariant = Color(0xFF2B2544),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

private val StudioLightColors = lightColorScheme(
    primary = Color(0xFF6D28D9),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF2E1065),
    secondary = Color(0xFFDB2777),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFCE7F3),
    onSecondaryContainer = Color(0xFF500724),
    tertiary = Color(0xFFEA580C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFEDD5),
    onTertiaryContainer = Color(0xFF431407),
    background = Color(0xFFF7F5FD),
    onBackground = Color(0xFF171226),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171226),
    surfaceVariant = Color(0xFFECE7F8),
    onSurfaceVariant = Color(0xFF585073),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3EFFB),
    surfaceContainer = Color(0xFFECE7F8),
    surfaceContainerHigh = Color(0xFFE4DDF4),
    surfaceContainerHighest = Color(0xFFDBD2F0),
    outline = Color(0xFF8B80AD),
    outlineVariant = Color(0xFFD8D0EC),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

@Immutable
data class SunoExtendedColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val badgeM4a: Color,
    val badgeMp3: Color,
    val badgeTxt: Color,
    val gradientStart: Color,
    val gradientEnd: Color
)

private val DarkExtended = SunoExtendedColors(
    success = Color(0xFF34D399),
    successContainer = Color(0xFF064E3B),
    onSuccessContainer = Color(0xFFD1FAE5),
    badgeM4a = Color(0xFFFBBF24),
    badgeMp3 = Color(0xFF34D399),
    badgeTxt = Color(0xFF38BDF8),
    gradientStart = Color(0xFF7C3AED),
    gradientEnd = Color(0xFFDB2777)
)

private val LightExtended = SunoExtendedColors(
    success = Color(0xFF059669),
    successContainer = Color(0xFFD1FAE5),
    onSuccessContainer = Color(0xFF065F46),
    badgeM4a = Color(0xFFD97706),
    badgeMp3 = Color(0xFF059669),
    badgeTxt = Color(0xFF0284C7),
    gradientStart = Color(0xFF6D28D9),
    gradientEnd = Color(0xFFEC4899)
)

val LocalSunoColors = staticCompositionLocalOf { DarkExtended }

private val SunoTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun SunoExporterTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (darkTheme) StudioDarkColors else StudioLightColors
    val extended = if (darkTheme) DarkExtended else LightExtended

    CompositionLocalProvider(LocalSunoColors provides extended) {
        MaterialTheme(
            colorScheme = colors,
            typography = SunoTypography,
            content = content
        )
    }
}
