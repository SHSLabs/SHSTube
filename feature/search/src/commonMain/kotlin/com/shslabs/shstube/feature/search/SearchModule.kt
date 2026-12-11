package com.shslabs.shstube.feature.search

import com.shslabs.shstube.feature.search.music.MusicSearchViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val searchModule = module {
    viewModel { SearchViewModel(get(), get()) }
    viewModel { SearchResultsViewModel(get()) }
    viewModel { p -> MusicSearchViewModel(get(), get(), get(), p[0], p[1]) }
}
