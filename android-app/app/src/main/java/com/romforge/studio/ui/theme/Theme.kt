package com.romforge.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ForgeColors {
    val Obsidian = Color(0xFF0B0F14)
    val Slate900 = Color(0xFF121822)
    val Slate800 = Color(0xFF1A2230)
    val Slate700 = Color(0xFF253044)
    val CyanAccent = Color(0xFF22D3EE)
    val AmberWarn = Color(0xFFF59E0B)
    val EmeraldOk = Color(0xFF10B981)
    val CrimsonErr = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextMuted = Color(0xFF94A3B8)
}

private val ForgeDarkColorScheme = darkColorScheme(
    primary = ForgeColors.CyanAccent,
    onPrimary = Color(0xFF03171C),
    secondary = ForgeColors.AmberWarn,
    onSecondary = Color(0xFF1E1300),
    tertiary = ForgeColors.EmeraldOk,
    background = ForgeColors.Obsidian,
    onBackground = ForgeColors.TextPrimary,
    surface = ForgeColors.Slate900,
    onSurface = ForgeColors.TextPrimary,
    surfaceVariant = ForgeColors.Slate800,
    onSurfaceVariant = ForgeColors.TextMuted,
    outline = ForgeColors.Slate700,
    error = ForgeColors.CrimsonErr,
)

private val ForgeTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
)

@Composable
fun RomForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ForgeDarkColorScheme,
        typography = ForgeTypography,
        content = content,
    )
}
