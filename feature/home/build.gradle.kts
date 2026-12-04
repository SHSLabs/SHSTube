plugins {
    alias(libs.plugins.shstube.kmp.feature)
}

kotlin {
    sourceSets.commonMain.dependencies {
        implementation(projects.core.download)
    }
}
