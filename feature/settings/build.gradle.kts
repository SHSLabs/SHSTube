plugins {
    alias(libs.plugins.shstube.android.feature)
}

dependencies {
    implementation(projects.core.update)
    implementation(projects.core.playerui)
}
