package com.shslabs.shstube.core.download

import org.koin.dsl.module

actual val downloadModule: org.koin.core.module.Module = module {
    single<TorrentManager> { LibtorrentManager(DesktopTorrentPlatform(), get(), get(), get()) }
    single { MusicDownloadGate(get(), get(), get(), get()) }
    single { MusicDownloadCoordinator(get(), get(), get(), get(), get(), get()) }
    single<DownloadManager> { DesktopDownloadEngine(get(), get(), get(), get(), getOrNull(), get(), get(), get(), get()) }
}
