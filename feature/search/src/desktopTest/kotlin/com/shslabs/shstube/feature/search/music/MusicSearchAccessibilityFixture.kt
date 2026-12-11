package com.shslabs.shstube.feature.search.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.shslabs.shstube.core.designsystem.SHSTubeTheme
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.MusicSource

/** Deterministic rendering cases for a host/device pass, not a claim that screenshots ran. */
internal data class MusicSearchAccessibilityCase(val dark: Boolean, val amoled: Boolean, val fontScale: Float, val wide: Boolean)
internal val musicSearchAccessibilityCases = listOf(
    MusicSearchAccessibilityCase(false, false, 1f, false),
    MusicSearchAccessibilityCase(true, false, 1f, false),
    MusicSearchAccessibilityCase(true, true, 1f, false),
    MusicSearchAccessibilityCase(false, false, 2f, false),
    MusicSearchAccessibilityCase(true, true, 2f, true),
)

@Composable
internal fun MusicSearchAccessibilityFixture(case: MusicSearchAccessibilityCase) {
    val density = LocalDensity.current
    SHSTubeTheme(darkTheme = case.dark, amoled = case.amoled) {
        CompositionLocalProvider(LocalDensity provides Density(density.density, case.fontScale)) {
            val space = MaterialTheme.spacing
            Surface {
                Column(Modifier.width(space.xxxxxl * (if (case.wide) 16 else 7)).verticalScroll(rememberScrollState()).padding(space.lg), verticalArrangement = Arrangement.spacedBy(space.md)) {
                    OutlinedTextField("Source-provided title", {}, label = { Text("Search music") }, shape = MaterialTheme.shapes.medium)
                    FilterChip(true, {}, label = { Text("Release text language · eng · metadata only") }, modifier = Modifier.heightIn(min = space.xxxxxl))
                    MusicSearchResultCard("Source-provided long recording title with multiple words", MusicSource.ARCHIVE, "Concert recording", null, "Provider-supplied creator", {})
                    MusicSearchResultCard("Source-provided metadata title", MusicSource.MUSICBRAINZ, "Metadata only · no audio supplied", null, "Provider-supplied credit", {})
                    Text("Offline or provider unavailable · showing cached metadata", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Playback and downloads are coming in the next update.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
