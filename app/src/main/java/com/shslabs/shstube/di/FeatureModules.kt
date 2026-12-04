package com.shslabs.shstube.di

import com.shslabs.shstube.feature.browser.browserModule
import com.shslabs.shstube.feature.gallery.galleryModule
import com.shslabs.shstube.feature.home.homeModule
import com.shslabs.shstube.feature.library.libraryModule
import com.shslabs.shstube.feature.search.searchModule
import com.shslabs.shstube.feature.settings.settingsModule
import com.shslabs.shstube.feature.tools.toolsModule
import com.shslabs.shstube.feature.video.videoModule

/** Add a feature's Koin module here when adding a new feature module. */
val featureModules = listOf(appModule, homeModule, searchModule, videoModule, libraryModule,
    browserModule, settingsModule, toolsModule, galleryModule,
)
