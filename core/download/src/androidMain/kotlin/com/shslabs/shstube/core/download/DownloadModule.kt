package com.shslabs.shstube.core.download

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

actual val downloadModule: org.koin.core.module.Module = module {
    single { NetworkMonitor(androidContext()) }
    single<TorrentManager> { LibtorrentManager(AndroidTorrentPlatform(androidContext(), get()), get(), get(), get()) }
    single { DownloadNotifier(androidContext(), get(), get()) }
    single { MusicDownloadGate(get(), get(), get(), get()) }
    single { MusicDownloadCoordinator(get(), get(), get(), get(), get(), get()) }
    single<DownloadManager> { DownloadEngine(androidContext(), get(), get(), get(), get(), get(), get(), get(), get(), getOrNull(), get(), get(), get(), get()) }
}
