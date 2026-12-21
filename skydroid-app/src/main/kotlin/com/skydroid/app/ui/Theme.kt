package com.skydroid.app.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.session.AppearanceMode

/**
 * Semantic monochromatic Apple HIG palette (WCAG AA/AAA verified):
 * - Light Mode (Default): Off-white canvas (#F5F5F7), pure white cards (#FFFFFF),
 *   cool-toned greys, crisp black ink (#000000), **Apple Orange** (#FF9500) accent
 *   with black onAccent ink (9.55:1) and #A85000 accessible accent text (5.06:1–5.51:1).
 * - Dark Mode: True OLED black (#000000), cool-grey elevated surfaces (#1C1C1E / #2C2C2E),
 *   pure white ink (#FFFFFF), **Apple Green** (#30D158) accent with black onAccent ink (10.39:1).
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
    val dangerText: Color,
    val dangerSoft: Color,
    val warningSurface: Color,
    val bubbleFill: Color,
    val bubbleText: Color,
    val handleBar: Color,
    val segmentedThumb: Color,
    val scrim: Color,
)

val LightPalette = SkydroidPalette(
    isDark = false,
    background = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFECECF0),
    separator = Color(0xFFD1D1D6),
    textPrimary = Color(0xFF000000),
    textSecondary = Color(0xFF52525B),  // 7.10:1 on #F5F5F7, 7.73:1 on #FFFFFF
    accent = Color(0xFFFF9500),         // Apple Orange
    accentText = Color(0xFFA85000),     // 5.51:1 on #FFFFFF, 5.06:1 on #F5F5F7, 4.67:1 on #ECECF0
    accentSoft = Color(0x1FFF9500),
    onAccent = Color(0xFF000000),       // 9.55:1 on #FF9500
    danger = Color(0xFFD70015),         // Apple Accessible Light Red (5.5+ on white)
    dangerText = Color(0xFFB50011),
    dangerSoft = Color(0x14D70015),
    warningSurface = Color(0xFFFFF3E0),
    bubbleFill = Color(0xF2FFFFFF),
    bubbleText = Color(0xFF000000),
    handleBar = Color(0xFFAEAEB2),
    segmentedThumb = Color(0xFFFFFFFF),
    scrim = Color(0x59000000),
)

val DarkPalette = SkydroidPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    surfaceRaised = Color(0xFF2C2C2E),
    separator = Color(0xFF38383A),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFAEAEB2),  // 9.50:1 on #000000, 7.69:1 on #1C1C1E
    accent = Color(0xFF30D158),         // Apple Green
    accentText = Color(0xFF30D158),     // 8.42:1 on #1C1C1E, 10.39:1 on #000000
    accentSoft = Color(0x2630D158),
    onAccent = Color(0xFF000000),       // 10.39:1 on #30D158
    danger = Color(0xFFFF453A),         // Apple Dark Red
    dangerText = Color(0xFFFF6961),
    dangerSoft = Color(0x26FF453A),
    warningSurface = Color(0xFF261E0F),
    bubbleFill = Color(0xEB1C1C1E),
    bubbleText = Color(0xFFFFFFFF),
    handleBar = Color(0xFF8E8E93),
    segmentedThumb = Color(0xFF3A3A3C),
    scrim = Color(0xA6000000),
)

val LocalSkydroidPalette = staticCompositionLocalOf { LightPalette }
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Shared shape & spacing tokens (4/8dp grid rhythm). */
object SkydroidShapes {
    val field = RoundedCornerShape(14.dp)
    val button = RoundedCornerShape(14.dp)
    val card = RoundedCornerShape(18.dp)
    val dialog = RoundedCornerShape(22.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val chip = RoundedCornerShape(10.dp)
}

/** Shared motion timing tokens. */
object SkydroidMotion {
    const val ThemeTweenMs = 220
    const val LevelTweenMs = 80
    val TapSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 950f)
    val PagerSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 480f)
}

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
        lineHeight = 21.sp,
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

private fun isReducedMotionEnabled(context: Context): Boolean {
    return try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        scale == 0f
    } catch (_: Throwable) {
        false
    }
}

@Composable
fun SkydroidTheme(
    appearanceMode: AppearanceMode = AppearanceMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }
    val useDark = when (appearanceMode) {
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    val target = if (useDark) DarkPalette else LightPalette
    val animSpec = tween<Color>(durationMillis = if (reducedMotion) 0 else SkydroidMotion.ThemeTweenMs)

    val bg by animateColorAsState(target.background, animSpec, label = "bg")
    val surface by animateColorAsState(target.surface, animSpec, label = "surface")
    val raised by animateColorAsState(target.surfaceRaised, animSpec, label = "raised")
    val sep by animateColorAsState(target.separator, animSpec, label = "sep")
    val textPrimary by animateColorAsState(target.textPrimary, animSpec, label = "textPrimary")
    val textSecondary by animateColorAsState(target.textSecondary, animSpec, label = "textSecondary")
    val accent by animateColorAsState(target.accent, animSpec, label = "accent")
    val accentText by animateColorAsState(target.accentText, animSpec, label = "accentText")
    val onAccent by animateColorAsState(target.onAccent, animSpec, label = "onAccent")

    val animatedPalette = target.copy(
        background = bg,
        surface = surface,
        surfaceRaised = raised,
        separator = sep,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        accent = accent,
        accentText = accentText,
        onAccent = onAccent,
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

    CompositionLocalProvider(
        LocalSkydroidPalette provides animatedPalette,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SkydroidTypography,
            content = content,
        )
    }
}

/** Monochromatic Apple HIG colors for every OutlinedTextField across the app. */
@Composable
fun skydroidTextFieldColors(): TextFieldColors {
    val p = LocalSkydroidPalette.current
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.separator,
        focusedLabelColor = p.accentText,
        unfocusedLabelColor = p.textSecondary,
        focusedTextColor = p.textPrimary,
        unfocusedTextColor = p.textPrimary,
        cursorColor = p.accent,
        focusedPlaceholderColor = p.textSecondary,
        unfocusedPlaceholderColor = p.textSecondary,
        focusedContainerColor = p.surface,
        unfocusedContainerColor = p.surface,
    )
}

/**
 * Tactile press feedback: scales smoothly on touch-down without shifting layout bounds.
 * Respects Android's reduced-motion animator scale.
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressedScale else 1f,
        animationSpec = if (reducedMotion) tween(0) else SkydroidMotion.TapSpring,
        label = "pressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
