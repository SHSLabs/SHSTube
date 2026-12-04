package com.shslabs.shstube.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.shslabs.shstube.core.designsystem.SHSTubeTheme
import com.shslabs.shstube.core.model.AppSettings
import com.shslabs.shstube.core.model.ThemeMode

@Composable
fun AppSettings.isDark(): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** The app theme as configured in Settings → Appearance. */
@Composable
fun AppTheme(settings: AppSettings, content: @Composable () -> Unit) {
    SHSTubeTheme(
        darkTheme = settings.isDark(),
        accent = settings.accent,
        amoled = settings.amoled,
        dynamicColor = settings.dynamicColor,
        content = content,
    )
}
