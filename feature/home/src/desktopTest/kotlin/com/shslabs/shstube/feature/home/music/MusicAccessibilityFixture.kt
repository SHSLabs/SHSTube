package com.shslabs.shstube.feature.home.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.shslabs.shstube.core.designsystem.SHSTubeTheme
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.*

/** Render this fixture in a host/device verification pass; not an executed UI test. */
internal data class MusicAccessibilityCase(val dark: Boolean, val amoled: Boolean, val fontScale: Float, val wide: Boolean)
internal val musicAccessibilityCases = listOf(
    MusicAccessibilityCase(false, false, 1f, false),
    MusicAccessibilityCase(true, false, 1f, false),
    MusicAccessibilityCase(true, true, 1f, false),
    MusicAccessibilityCase(false, false, 2f, false),
    MusicAccessibilityCase(true, true, 2f, true),
)

@Composable
internal fun MusicAccessibilityFixture(case: MusicAccessibilityCase) {
    val density = LocalDensity.current
    SHSTubeTheme(darkTheme = case.dark, amoled = case.amoled) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density.density, case.fontScale)) {
            Surface {
                Column(Modifier.width(musicFixtureWidth(case.wide)).verticalScroll(rememberScrollState()).padding(androidx.compose.material3.MaterialTheme.spacing.lg)) {
                    MusicUnavailableActions()
                    MusicMetadataLine("Release text language", "eng; this is not evidence of audio language")
                    MusicState("Offline", "No cached provider metadata is available.", onRetry = {})
                    MusicFactRow(MusicFact(MusicSource.MUSICBRAINZ, "fixture", "area.name", "Source area", "Source area", MusicScope.ARTIST_AREA, MusicConfidence.STRUCTURED), {})
                }
            }
        }
    }
}

@Composable
private fun musicFixtureWidth(wide: Boolean) = androidx.compose.material3.MaterialTheme.spacing.xxxxxl * (if (wide) 16 else 7)
