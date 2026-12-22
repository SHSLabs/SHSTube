package com.shslabs.shstube.feature.home.music

import androidx.compose.ui.graphics.Color
import com.shslabs.shstube.core.designsystem.AmoledColors
import com.shslabs.shstube.core.designsystem.DarkColors
import com.shslabs.shstube.core.designsystem.LightColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Source-level palette regression; device/TalkBack rendering still needs a separate verification run. */
class MusicContrastTest {
    @Test fun musicTextAndOutlinesMeetContrastInEveryTheme() {
        listOf("light" to LightColors, "dark" to DarkColors, "amoled" to AmoledColors).forEach { (name, colors) ->
            listOf(colors.background, colors.surface, colors.surfaceContainerLow, colors.surfaceContainer,
                colors.surfaceContainerHigh, colors.surfaceContainerHighest).forEach { background ->
                listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary, colors.error).forEach { foreground ->
                    assertTrue("$name $foreground on $background: ${contrast(foreground, background)}", contrast(foreground, background) >= 4.5)
                }
                assertTrue("$name outline contrast", contrast(colors.outline, background) >= 3.0)
            }
            assertTrue("$name selected chip text", contrast(colors.onSecondaryContainer, colors.secondaryContainer) >= 4.5)
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        fun luminance(color: Color): Double {
            fun channel(value: Float): Double = value.toDouble().let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
        }
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }
}
