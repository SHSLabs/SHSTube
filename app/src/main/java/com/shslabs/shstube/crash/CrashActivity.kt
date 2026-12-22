package com.shslabs.shstube.crash

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.feature.settings.CrashLogScreen
import com.shslabs.shstube.ui.AppTheme

/**
 * Shown over the app as it crashes. It runs in its own process (":crash", see the manifest), where nothing of the app
 * is started, so it can show the report even when the app can't get past launch.
 */
class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme(AppSettings()) { CrashLogScreen(onBack = ::finish, openNewest = true) }
        }
    }
}
