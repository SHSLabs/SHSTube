package com.shslabs.shstube.di

import com.shslabs.shstube.navigation.UrlRouter
import com.shslabs.shstube.BuildConfig
import com.shslabs.shstube.core.data.AndroidAssistantService
import com.shslabs.shstube.core.data.AssistantApiConfig
import com.shslabs.shstube.core.data.AssistantService
import com.shslabs.shstube.core.data.AssistantSession
import okhttp3.OkHttpClient
import org.koin.core.qualifier.named
import org.koin.dsl.module

val appModule = module {
    single(named("updateUrl")) { BuildConfig.UPDATE_API_URL }
    single { UrlRouter(get(), get()) }
    single { AssistantApiConfig(apiKey = BuildConfig.ASSISTANT_API_KEY) }
    // Do not inherit media/browser interceptors, cookie jars, caches, or request-header logging.
    single<AssistantService> { AndroidAssistantService(OkHttpClient(), get()) }
    single { AssistantSession(get()) }
}
