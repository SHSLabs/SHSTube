package com.shslabs.shstube.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.ThemeMode
import com.shslabs.shstube.core.ui.readableWidth
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val vm = koinViewModel<SettingsViewModel>()
    val s by vm.settings.collectAsStateWithLifecycle()
    val spacing = MaterialTheme.spacing
    Scaffold(topBar = { SettingsTopBar("Appearance", onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).readableWidth()
                .verticalScroll(rememberScrollState()).padding(bottom = spacing.xxl),
        ) {
            GroupLabel("Theme")
            SettingsGroup {
                Column(Modifier.selectableGroup()) {
                    listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (mode, label) ->
                        RadioRow(label, s.themeMode == mode) { vm.update { it.copy(themeMode = mode) } }
                    }
                }
            }
            GroupLabel("Options")
            SettingsGroup {
                SwitchRow("Pure black", "Use black backgrounds in dark mode", s.amoled, QtIcons.DarkMode) { value ->
                    vm.update { it.copy(amoled = value) }
                }
            }
            GroupLabel("Accent")
            Text(
                "SHS blue is used in every theme. Wallpaper colours are not used.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = spacing.lg),
            )
        }
    }
}
