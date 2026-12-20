package com.shslabs.shstube.di

import com.shslabs.shstube.navigation.UrlRouter
import com.shslabs.shstube.BuildConfig
import org.koin.core.qualifier.named
import org.koin.dsl.module

val appModule = module {
    single(named("updateUrl")) { BuildConfig.UPDATE_API_URL }
    single { UrlRouter(get(), get()) }
}
