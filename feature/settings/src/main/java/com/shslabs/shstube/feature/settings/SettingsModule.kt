package com.shslabs.shstube.feature.settings

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val settingsModule = module {
    viewModel { SettingsViewModel(get(), get(), get()) }
    viewModel { AssistantViewModel(get(), get(), get()) }
    viewModel { AssistantSettingsViewModel(get(), get()) }
}
