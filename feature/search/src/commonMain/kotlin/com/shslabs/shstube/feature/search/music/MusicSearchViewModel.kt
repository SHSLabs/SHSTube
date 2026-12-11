package com.shslabs.shstube.feature.search.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shslabs.shstube.core.data.music.MusicLibraryRepository
import com.shslabs.shstube.core.data.music.MusicMetadataEnricher
import com.shslabs.shstube.core.data.music.MusicMetadataEntity
import com.shslabs.shstube.core.data.music.MusicRepository
import com.shslabs.shstube.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MusicSearchViewModel(
    private val music: MusicRepository,
    private val library: MusicLibraryRepository,
    private val metadata: MusicMetadataEnricher,
    initial: String,
    source: String = "",
) : ViewModel() {
    private val initialFilters = MusicSource.entries.firstOrNull { it.name == source && it in catalogSources }
        ?.let { MusicFilters(sources = setOf(it)) } ?: MusicFilters()
    private val _ui = MutableStateFlow(MusicSearchUiState(query = initial, filters = initialFilters))
    val ui: StateFlow<MusicSearchUiState> = _ui
    val recent = library.recentSearches.catch {
        _ui.update { it.copy(historyError = "Recent music searches could not be read.") }
        emit(emptyList())
    }.map { it.take(30) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var searchJob: Job? = null
    private val session = MusicSearchSession()
    private val suggestionCache = linkedSetOf<String>()

    init { if (initial.isNotBlank()) schedule(immediate = true) }

    fun setQuery(value: String) {
        invalidate()
        _ui.value = MusicSearchUiState(
            query = value, filters = _ui.value.filters, metadata = _ui.value.metadata,
            metadataEntity = _ui.value.metadataEntity, type = _ui.value.type,
            suggestions = suggestions(value), historyError = _ui.value.historyError,
        )
        if (value.isNotBlank() && !_ui.value.metadata) schedule(immediate = false)
    }

    fun submit(value: String = _ui.value.query) {
        if (normalizedQuery(value).isBlank()) return
        _ui.update { it.copy(query = value) }
        rememberSearch()
        schedule(immediate = true)
    }

    fun useRecent(search: MusicRecentSearch) {
        invalidate()
        val metadata = MusicSource.MUSICBRAINZ in search.filters.sources
        val sources = search.filters.sources.intersect(catalogSources).ifEmpty { catalogSources }
        _ui.value = MusicSearchUiState(query = search.query, filters = search.filters.copy(sources = sources), metadata = metadata)
        if (!metadata) submit()
    }

    fun clearHistory() = viewModelScope.launch {
        try { library.clearSearches(); _ui.update { it.copy(historyError = null) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { _ui.update { it.copy(historyError = "Recent music searches could not be cleared. Try again.") } }
    }

    fun selectSource(source: MusicSource) {
        if (source !in catalogSources) return
        val current = _ui.value.filters.sources
        val next = if (source in current) current - source else current + source
        if (next.isEmpty()) return
        invalidate()
        _ui.update { it.copy(filters = it.filters.copy(sources = next)) }
        if (_ui.value.query.isNotBlank()) schedule(immediate = true)
    }

    fun selectType(type: MusicSearchType) { _ui.update { it.copy(type = type) } }
    fun selectFacet(facet: MusicFacet) { _ui.update { it.copy(filters = it.filters.copy(facets = if (facet in it.filters.facets) emptyList() else listOf(facet))) } }
    fun clearFacet() { _ui.update { it.copy(filters = it.filters.copy(facets = emptyList())) } }

    fun setMetadata(enabled: Boolean) {
        invalidate()
        _ui.value = MusicSearchUiState(query = _ui.value.query, filters = _ui.value.filters.copy(facets = emptyList()), metadata = enabled)
        if (!enabled && _ui.value.query.isNotBlank()) schedule(immediate = true)
    }

    fun selectMetadataEntity(entity: MusicMetadataEntity) {
        invalidate()
        _ui.value = MusicSearchUiState(query = _ui.value.query, metadata = true, metadataEntity = entity)
        // Explicit submit only: changing a lane never spends the metadata request budget.
    }

    fun loadMore() {
        val state = _ui.value
        if (state.loading || state.loadingMore || !state.hasSearched) return
        val source = session.nextSource(state.providers) ?: return
        request(append = true, only = source)
    }

    fun retry(source: MusicSource? = null) {
        if (_ui.value.query.isBlank() || _ui.value.loading || _ui.value.loadingMore) return
        request(append = source != null, only = source)
    }

    private fun invalidate() { session.invalidate(); searchJob?.cancel() }
    private fun schedule(immediate: Boolean) = request(append = false, debounce = !immediate)

    private fun request(append: Boolean, only: MusicSource? = null, debounce: Boolean = false) {
        val old = _ui.value
        val query = normalizedQuery(old.query)
        if (query.isBlank()) return
        invalidate()
        val generation = session.generation
        val requested = if (old.metadata) setOf(MusicSource.MUSICBRAINZ) else only?.let { setOf(it) } ?: old.filters.sources
        val cursor = only?.let { src -> old.providers.firstOrNull { it.source == src }?.next }
        val base = if (append) old else old.copy(tracks = emptyList(), albums = emptyList(), artists = emptyList(), providers = emptyList())
        if (!append) session.resetPages()
        _ui.value = base.copy(loading = !append, loadingMore = append, hasSearched = true, error = null,
            providers = (base.providers.filterNot { it.source in requested } + requested.map { MusicProviderState(it, loading = true) }).sortedBy { it.source.name })
        searchJob = viewModelScope.launch {
            try {
                if (debounce) delay(300)
                if (old.metadata) {
                    val offset = cursor?.token?.toIntOrNull() ?: 0
                    when (val result = metadata.search(old.metadataEntity, query, offset)) {
                        is MusicResult.Success -> if (session.isCurrent(generation)) {
                            val page = result.value
                            _ui.update { current -> current.copy(
                                tracks = (base.tracks + page.tracks).distinctBy { it.key },
                                albums = (base.albums + page.albums).distinctBy { it.key },
                                artists = (base.artists + page.artists).distinctBy { it.key },
                                providers = listOf(MusicProviderState(MusicSource.MUSICBRAINZ, stale = result.stale, next = session.acceptCursor(cursor, page.next))),
                            ) }
                        }
                        is MusicResult.Failure -> if (session.isCurrent(generation)) setFailure(result.error, requested, base)
                    }
                } else {
                    // Facets are local to loaded snapshots. Keep unknown/missing fields out of matches without guessing.
                    val filters = old.filters.copy(sources = requested, facets = emptyList())
                    music.search(query, filters, cursor?.let { mapOf(it.source to it) }.orEmpty()).collect { page ->
                        if (session.isCurrent(generation)) {
                            val snapshot = mergeSearchSnapshot(base, page, requested)
                            _ui.update { current -> current.copy(
                                tracks = snapshot.tracks, albums = snapshot.albums,
                                providers = snapshot.providers.map { status -> status.copy(next =
                                    if (status.loading || status.error != null || status.source !in requested) status.next
                                    else session.acceptCursor(cursor, status.next)) },
                            ) }
                            cacheSuggestions(page)
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (session.isCurrent(generation)) setFailure(MusicError(
                    if (error is java.io.IOException) MusicErrorKind.OFFLINE else MusicErrorKind.TEMPORARY,
                    "Music search could not reach the provider. Try again.",
                ), requested, base)
            } finally {
                if (session.isCurrent(generation)) _ui.update { it.copy(loading = false, loadingMore = false) }
            }
        }
    }

    private fun setFailure(error: MusicError, sources: Set<MusicSource>, base: MusicSearchUiState) {
        _ui.update { it.copy(error = error, providers = base.providers.filterNot { p -> p.source in sources } + sources.map { src ->
            MusicProviderState(src, error = error, next = base.providers.firstOrNull { p -> p.source == src }?.next)
        }) }
    }

    private fun rememberSearch() {
        val snapshot = _ui.value
        viewModelScope.launch {
            try { library.rememberSearch(normalizedQuery(snapshot.query),
                if (snapshot.metadata) snapshot.filters.copy(sources = setOf(MusicSource.MUSICBRAINZ)) else snapshot.filters,
                historyAllowed = true,
            ) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _ui.update { it.copy(historyError = "This search could not be saved locally.") } }
        }
    }
    private fun cacheSuggestions(page: MusicSearchState) {
        (page.tracks.map { it.title } + page.tracks.flatMap { it.credits }.map { it.name } + page.albums.map { it.title })
            .filter { it.isNotBlank() }.forEach { suggestionCache.add(it) }
        while (suggestionCache.size > 100) suggestionCache.remove(suggestionCache.first())
        _ui.update { it.copy(suggestions = suggestions(it.query)) }
    }
    private fun suggestions(query: String): List<String> = suggestionCache.filter {
        normalizedQuery(query).isBlank() || it.contains(normalizedQuery(query), ignoreCase = true)
    }.take(6)

    private companion object { val catalogSources = setOf(MusicSource.AUDIUS, MusicSource.ARCHIVE) }
}

/** Generation and round-robin cursor policy, independent of Compose and Android dispatchers. */
internal class MusicSearchSession {
    var generation: Long = 0; private set
    private var lastSource: MusicSource? = null
    private val consumed = mutableSetOf<MusicCursor>()
    fun resetPages() { consumed.clear(); lastSource = null }
    fun invalidate() { generation++ }
    fun isCurrent(value: Long) = generation == value
    fun nextSource(providers: List<MusicProviderState>): MusicSource? {
        val eligible = providers.filter { it.next != null && it.error == null && !it.loading }.map { it.source }.sortedBy { it.name }
        val next = eligible.firstOrNull { it.name > (lastSource?.name ?: "") } ?: eligible.firstOrNull()
        lastSource = next
        return next
    }
    fun acceptCursor(requested: MusicCursor?, returned: MusicCursor?): MusicCursor? {
        if (requested != null) consumed.add(requested)
        return returned?.takeUnless { it in consumed }
    }
}
