package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.data.music.provider.*
import okhttp3.OkHttpClient
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Reuses the plain transport, never a session/browser client. All provider schedulers are process singletons. */
internal val musicDataModule = module {
    single {
        val media = get<com.shslabs.shstube.core.data.MediaRepository>()
        TubeCatalog(get(), fallbackSearch = { query ->
            val videos = try { media.search(query, com.shslabs.shstube.core.model.SearchFilter.VIDEOS).items }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
            videos.ifEmpty { PublicVideoSearch.search(query) }
        })
    }
    single<MusicClock> { systemMusicClock }
    single { ProviderRequestScheduler(get()) }
    single { MusicMediaHttp(get()) }
    single { MusicHistoryBoundary() }
    single { MusicLocalFiles(get(), get()) }
    single { MusicRightsPolicy() }
    single<MusicHttpTransport>(named("musicHttp")) {
        // OkHttpMusicTransport removes interceptors/cookies/authenticators and validates each redirect/DNS result.
        OkHttpMusicTransport(get<OkHttpClient>())
    }
    single<MusicCacheStore> { RoomMusicCacheStore(get()) }
    single { MusicCatalogCache(get(), get()) }
    single<MusicHttpTransport> { CachedMusicHttpTransport(get(named("musicHttp")), get(), get()) }
    single { AudiusDiscoveryHosts(get(), get(), get()) }
    single { AudiusProvider(get(), get()) }
    single { ArchiveProvider(get(), get(), get(), get()) }
    single<MusicMetadataEnricher> { MusicBrainzClient(get(), get(), get()) }
    single<MusicArtworkEnricher> { CoverArtClient(get(), get()) }
    single<MusicRepository> { MusicRepositoryImpl(listOf(get<AudiusProvider>(), get<ArchiveProvider>()), get(), get(), get(), get(), get()) }
    single<MusicLibraryRepository> { MusicLibraryRepositoryImpl(get(), get(), get(), get()) }
}
