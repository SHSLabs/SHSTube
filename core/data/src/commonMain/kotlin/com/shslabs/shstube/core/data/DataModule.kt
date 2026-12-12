package com.shslabs.shstube.core.data

import com.shslabs.shstube.core.data.music.musicDataModule
import com.shslabs.shstube.core.database.databaseModule
import com.shslabs.shstube.core.datastore.datastoreModule
import com.shslabs.shstube.core.extractor.extractorModule
import org.koin.dsl.module

val dataModule = module {
    includes(databaseModule, datastoreModule, extractorModule, platformDataModule, musicDataModule)
    // yt-dlp (self-updating) stands in when NewPipe can't read a video; resolved lazily, it isn't bound in tests.
    single<MediaRepository> { MediaRepositoryImpl(get()) { getKoin().getOrNull<com.shslabs.shstube.core.extractor.UniversalExtractor>() } }
    single<SettingsRepository> { SettingsRepositoryImpl(get()) }
    single<SearchHistoryRepository> { SearchHistoryRepositoryImpl(get()) }
    single<PlaybackHistoryRepository> { PlaybackHistoryRepositoryImpl(get(), get(), get()) }
    single<SavedVideosRepository> { SavedVideosRepositoryImpl(get()) }
    single<LocalPlaylistRepository> { LocalPlaylistRepositoryImpl(get(), get(), get()) }
    single<SubscriptionRepository> { SubscriptionRepositoryImpl(get(), get()) }
    single { ForYouFeed(get(), get(), get()) }
    single { BackupManager(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
