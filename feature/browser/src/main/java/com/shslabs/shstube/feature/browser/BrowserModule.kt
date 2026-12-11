package com.shslabs.shstube.feature.browser

import androidx.lifecycle.SavedStateHandle
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val browserModule = module {
    single { BrowserLibraryStore(File(androidContext().filesDir, "browser-library.json"), get()) }
    viewModel { BrowserViewModel(get(), get(), get(), get(), get()) }
    viewModel { BrowserTabsViewModel(get<SavedStateHandle>()) }
    viewModel { SitesViewModel(get(), get()) }
}
