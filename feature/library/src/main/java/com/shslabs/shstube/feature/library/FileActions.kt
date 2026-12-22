package com.shslabs.shstube.feature.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.shslabs.shstube.core.model.DownloadTask
import java.io.File

object FileActions {
    /** Null when the file is somewhere that can't be handed to other apps, rather than a crash. */
    private fun uri(context: Context, path: String): Uri? =
        runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", File(path)) }.getOrNull()

    fun share(context: Context, tasks: List<DownloadTask>) {
        val files = tasks.filter { File(it.filePath).exists() }
        if (files.isEmpty()) { Toast.makeText(context, "File not found", Toast.LENGTH_SHORT).show(); return }
        val uris = files.mapNotNull { uri(context, it.filePath) }
        if (uris.size < files.size) { Toast.makeText(context, "Couldn't share that file", Toast.LENGTH_SHORT).show(); return }
        val intent = if (files.size == 1) Intent(Intent.ACTION_SEND)
            .setType(files[0].mimeType)
            .putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share"))
    }

    fun openWith(context: Context, task: DownloadTask) {
        val uri = uri(context, task.filePath)
        if (uri == null) { Toast.makeText(context, "Couldn't open that file", Toast.LENGTH_SHORT).show(); return }
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, task.mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }
}
