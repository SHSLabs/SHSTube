plugins {
    alias(libs.plugins.shstube.kmp.library)
}

kotlin {
    sourceSets.commonMain.dependencies {
        api(projects.core.model)
    }
    sourceSets.androidMain.dependencies {
        implementation(libs.androidx.core.ktx)
    }
}
