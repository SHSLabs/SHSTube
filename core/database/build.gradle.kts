plugins {
    alias(libs.plugins.shstube.kmp.library)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    sourceSets.commonMain.dependencies {
        api(projects.core.model)
        implementation(projects.core.common)
        api(libs.androidx.room.runtime)
    }
    sourceSets.getByName("desktopTest").apply {
        resources.srcDir("schemas")
        dependencies { implementation(libs.androidx.sqlite.bundled) }
    }
    sourceSets.desktopMain.dependencies {
        implementation(libs.androidx.sqlite.bundled)
    }
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
}
