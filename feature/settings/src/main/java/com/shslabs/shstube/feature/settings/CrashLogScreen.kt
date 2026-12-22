package com.shslabs.shstube.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.shslabs.shstube.core.common.CrashReport
import com.shslabs.shstube.core.common.CrashReports
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.ui.readableWidth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Crashes recorded on this phone, to copy or share with a bug report. [openNewest] shows the latest one at once (right
 * after a crash), and back then leaves the screen.
 */
@Composable
fun CrashLogScreen(onBack: () -> Unit, openNewest: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reports by remember { mutableStateOf<List<CrashReport>?>(null) }
    var openTime by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) {
            CrashReports.importSystemExits(context)
            CrashReports.list(context).also { CrashReports.markSeen(context) }
        }
        if (openNewest && openTime == null) openTime = list.firstOrNull()?.time
        reports = list
    }
    val open = reports?.firstOrNull { it.time == openTime }
    fun back() {
        if (open != null && !openNewest) openTime = null else onBack()
    }
    BackHandler(enabled = open != null && !openNewest) { openTime = null }

    val spacing = MaterialTheme.spacing
    Scaffold(topBar = { SettingsTopBar(if (open == null) "Crash log" else "Crash report", ::back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).readableWidth()
                .verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(bottom = spacing.xxl + LocalBottomBarHeight.current),
        ) {
            val list = reports ?: return@Column
            if (open != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Button(onClick = { copy(context, open) }, modifier = Modifier.weight(1f).heightIn(min = spacing.xxxxxl)) {
                        Icon(QtIcons.ContentCopy, null, modifier = Modifier.size(spacing.xl))
                        Text("Copy", Modifier.padding(start = spacing.sm))
                    }
                    OutlinedButton(onClick = { share(context, open) }, modifier = Modifier.weight(1f).heightIn(min = spacing.xxxxxl)) {
                        Icon(QtIcons.Share, null, modifier = Modifier.size(spacing.xl))
                        Text("Share", Modifier.padding(start = spacing.sm))
                    }
                }
                SelectionContainer {
                    Text(
                        "${open.summary}\n${open.text}", style = MonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(spacing.lg),
                    )
                }
            } else if (list.isEmpty()) {
                Text(
                    "No crashes recorded on this phone.", style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(spacing.lg),
                )
            } else {
                Text(
                    "Saved only on this phone. Nothing is sent unless you share it.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(spacing.lg),
                )
                SettingsGroup {
                    list.forEachIndexed { i, report ->
                        if (i > 0) RowDivider()
                        NavRow(QtIcons.Error, report.summary, trailing = time(report.time), tint = MaterialTheme.colorScheme.error) {
                            openTime = report.time
                        }
                    }
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { CrashReports.clear(context) }
                            reports = emptyList()
                        }
                    },
                    modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.sm).heightIn(min = spacing.xxxxxl),
                ) {
                    Icon(QtIcons.Delete, null, modifier = Modifier.size(spacing.xl))
                    Text("Delete all", Modifier.padding(start = spacing.sm))
                }
            }
        }
    }
}

private fun time(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

private fun copy(context: Context, report: CrashReport) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("SHS Tube crash report", "${report.summary}\n${report.text}"))
    // Android 13+ confirms a copy itself.
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

private fun share(context: Context, report: CrashReport) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "SHS Tube crash report")
        .putExtra(Intent.EXTRA_TEXT, "${report.summary}\n${report.text}")
    runCatching { context.startActivity(Intent.createChooser(send, "Share crash report")) }
}
