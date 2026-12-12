package com.shslabs.shstube.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.shslabs.shstube.core.model.MusicTrack

/** App composition supplies actions; shared catalog features never depend on the Android player. */
val LocalMusicTrackActions = staticCompositionLocalOf<@Composable (MusicTrack) -> Unit> {
    { androidx.compose.material3.Text("Music actions are unavailable on this platform") }
}


/** The app resolves provider and imported entries in their saved order through the shared controller. */
val LocalMusicPlaylistPlay = staticCompositionLocalOf<suspend (List<com.shslabs.shstube.core.model.LocalPlaylistEntry>, Map<Long, MusicTrack>) -> Unit> {
    { _, _ -> throw java.io.IOException("Playlist playback is unavailable on this platform") }
}
