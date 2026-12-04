package com.shslabs.shstube.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.shslabs.shstube.core.model.ThemeAccent

/** Legacy palette parameter retained for settings callers; the approved accent is fixed. */
@Suppress("UNUSED_PARAMETER")
fun accentPreview(accent: ThemeAccent): Pair<Color, Color> = DarkColors.primary to DarkColors.primary

/** Brush-shaped API retained for callers; brand is always a solid, never a gradient. */
@Immutable
data class QtExtras(val isDark: Boolean, val brand: Brush, val brandStart: Color, val brandEnd: Color)

val LocalQtExtras = staticCompositionLocalOf {
    QtExtras(true, SolidColor(DarkColors.primary), DarkColors.primary, DarkColors.primary)
}

/**
 * Dark-first tokens with system-mode parity and the existing AMOLED option.
 * [accent] and [dynamicColor] remain source-compatible but cannot override the fixed SHS palette.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun SHSTubeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: ThemeAccent = ThemeAccent.MINT,
    amoled: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = when {
        darkTheme && amoled -> AmoledColors
        darkTheme -> DarkColors
        else -> LightColors
    }
    val typography = AppTypography
    val ripple = RippleConfiguration(
        color = scheme.primary,
        rippleAlpha = RippleAlpha(
            draggedAlpha = 0.16f, focusedAlpha = 0.12f,
            hoveredAlpha = 0.08f, pressedAlpha = 0.12f,
        ),
    )
    CompositionLocalProvider(
        LocalQtExtras provides QtExtras(darkTheme, SolidColor(scheme.primary), scheme.primary, scheme.primary),
        LocalRippleConfiguration provides ripple,
        LocalSpacing provides Spacing(),
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = AppShapes) {
            // Text outside a Surface must still inherit a readable foreground in either mode.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

/** Dynamic color is disabled on every platform by the selected anchor. */
val supportsWallpaperColors: Boolean get() = false
