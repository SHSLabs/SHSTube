plugins {
    alias(libs.plugins.shstube.kmp.library)
}

// Linux libtorrent installs SIGSEGV/SIGBUS handlers. Chain them with HotSpot's handlers
// when the opt-in native loopback test runs in this worker.
if (providers.environmentVariable("SHSTUBE_LIVE").orNull == "1" && System.getProperty("os.name") == "Linux") {
    tasks.withType<Test>().matching { it.name == "desktopTest" }.configureEach {
        val jsig = javaLauncher.get().metadata.installationPath.file("lib/libjsig.so").asFile
        if (jsig.isFile) environment("LD_PRELOAD", listOfNotNull(jsig.path, System.getenv("LD_PRELOAD")).joinToString(":"))
    }
}

kotlin {
    android { withHostTest {} }
    sourceSets.commonMain.dependencies {
        api(projects.core.model)
        implementation(projects.core.common)
        implementation(projects.core.data)
        implementation(projects.core.analytics)
        implementation(projects.core.database)
        implementation(projects.core.extractor)
        implementation(projects.core.datastore)
        implementation(libs.kotlinx.serialization.json)
        implementation(libs.okhttp)
        implementation(libs.libtorrent4j)
    }
    sourceSets.androidMain.dependencies {
        implementation(libs.androidx.core.ktx)
        implementation(libs.androidx.lifecycle.service)
        implementation(libs.androidx.media3.extractor)
        implementation(libs.androidx.media3.muxer)
        implementation(libs.jump3r)
        implementation(libs.libtorrent4j.android.arm)
        implementation(libs.libtorrent4j.android.arm64)
        implementation(libs.libtorrent4j.android.x86)
        implementation(libs.libtorrent4j.android.x64)
        // Photo posts with music (TikTok, Instagram) are made into a video with their sound.
        implementation(libs.androidx.media3.transformer)
    }
    sourceSets.desktopMain.dependencies {
        runtimeOnly(libs.libtorrent4j.linux)
        runtimeOnly(libs.libtorrent4j.windows)
        runtimeOnly(libs.libtorrent4j.macos)
    }
    sourceSets.desktopTest.dependencies {
        implementation(projects.core.ytdlp)
        implementation(projects.core.database)
        implementation(libs.androidx.sqlite.bundled)
    }
    sourceSets.getByName("androidHostTest").dependencies {
        implementation(libs.junit)
    }
}
