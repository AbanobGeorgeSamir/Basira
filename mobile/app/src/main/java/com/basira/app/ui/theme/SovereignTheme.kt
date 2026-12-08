package com.basira.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * "Tactile Sovereign" Emerald & Gold High-Contrast Design System.
 * Engineered for WCAG AAA/AA >= 4.5:1 text legibility and low-vision accessibility
 * in both light and dark modes.
 */
object SovereignPalette {
    // Light Theme (Warm Ivory + Deep Sovereign Emerald + Burnished Gold)
    val LightPrimary = Color(0xFF0B4F3A)         // 9.4:1 contrast on white
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryContainer = Color(0xFFD2EFE3)
    val LightOnPrimaryContainer = Color(0xFF04261B)
    val LightSecondary = Color(0xFF8C5E00)       // 5.5:1 contrast on white
    val LightOnSecondary = Color(0xFFFFFFFF)
    val LightSecondaryContainer = Color(0xFFFBE9BE)
    val LightOnSecondaryContainer = Color(0xFF2B1B00)
    val LightBackground = Color(0xFFF6F7F3)
    val LightOnBackground = Color(0xFF0E1C17)    // >15:1 contrast
    val LightSurface = Color(0xFFFFFFFF)
    val LightOnSurface = Color(0xFF0E1C17)
    val LightSurfaceVariant = Color(0xFFE6EFEA)
    val LightOnSurfaceVariant = Color(0xFF334A40) // >8.0:1 contrast
    val LightOutline = Color(0xFF6B8076)
    val LightError = Color(0xFFB3261E)           // >6.0:1 contrast
    val LightOnError = Color(0xFFFFFFFF)

    // Dark Theme (Obsidian Emerald + Luminous Mint Emerald + Sovereign Gold)
    val DarkPrimary = Color(0xFF34D399)          // 10.8:1 on #07130F
    val DarkOnPrimary = Color(0xFF032318)
    val DarkPrimaryContainer = Color(0xFF0E4432)
    val DarkOnPrimaryContainer = Color(0xFFD5F5E7)
    val DarkSecondary = Color(0xFFF2C94C)        // 12.1:1 on #07130F
    val DarkOnSecondary = Color(0xFF221700)
    val DarkSecondaryContainer = Color(0xFF473400)
    val DarkOnSecondaryContainer = Color(0xFFFFEBA8)
    val DarkBackground = Color(0xFF07130F)
    val DarkOnBackground = Color(0xFFF2F7F4)
    val DarkSurface = Color(0xFF0E201A)
    val DarkOnSurface = Color(0xFFF2F7F4)
    val DarkSurfaceVariant = Color(0xFF173128)
    val DarkOnSurfaceVariant = Color(0xFFB7CCC2)
    val DarkOutline = Color(0xFF4C6B5E)
    val DarkError = Color(0xFFFF8A80)
    val DarkOnError = Color(0xFF3B0805)

    // Tactile Accent Constants (used on dark camera overlay)
    val ViewfinderGold = Color(0xFFF2C94C)
    val LiveBadgeRed = Color(0xFFD92D20)
    val SuccessEmerald = Color(0xFF0F7A52)
}

private val LightColors = lightColorScheme(
    primary = SovereignPalette.LightPrimary,
    onPrimary = SovereignPalette.LightOnPrimary,
    primaryContainer = SovereignPalette.LightPrimaryContainer,
    onPrimaryContainer = SovereignPalette.LightOnPrimaryContainer,
    secondary = SovereignPalette.LightSecondary,
    onSecondary = SovereignPalette.LightOnSecondary,
    secondaryContainer = SovereignPalette.LightSecondaryContainer,
    onSecondaryContainer = SovereignPalette.LightOnSecondaryContainer,
    background = SovereignPalette.LightBackground,
    onBackground = SovereignPalette.LightOnBackground,
    surface = SovereignPalette.LightSurface,
    onSurface = SovereignPalette.LightOnSurface,
    surfaceVariant = SovereignPalette.LightSurfaceVariant,
    onSurfaceVariant = SovereignPalette.LightOnSurfaceVariant,
    outline = SovereignPalette.LightOutline,
    error = SovereignPalette.LightError,
    onError = SovereignPalette.LightOnError
)

private val DarkColors = darkColorScheme(
    primary = SovereignPalette.DarkPrimary,
    onPrimary = SovereignPalette.DarkOnPrimary,
    primaryContainer = SovereignPalette.DarkPrimaryContainer,
    onPrimaryContainer = SovereignPalette.DarkOnPrimaryContainer,
    secondary = SovereignPalette.DarkSecondary,
    onSecondary = SovereignPalette.DarkOnSecondary,
    secondaryContainer = SovereignPalette.DarkSecondaryContainer,
    onSecondaryContainer = SovereignPalette.DarkOnSecondaryContainer,
    background = SovereignPalette.DarkBackground,
    onBackground = SovereignPalette.DarkOnBackground,
    surface = SovereignPalette.DarkSurface,
    onSurface = SovereignPalette.DarkOnSurface,
    surfaceVariant = SovereignPalette.DarkSurfaceVariant,
    onSurfaceVariant = SovereignPalette.DarkOnSurfaceVariant,
    outline = SovereignPalette.DarkOutline,
    error = SovereignPalette.DarkError,
    onError = SovereignPalette.DarkOnError
)

private val SovereignTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold),
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
)

@Composable
fun TactileSovereignTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SovereignTypography,
        content = content
    )
}
