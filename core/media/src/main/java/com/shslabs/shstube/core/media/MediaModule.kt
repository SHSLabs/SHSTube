package com.shslabs.shstube.core.media

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val mediaModule = module {
    single { PlayerController(androidContext(), get(), get(), get(), get(), get()) }
    single { VideoDecoderPack(androidContext(), get()) }
}
