package com.shslabs.shstube.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Linear / Vercel stone ramp; SHS blue is the only interactive accent. */
private object Palette {
    val Stone50 = Color(0xFFFAFAF9)
    val Stone100 = Color(0xFFF5F5F4)
    val Stone200 = Color(0xFFE7E5E4)
    val Stone300 = Color(0xFFD6D3D1)
    val Stone400 = Color(0xFFA8A29E)
    val Stone500 = Color(0xFF78716C)
    val Stone600 = Color(0xFF57534E)
    val Stone700 = Color(0xFF44403C)
    val Stone800 = Color(0xFF292524)
    val Stone900 = Color(0xFF1C1917)
    val Stone950 = Color(0xFF0C0A09)
    val Blue300 = Color(0xFF7DD3FC)
    val Blue400 = Color(0xFF38BDF8)
    val Blue800 = Color(0xFF075985)
    val Blue950 = Color(0xFF082F49)
    val Red50 = Color(0xFFFEF2F2)
    val Red100 = Color(0xFFFEE2E2)
    val Red300 = Color(0xFFFCA5A5)
    val Red600 = Color(0xFFDC2626)
    val Red950 = Color(0xFF450A0A)
    val Black = Color(0xFF000000)
    val White = Color(0xFFFFFFFF)
    val Transparent = Color(0x00000000)
}

/** Every Material 3 role is explicit; no wallpaper colors or elevation tint. */
val LightColors = lightColorScheme(
    primary = Palette.Blue800,
    onPrimary = Palette.White,
    primaryContainer = Palette.Stone200,
    onPrimaryContainer = Palette.Blue950,
    inversePrimary = Palette.Blue400,
    secondary = Palette.Stone700,
    onSecondary = Palette.Stone50,
    secondaryContainer = Palette.Stone200,
    onSecondaryContainer = Palette.Stone900,
    tertiary = Palette.Stone600,
    onTertiary = Palette.White,
    tertiaryContainer = Palette.Stone200,
    onTertiaryContainer = Palette.Stone900,
    background = Palette.Stone50,
    onBackground = Palette.Stone900,
    surface = Palette.Stone50,
    onSurface = Palette.Stone900,
    surfaceVariant = Palette.Stone200,
    onSurfaceVariant = Palette.Stone600,
    surfaceTint = Palette.Transparent,
    inverseSurface = Palette.Stone800,
    inverseOnSurface = Palette.Stone50,
    surfaceBright = Palette.White,
    surfaceDim = Palette.Stone300,
    surfaceContainerLowest = Palette.White,
    surfaceContainerLow = Palette.Stone100,
    surfaceContainer = Palette.Stone100,
    surfaceContainerHigh = Palette.Stone200,
    surfaceContainerHighest = Palette.Stone300,
    // Errors also appear as body text on the stone container surfaces.
    error = Palette.Red950,
    onError = Palette.White,
    errorContainer = Palette.Red100,
    onErrorContainer = Palette.Red950,
    outline = Palette.Stone500,
    outlineVariant = Palette.Stone500,
    scrim = Palette.Black,
    primaryFixed = Palette.Blue300,
    primaryFixedDim = Palette.Blue400,
    onPrimaryFixed = Palette.Blue950,
    onPrimaryFixedVariant = Palette.Blue950,
    secondaryFixed = Palette.Stone200,
    secondaryFixedDim = Palette.Stone300,
    onSecondaryFixed = Palette.Stone950,
    onSecondaryFixedVariant = Palette.Stone700,
    tertiaryFixed = Palette.Stone200,
    tertiaryFixedDim = Palette.Stone300,
    onTertiaryFixed = Palette.Stone950,
    onTertiaryFixedVariant = Palette.Stone700,
)

val DarkColors = darkColorScheme(
    primary = Palette.Blue400,
    onPrimary = Palette.Blue950,
    primaryContainer = Palette.Stone800,
    onPrimaryContainer = Palette.Blue300,
    inversePrimary = Palette.Blue800,
    secondary = Palette.Stone300,
    onSecondary = Palette.Stone950,
    secondaryContainer = Palette.Stone800,
    onSecondaryContainer = Palette.Stone100,
    tertiary = Palette.Stone400,
    onTertiary = Palette.Stone950,
    tertiaryContainer = Palette.Stone800,
    onTertiaryContainer = Palette.Stone100,
    background = Palette.Stone950,
    onBackground = Palette.Stone50,
    surface = Palette.Stone950,
    onSurface = Palette.Stone50,
    surfaceVariant = Palette.Stone800,
    onSurfaceVariant = Palette.Stone300,
    surfaceTint = Palette.Transparent,
    inverseSurface = Palette.Stone200,
    inverseOnSurface = Palette.Stone900,
    surfaceBright = Palette.Stone700,
    surfaceDim = Palette.Stone950,
    surfaceContainerLowest = Palette.Black,
    surfaceContainerLow = Palette.Stone900,
    surfaceContainer = Palette.Stone900,
    surfaceContainerHigh = Palette.Stone800,
    surfaceContainerHighest = Palette.Stone700,
    error = Palette.Red300,
    onError = Palette.Red950,
    errorContainer = Palette.Red950,
    onErrorContainer = Palette.Red100,
    outline = Palette.Stone400,
    outlineVariant = Palette.Stone400,
    scrim = Palette.Black,
    primaryFixed = Palette.Blue300,
    primaryFixedDim = Palette.Blue400,
    onPrimaryFixed = Palette.Blue950,
    onPrimaryFixedVariant = Palette.Blue950,
    secondaryFixed = Palette.Stone200,
    secondaryFixedDim = Palette.Stone300,
    onSecondaryFixed = Palette.Stone950,
    onSecondaryFixedVariant = Palette.Stone700,
    tertiaryFixed = Palette.Stone200,
    tertiaryFixedDim = Palette.Stone300,
    onTertiaryFixed = Palette.Stone950,
    onTertiaryFixedVariant = Palette.Stone700,
)

/** AMOLED changes the canvas, not the foregrounds or semantic roles. */
val AmoledColors = DarkColors.copy(
    background = Palette.Black,
    surface = Palette.Black,
    surfaceDim = Palette.Black,
    surfaceContainerLowest = Palette.Black,
)

/** Compatibility colors for existing callers; new UI should use semantic scheme roles. */
object QtColors {
    val Coral = Palette.Red600
    val Success = Color(0xFF166534)
    val Warning = Color(0xFF854D0E)
}
