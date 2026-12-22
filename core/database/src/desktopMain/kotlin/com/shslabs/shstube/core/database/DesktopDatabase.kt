package com.shslabs.shstube.core.database

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import com.shslabs.shstube.core.common.DesktopDirs
import java.io.File

internal actual fun buildDatabase(scope: org.koin.core.scope.Scope): SHSTubeDatabase =
    Room.databaseBuilder<SHSTubeDatabase>(File(DesktopDirs.data, "quicktube.db").absolutePath)
        .addMigrations(MIGRATION_10_11, MIGRATION_11_12)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .fallbackToDestructiveMigrationOnDowngrade(true)
        .build()
