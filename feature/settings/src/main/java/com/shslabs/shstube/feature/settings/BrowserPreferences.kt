package com.shslabs.shstube.feature.settings

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.BrowserAdBlockRepository
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal fun BrowserPreferences() {
    val repo = koinInject<BrowserAdBlockRepository>()
    val state by repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var custom by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    fun change(action: suspend () -> Unit) = scope.launch {
        message = null
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "Could not apply browser settings" }
    }
    LaunchedEffect(repo) { change { repo.refreshIfDue() } }
    SettingsGroup {
        val status = when {
            state.loading -> "Reading filters…"
            state.updating -> "Updating filters…"
            state.updateFailed -> "Update incomplete · ${state.ruleCount} rules active"
            else -> "${state.ruleCount} network rules · Tap to update"
        }
        NavRow(QtIcons.Public, if (state.native) "adblock-rust" else "Kotlin filter engine", status) {
            if (!state.updating) change { repo.refreshIfDue(force = true) }
        }
        RowDivider()
        SwitchRow("YouTube ad filtering", "Applies when mobile YouTube reloads", state.options.youtube, QtIcons.PlayCircle) {
            enabled -> change { repo.configure(repo.state.value.options.copy(youtube = enabled)) }
        }
        RowDivider()
        SwitchRow("Browser background playback", "Continue supported media in the app player", state.options.background, QtIcons.PlayCircle) {
            enabled -> change { repo.configure(repo.state.value.options.copy(background = enabled)) }
        }
        RowDivider()
        NavRow(QtIcons.Public, "Custom network filters", "One Adblock Plus network rule per line") { custom = state.options.custom }
        state.allowedHosts.sorted().forEach { host ->
            RowDivider()
            NavRow(QtIcons.Public, host, "Allowed · Tap to resume filtering") { change { repo.setAllowed("https://$host", false) } }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    custom?.let { draft ->
        AlertDialog(onDismissRequest = { custom = null }, title = { Text("Custom network filters") },
            text = { OutlinedTextField(draft, { custom = it.take(32768) }, maxLines = 8, label = { Text("Network rules") }) },
            confirmButton = { TextButton({ change { repo.configure(repo.state.value.options.copy(custom = draft)); custom = null } }) { Text("Save") } },
            dismissButton = { TextButton({ custom = null }) { Text("Cancel") } })
    }
}
