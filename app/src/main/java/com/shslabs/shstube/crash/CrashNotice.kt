package com.shslabs.shstube.crash

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.shslabs.shstube.core.common.CrashReports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** After a crash the user didn't see (in the background, or in native code): offers its report on the next open. */
@Composable
fun CrashNotice(onView: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var show by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val unseen = withContext(Dispatchers.IO) {
            CrashReports.importSystemExits(context)
            CrashReports.hasUnseen(context)
        }
        if (unseen) show = true
    }
    if (!show) return
    fun close() {
        CrashReports.markSeen(context)
        show = false
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("SHS Tube stopped unexpectedly") },
        text = { Text("A crash report was saved on this phone. Nothing is sent unless you share it.") },
        confirmButton = {
            TextButton(onClick = {
                close()
                onView()
            }) { Text("View report") }
        },
        dismissButton = { TextButton(onClick = ::close) { Text("Close") } },
    )
}
