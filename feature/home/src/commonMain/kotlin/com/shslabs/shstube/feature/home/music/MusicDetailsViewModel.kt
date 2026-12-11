package com.shslabs.shstube.feature.home.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MusicDetailsUiState(
    val loading: Boolean = true,
    val track: MusicTrack? = null,
    val artist: MusicArtist? = null,
    val album: MusicAlbum? = null,
    val error: MusicError? = null,
    val stale: Boolean = false,
)

class MusicDetailsViewModel(
    private val music: MusicRepository,
    private val key: MusicKey,
    private val kind: String,
) : ViewModel() {
    private val _ui = MutableStateFlow(MusicDetailsUiState())
    val ui: StateFlow<MusicDetailsUiState> = _ui
    private var job: Job? = null
    private var generation = 0L

    fun load() {
        job?.cancel()
        val request = ++generation
        _ui.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val loaded = try {
                when (kind) {
                    "artist" -> music.artist(key).asState { value ->
                        if (value.key == key) MusicDetailsUiState(loading = false, artist = value) else mismatchedIdentity()
                    }
                    "track" -> music.track(key).asState { value ->
                        if (value.key == key) MusicDetailsUiState(loading = false, track = value) else mismatchedIdentity()
                    }
                    "album" -> music.album(key).asState { value ->
                        if (value.key == key) MusicDetailsUiState(loading = false, album = value) else mismatchedIdentity()
                    }
                    else -> MusicDetailsUiState(loading = false, error = MusicError(MusicErrorKind.UNSUPPORTED, "Unknown music entity type."))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                MusicDetailsUiState(loading = false, error = MusicError(
                    if (error is java.io.IOException) MusicErrorKind.OFFLINE else MusicErrorKind.TEMPORARY,
                    "Provider details could not be loaded. Try again.",
                ))
            }
            if (generation == request) _ui.value = loaded
        }
    }

    private inline fun <T> MusicResult<T>.asState(success: (T) -> MusicDetailsUiState): MusicDetailsUiState = when (this) {
        is MusicResult.Success -> success(value).copy(stale = stale)
        is MusicResult.Failure -> MusicDetailsUiState(loading = false, error = error)
    }
    private fun mismatchedIdentity() = MusicDetailsUiState(loading = false, error = MusicError(MusicErrorKind.MALFORMED, "The provider returned a different catalog identity."))
}
