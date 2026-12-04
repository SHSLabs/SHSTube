package com.shslabs.shstube.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import java.awt.FileDialog
import java.awt.Frame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberTorrentFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit {
    val current = rememberUpdatedState(onPicked)
    val scope = rememberCoroutineScope()
    return {
        val dialog = FileDialog(null as Frame?, "Open a .torrent file", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> name.endsWith(".torrent", ignoreCase = true) }
        dialog.isVisible = true
        val file = dialog.files.firstOrNull()
        dialog.dispose()
        if (file != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    require(file.length() in 1..(16 * 1024 * 1024).toLong())
                    file.readBytes()
                }.getOrNull()
            }
            current.value(bytes)
        }
    }
}
