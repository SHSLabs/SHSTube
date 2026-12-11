package com.shslabs.shstube.feature.browser

import androidx.lifecycle.SavedStateHandle
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val browserModule = module {
    single { BrowserLibraryStore(File(androidContext().filesDir, "browser-library.json"), get()) }
    viewModel { BrowserViewModel(get(), get(), get(), get(), get()) }
    single { BrowserTabGroupStore(androidContext()) }
    viewModel { BrowserTabsViewModel(get<SavedStateHandle>(), get()) }
    viewModel { SitesViewModel(get(), get()) }
}
