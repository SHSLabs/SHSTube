plugins {
    alias(libs.plugins.shstube.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android { withHostTest {} }
    sourceSets.commonMain.dependencies {
        api(projects.core.model)
        implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.14.0")
        implementation("io.ktor:ktor-client-okhttp:3.6.2")
        api(projects.core.common)
        implementation(projects.core.database)
        implementation(projects.core.datastore)
        implementation(projects.core.extractor)
        implementation(libs.kotlinx.serialization.json)
        implementation(libs.okhttp)
    }
    sourceSets.androidMain.dependencies {
        implementation(libs.okhttp)
        implementation(libs.androidx.core.ktx)
    }
    sourceSets.desktopMain.dependencies {
        implementation(libs.okhttp)
    }
    sourceSets.desktopTest.dependencies {
        implementation(projects.core.database)
        implementation(libs.androidx.sqlite.bundled)
    }
    sourceSets.getByName("androidHostTest").apply {
        kotlin.srcDir("src/desktopTest/kotlin/com/shslabs/shstube/core/data/music")
        kotlin.include("MusicIdentityTest.kt", "MusicProviderTest.kt", "MusicSchedulerTest.kt", "MusicCacheTest.kt")
        resources.srcDir("src/desktopTest/resources")
        dependencies {
            implementation(libs.junit)
            implementation(projects.core.database)
            implementation(libs.androidx.sqlite.bundled)
        }
    }
}
