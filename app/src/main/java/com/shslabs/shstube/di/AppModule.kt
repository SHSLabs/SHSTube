package com.shslabs.shstube.di

import com.shslabs.shstube.navigation.UrlRouter
import com.shslabs.shstube.BuildConfig
import com.shslabs.shstube.core.data.AndroidAssistantService
import com.shslabs.shstube.core.data.AssistantApiConfig
import com.shslabs.shstube.core.data.AssistantService
import com.shslabs.shstube.core.data.AssistantSession
import org.koin.core.qualifier.named
import org.koin.dsl.module

val appModule = module {
    single(named("updateUrl")) { BuildConfig.UPDATE_API_URL }
    single { UrlRouter(get(), get()) }
    single {
        AssistantApiConfig(BuildConfig.AGNES_BASE_URL, BuildConfig.AGNES_MODEL, BuildConfig.ASSISTANT_API_KEY_PLACEHOLDER)
    }
    single<AssistantService> { AndroidAssistantService(get(), get(), get()) }
    single { AssistantSession(get()) }
}
