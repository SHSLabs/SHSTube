package com.shslabs.shstube.feature.home

import com.shslabs.shstube.feature.home.music.MusicDetailsViewModel
import com.shslabs.shstube.feature.home.music.MusicLocalPlaylistViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val homeModule = module {
    viewModel { HomeViewModel(get(), get(), get(), get(), get()) }
    viewModel { TorrentsViewModel(get()) }
    viewModel { YouTubeSearchViewModel(get(), get()) }
    viewModel { MusicViewModel(get()) }
    viewModel { parameters -> MusicDetailsViewModel(get(), parameters.get(), parameters.get()) }
    viewModel { p -> MusicLocalPlaylistViewModel(get(), get(), p.get()) }
    viewModel { BulkViewModel(get(), get(), get()) }
    viewModel { p -> BulkJobViewModel(p.get(), get(), get()) }
}
