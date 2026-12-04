package com.shslabs.shstube.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.shslabs.shstube.core.designsystem.res.Res
import com.shslabs.shstube.core.designsystem.res.inter_400
import com.shslabs.shstube.core.designsystem.res.inter_500
import com.shslabs.shstube.core.designsystem.res.inter_600
import com.shslabs.shstube.core.designsystem.res.jetbrains_mono_400
import com.shslabs.shstube.core.designsystem.res.jetbrains_mono_500
import com.shslabs.shstube.core.designsystem.res.jetbrains_mono_600
import org.jetbrains.compose.resources.Font

/** Static Google Fonts resources, available offline on Android API 24 and desktop. */
val Inter: FontFamily
    @Composable get() {
        val regular = Font(Res.font.inter_400, FontWeight.Normal)
        val medium = Font(Res.font.inter_500, FontWeight.Medium)
        val semibold = Font(Res.font.inter_600, FontWeight.SemiBold)
        return remember(regular, medium, semibold) { FontFamily(regular, medium, semibold) }
    }

val JetBrainsMono: FontFamily
    @Composable get() {
        val regular = Font(Res.font.jetbrains_mono_400, FontWeight.Normal)
        val medium = Font(Res.font.jetbrains_mono_500, FontWeight.Medium)
        val semibold = Font(Res.font.jetbrains_mono_600, FontWeight.SemiBold)
        return remember(regular, medium, semibold) { FontFamily(regular, medium, semibold) }
    }

/** Source-compatible alias; Plus Jakarta Sans is no longer used by the app theme. */
@Deprecated("Use Inter", ReplaceWith("Inter"))
val Jakarta: FontFamily
    @Composable get() = Inter

/** Seven sizes from anchor 1: 12, 14, 16, 20, 24, 32 and 48sp. */
val AppTypography: Typography
    @Composable get() {
        val family = Inter
        return remember(family) {
            Typography(
                displayLarge = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 48.sp, lineHeight = 52.8.sp, letterSpacing = (-0.96).sp,
                ),
                displayMedium = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 32.sp, lineHeight = 35.2.sp, letterSpacing = (-0.64).sp,
                ),
                displaySmall = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 24.sp, lineHeight = 26.4.sp, letterSpacing = (-0.48).sp,
                ),
                headlineLarge = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = 0.sp,
                ),
                headlineMedium = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 0.sp,
                ),
                headlineSmall = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 0.sp,
                ),
                titleLarge = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 0.sp,
                ),
                titleMedium = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp,
                ),
                titleSmall = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
                ),
                bodyLarge = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Normal,
                    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp,
                ),
                bodyMedium = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Normal,
                    fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
                ),
                bodySmall = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Normal,
                    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
                ),
                labelLarge = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
                ),
                labelMedium = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
                ),
                labelSmall = TextStyle(
                    fontFamily = family, fontWeight = FontWeight.Medium,
                    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
                ),
            )
        }
    }

/** Use for counts, durations, sizes, URLs and other monospaced metadata. */
val MonoTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(
        fontFamily = JetBrainsMono,
        fontFeatureSettings = "tnum",
    )

/** Kept for existing title callers; no separate size, weight or gradient. */
val BrandTitle: TextStyle
    @Composable get() = MaterialTheme.typography.displayLarge
