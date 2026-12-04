package com.shslabs.shstube.core.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File

internal actual val platformDataModule: org.koin.core.module.Module = module {
    single<LibraryRepository> {
        val context = androidContext()
        LibraryRepositoryImpl(
            get(), get(),
            partsDir = File(context.noBackupFilesDir, "parts"),
            vaultRoot = File(context.filesDir, "vault"),
            scanFiles = { paths -> MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null) },
            legacyDownloadDirs = listOfNotNull(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "QuickTube"),
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "QuickTube") },
                File(context.filesDir, "QuickTube"),
            ),
        ) { get<SettingsRepository>().current().downloadDir }
    }
    single<BrowserRepository> {
        val prefs = androidContext().getSharedPreferences("sites", Context.MODE_PRIVATE)
        BrowserRepositoryImpl(get(), get(), get(), object : OneTimeFlags {
            override fun isSet(name: String) = prefs.getBoolean(name, false)
            override fun set(name: String) = prefs.edit().putBoolean(name, true).apply()
        })
    }
    single<BrowserAdBlockRepository> { androidBrowserAdBlockRepository(androidContext()) }
    single<GalleryRepository> { MediaStoreGalleryRepository(androidContext(), get()) }
}
