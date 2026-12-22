plugins {
    alias(libs.plugins.shstube.android.library.compose)
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.designsystem)
    implementation(projects.core.data)
    implementation(projects.core.download)
    implementation(projects.core.downloadsheet)
    implementation(libs.koin.androidx.compose)
    api(projects.core.media)
    api(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coil.compose)
}
