package com.skydroid.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SkydroidColors {
    val Background = Color(0xFF090D16)
    val Surface = Color(0xFF111827)
    val SurfaceRaised = Color(0xFF1B2436)
    val Accent = Color(0xFF38BDF8)
    val AccentSoft = Color(0x2638BDF8)
    val Indigo = Color(0xFF818CF8)
    val Success = Color(0xFF4ADE80)
    val Warning = Color(0xFFFB923C)
    val Danger = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
}

private val DarkScheme = darkColorScheme(
    primary = SkydroidColors.Accent,
    onPrimary = Color(0xFF04131E),
    secondary = SkydroidColors.Indigo,
    background = SkydroidColors.Background,
    onBackground = SkydroidColors.TextPrimary,
    surface = SkydroidColors.Surface,
    onSurface = SkydroidColors.TextPrimary,
    surfaceVariant = SkydroidColors.SurfaceRaised,
    onSurfaceVariant = SkydroidColors.TextSecondary,
    error = SkydroidColors.Danger,
)

@Composable
fun SkydroidTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
