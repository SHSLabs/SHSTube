plugins {
    alias(libs.plugins.shstube.android.feature)
}

dependencies {
    implementation(projects.core.media)
    implementation(projects.core.playerui)
}
