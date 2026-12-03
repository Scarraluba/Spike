package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.local.ThemePreference

@Immutable
data class TerminalPalette(
    val boomBull: Color,
    val boomContainer: Color,
    val crashBear: Color,
    val crashContainer: Color,
    val alertAmber: Color,
    val alertContainer: Color,
    val supportLine: Color,
    val resistanceLine: Color,
    val gridLine: Color,
    val crosshair: Color,
    val elevatedCard: Color
)

val LocalTerminalPalette = staticCompositionLocalOf {
    TerminalPalette(
        boomBull = BoomEmerald,
        boomContainer = BoomEmeraldMuted,
        crashBear = CrashCrimson,
        crashContainer = CrashCrimsonMuted,
        alertAmber = AlertAmber,
        alertContainer = AlertAmberMuted,
        supportLine = SupportBlue,
        resistanceLine = ResistanceViolet,
        gridLine = ObsidianOutline,
        crosshair = ElectricCyan,
        elevatedCard = ObsidianSurfaceElevated
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianBackground,
    primaryContainer = Color(0xFF0E344A),
    onPrimaryContainer = Color(0xFFBFEFFF),
    secondary = BoomEmerald,
    onSecondary = ObsidianBackground,
    secondaryContainer = BoomEmeraldMuted,
    onSecondaryContainer = Color(0xFF9EFFD8),
    tertiary = AlertAmber,
    onTertiary = ObsidianBackground,
    tertiaryContainer = AlertAmberMuted,
    onTertiaryContainer = Color(0xFFFFE1A8),
    error = CrashCrimson,
    onError = Color.White,
    errorContainer = CrashCrimsonMuted,
    onErrorContainer = Color(0xFFFFB8C4),
    background = ObsidianBackground,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = ObsidianTextSecondary,
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF1E2735)
)

private val LightColorScheme = lightColorScheme(
    primary = DeepCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F2FF),
    onPrimaryContainer = Color(0xFF002B42),
    secondary = BoomEmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5F9EA),
    onSecondaryContainer = Color(0xFF003824),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    error = CrashCrimsonLight,
    onError = Color.White,
    errorContainer = Color(0xFFFFE2E7),
    onErrorContainer = Color(0xFF5A0918),
    background = AlabasterBackground,
    onBackground = AlabasterTextPrimary,
    surface = AlabasterSurface,
    onSurface = AlabasterTextPrimary,
    surfaceVariant = AlabasterSurfaceVariant,
    onSurfaceVariant = AlabasterTextSecondary,
    outline = AlabasterOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

@Composable
fun SpikePulseTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme
    val terminalPalette = if (isDark) {
        TerminalPalette(
            boomBull = BoomEmerald,
            boomContainer = BoomEmeraldMuted,
            crashBear = CrashCrimson,
            crashContainer = CrashCrimsonMuted,
            alertAmber = AlertAmber,
            alertContainer = AlertAmberMuted,
            supportLine = SupportBlue,
            resistanceLine = ResistanceViolet,
            gridLine = ObsidianOutline.copy(alpha = 0.55f),
            crosshair = ElectricCyan,
            elevatedCard = ObsidianSurfaceElevated
        )
    } else {
        TerminalPalette(
            boomBull = BoomEmeraldLight,
            boomContainer = Color(0xFFD5F9EA),
            crashBear = CrashCrimsonLight,
            crashContainer = Color(0xFFFFE2E7),
            alertAmber = Color(0xFFD97706),
            alertContainer = Color(0xFFFEF3C7),
            supportLine = Color(0xFF0284C7),
            resistanceLine = Color(0xFF7C3AED),
            gridLine = AlabasterOutline.copy(alpha = 0.65f),
            crosshair = DeepCyan,
            elevatedCard = AlabasterSurfaceVariant
        )
    }

    CompositionLocalProvider(LocalTerminalPalette provides terminalPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SpikePulseTypography,
            content = content
        )
    }
}
