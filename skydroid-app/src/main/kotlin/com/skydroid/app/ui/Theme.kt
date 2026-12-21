package com.skydroid.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.skydroid.app.session.AppearanceMode

/**
 * Semantic monochromatic Apple HIG palette:
 * - Light Mode (Default): Off-white canvas (#F5F5F7), pure white cards (#FFFFFF),
 *   cool-toned greys, crisp black ink (#000000), accented with **Apple Orange** (#FF9500).
 * - Dark Mode: True OLED black (#000000), cool-grey elevated surfaces (#1C1C1E / #2C2C2E),
 *   pure white ink (#FFFFFF), accented with **Apple Green** (#30D158).
 */
@Immutable
data class SkydroidPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val separator: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val danger: Color,
    val dangerSoft: Color,
    val warningSurface: Color,
    val bubbleFill: Color,
    val bubbleText: Color,
    val handleBar: Color,
    val segmentedThumb: Color,
)

val LightPalette = SkydroidPalette(
    isDark = false,
    background = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFECECF0),
    separator = Color(0xFFD1D1D6),
    textPrimary = Color(0xFF000000),
    textSecondary = Color(0xFF52525B),
    accent = Color(0xFFFF9500),       // Apple Orange
    accentText = Color(0xFFC26400),   // High-contrast accessible Apple Orange for text on white/off-white
    accentSoft = Color(0x1FFF9500),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFFF3B30),       // Apple System Red
    dangerSoft = Color(0x1AFF3B30),
    warningSurface = Color(0xFFFFF3E0),
    bubbleFill = Color(0xF0FFFFFF),
    bubbleText = Color(0xFF000000),
    handleBar = Color(0xFFAEAEB2),
    segmentedThumb = Color(0xFFFFFFFF),
)

val DarkPalette = SkydroidPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    surfaceRaised = Color(0xFF2C2C2E),
    separator = Color(0xFF38383A),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFAEAEB2),
    accent = Color(0xFF30D158),       // Apple Green
    accentText = Color(0xFF30D158),   // 10.2:1 contrast on true black
    accentSoft = Color(0x2630D158),
    onAccent = Color(0xFF000000),
    danger = Color(0xFFFF453A),       // Apple Dark Red
    dangerSoft = Color(0x26FF453A),
    warningSurface = Color(0xFF261E0F),
    bubbleFill = Color(0xEB1C1C1E),
    bubbleText = Color(0xFFFFFFFF),
    handleBar = Color(0xFF8E8E93),
    segmentedThumb = Color(0xFF3A3A3C),
)

val LocalSkydroidPalette = staticCompositionLocalOf { LightPalette }

/** Apple HIG optical-tracking typography scale (negative tracking on headings, 0 on body). */
private val SkydroidTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.25.sp,
    ),
)

@Composable
fun SkydroidTheme(
    appearanceMode: AppearanceMode = AppearanceMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val useDark = when (appearanceMode) {
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    val target = if (useDark) DarkPalette else LightPalette
    val animSpec = tween<Color>(durationMillis = 220)

    val bg by animateColorAsState(target.background, animSpec, label = "bg")
    val surface by animateColorAsState(target.surface, animSpec, label = "surface")
    val raised by animateColorAsState(target.surfaceRaised, animSpec, label = "raised")
    val sep by animateColorAsState(target.separator, animSpec, label = "sep")
    val textPrimary by animateColorAsState(target.textPrimary, animSpec, label = "textPrimary")
    val textSecondary by animateColorAsState(target.textSecondary, animSpec, label = "textSecondary")
    val accent by animateColorAsState(target.accent, animSpec, label = "accent")
    val accentText by animateColorAsState(target.accentText, animSpec, label = "accentText")

    val animatedPalette = target.copy(
        background = bg,
        surface = surface,
        surfaceRaised = raised,
        separator = sep,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        accent = accent,
        accentText = accentText,
    )

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = animatedPalette.accent,
            onPrimary = animatedPalette.onAccent,
            secondary = animatedPalette.textSecondary,
            background = animatedPalette.background,
            onBackground = animatedPalette.textPrimary,
            surface = animatedPalette.surface,
            onSurface = animatedPalette.textPrimary,
            surfaceVariant = animatedPalette.surfaceRaised,
            onSurfaceVariant = animatedPalette.textSecondary,
            outline = animatedPalette.separator,
            error = animatedPalette.danger,
        )
    } else {
        lightColorScheme(
            primary = animatedPalette.accent,
            onPrimary = animatedPalette.onAccent,
            secondary = animatedPalette.textSecondary,
            background = animatedPalette.background,
            onBackground = animatedPalette.textPrimary,
            surface = animatedPalette.surface,
            onSurface = animatedPalette.textPrimary,
            surfaceVariant = animatedPalette.surfaceRaised,
            onSurfaceVariant = animatedPalette.textSecondary,
            outline = animatedPalette.separator,
            error = animatedPalette.danger,
        )
    }

    CompositionLocalProvider(LocalSkydroidPalette provides animatedPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SkydroidTypography,
            content = content,
        )
    }
}

/**
 * Design-engineering press feedback: responds instantly on touch-down (scales to [pressedScale])
 * with a critically damped spring (no bounce, zero lag).
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 950f,
        ),
        label = "pressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
