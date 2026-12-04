package com.shslabs.shstube.feature.tools

import com.shslabs.shstube.core.designsystem.icon.QtIcons
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.common.Permissions
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.PillButton
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.designsystem.QtCard
import com.shslabs.shstube.core.designsystem.IconTile
import com.shslabs.shstube.core.designsystem.pressable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.height
import com.shslabs.shstube.core.designsystem.QtTopBar
import com.shslabs.shstube.core.ui.EmptyBox
import com.shslabs.shstube.core.ui.ErrorBox
import com.shslabs.shstube.core.ui.readableWidth
import com.shslabs.shstube.core.ui.LoadingBox
import org.koin.compose.viewmodel.koinViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun StorageCleanScreen(onBack: () -> Unit) {
    val vm = koinViewModel<StorageCleanViewModel>()
    val items by vm.items.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf("cache", "parts")) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.scan() }
    Scaffold(topBar = { QtTopBar("Storage clean", onBack) }) { pad ->
        val list = items
        if (list == null) LoadingBox(Modifier.fillMaxSize().padding(pad))
        else Column(Modifier.fillMaxSize().padding(pad)) {
            Column(Modifier.padding(20.dp)) {
                Text("${Format.bytes(storage.first)}", style = MaterialTheme.typography.headlineMedium)
                Text("used of ${Format.bytes(storage.second)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { if (storage.second > 0) storage.first.toFloat() / storage.second else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(8.dp), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp)
            }
            QtCard {
                list.forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    Row(
                        Modifier.fillMaxWidth().pressable(scaleDown = 0.985f, onClick = { selected = if (c.key in selected) selected - c.key else selected + c.key })
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconTile(when (c.key) { "cache" -> QtIcons.CleaningServices; "parts" -> QtIcons.Downloading; else -> QtIcons.Delete }, size = 38.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(c.title, style = MaterialTheme.typography.bodyLarge)
                            Text(c.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(Format.bytes(c.bytes), style = MaterialTheme.typography.labelLarge)
                        Checkbox(c.key in selected, { selected = if (c.key in selected) selected - c.key else selected + c.key })
                    }
                }
            }
            val total = list.filter { it.key in selected }.sumOf { it.bytes }
            PillButton("Clean ${Format.bytes(total)}", onClick = {
                vm.clean(selected) { Toast.makeText(context, "Freed ${Format.bytes(total)}", Toast.LENGTH_SHORT).show() }
            }, modifier = Modifier.fillMaxWidth().padding(16.dp), enabled = total > 0)
        }
    }
}

@Composable
fun LargeFilesScreen(onBack: () -> Unit) {
    val vm = koinViewModel<LargeFilesViewModel>()
    val files by vm.files.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf<Uri>()) }
    val perms = Permissions.mediaRead
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.scan() }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) { vm.removeLocal(selected); selected = emptySet() }
    }
    LaunchedEffect(Unit) {
        if (Permissions.mediaUsable(context)) vm.scan()
        else permLauncher.launch(perms)
    }
    Scaffold(
        topBar = { QtTopBar("Large files", onBack) },
        bottomBar = {
            if (selected.isNotEmpty()) PillButton("Delete ${selected.size} (${Format.bytes(files.orEmpty().filter { it.uri in selected }.sumOf { it.size })})", onClick = {
                if (Build.VERSION.SDK_INT >= 30) {
                    val pi = MediaStore.createDeleteRequest(context.contentResolver, selected.toList())
                    deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    val deleted = selected.filterTo(mutableSetOf()) {
                        runCatching { context.contentResolver.delete(it, null, null) }.getOrDefault(0) > 0
                    }
                    vm.removeLocal(deleted)
                    selected = selected - deleted
                    if (selected.isNotEmpty()) Toast.makeText(
                        context, "Couldn't delete ${selected.size} selected ${if (selected.size == 1) "file" else "files"}", Toast.LENGTH_LONG,
                    ).show()
                }
            }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), icon = QtIcons.Delete)
        },
    ) { pad ->
        val list = files
        when {
            list == null -> LoadingBox(Modifier.fillMaxSize().padding(pad))
            list.isEmpty() -> EmptyBox("No large files", "Nothing over 10 MB was found", Modifier.fillMaxSize().padding(pad))
            else -> LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                item { Text("${list.size} files · ${Format.bytes(list.sumOf { it.size })}", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall) }
                items(list, key = { it.uri.toString() }) { f ->
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = if (f.uri in selected) selected - f.uri else selected + f.uri }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(f.path?.removePrefix("/storage/emulated/0")?.substringBeforeLast('/') ?: f.mime, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Text(Format.bytes(f.size), style = MaterialTheme.typography.bodyMedium)
                        Checkbox(f.uri in selected, { selected = if (f.uri in selected) selected - f.uri else selected + f.uri })
                    }
                }
            }
        }
    }
}

@Composable
fun AppManagerScreen(onBack: () -> Unit) {
    val vm = koinViewModel<AppManagerViewModel>()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val spacing = MaterialTheme.spacing
    var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var pendingUninstalls by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var inFlightPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val uninstalling = pendingUninstalls.isNotEmpty()

    fun finishCurrentUninstall() {
        pendingUninstalls = ArrayList(pendingUninstalls.drop(1))
        inFlightPackage = null
        if (pendingUninstalls.isEmpty()) {
            selected = arrayListOf()
            vm.load()
        }
    }

    val uninstall = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // A cancelled confirmation still advances; only Android decides whether to remove the app.
        finishCurrentUninstall()
    }
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(pendingUninstalls.firstOrNull(), inFlightPackage) {
        if (inFlightPackage != null) return@LaunchedEffect
        val packageName = pendingUninstalls.firstOrNull() ?: return@LaunchedEffect
        inFlightPackage = packageName
        try {
            uninstall.launch(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
                    .putExtra(Intent.EXTRA_RETURN_RESULT, true),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app is available to confirm this uninstall.", Toast.LENGTH_LONG).show()
            finishCurrentUninstall()
        } catch (_: SecurityException) {
            Toast.makeText(context, "Android did not allow this uninstall request.", Toast.LENGTH_LONG).show()
            finishCurrentUninstall()
        }
    }
    Scaffold(
        topBar = { QtTopBar("App uninstaller", onBack) },
        bottomBar = {
            if (selected.isNotEmpty() || uninstalling) {
                Button(
                    onClick = {
                        // Snapshot the alphabetical list; launch the next app only after a result.
                        pendingUninstalls = ArrayList(apps.orEmpty().filter { it.packageName in selected }.map { it.packageName })
                    },
                    modifier = Modifier.fillMaxWidth().readableWidth().navigationBarsPadding().padding(spacing.lg),
                    enabled = !uninstalling && apps != null,
                    shape = MaterialTheme.shapes.medium,
                    elevation = null,
                ) {
                    Icon(QtIcons.Delete, contentDescription = null)
                    Text(
                        if (uninstalling) "Uninstalling…" else "Uninstall ${selected.size} selected",
                        modifier = Modifier.padding(start = spacing.sm),
                    )
                }
            }
        },
    ) { pad ->
        val list = apps
        when {
            error != null -> ErrorBox(
                message = error.orEmpty(),
                onRetry = { vm.load() },
                modifier = Modifier.fillMaxSize().padding(pad).readableWidth(),
            )
            list == null -> LoadingBox(Modifier.fillMaxSize().padding(pad))
            list.isEmpty() -> EmptyBox(
                "No apps to uninstall", "System apps and this app are excluded.",
                Modifier.fillMaxSize().padding(pad).readableWidth(), icon = QtIcons.Apps,
            )
            else -> Column(Modifier.fillMaxSize().padding(pad).readableWidth()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.sm)) {
                    Text("${list.size} installed apps · ${selected.size} selected", style = MonoTextStyle)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        TextButton(
                            onClick = { selected = ArrayList(list.map { it.packageName }) },
                            enabled = !uninstalling && selected.size != list.size,
                            shape = MaterialTheme.shapes.medium,
                        ) { Text("Select all") }
                        TextButton(
                            onClick = { selected = arrayListOf() },
                            enabled = !uninstalling && selected.isNotEmpty(),
                            shape = MaterialTheme.shapes.medium,
                        ) { Text("Clear") }
                    }
                    if (uninstalling) {
                        Text(
                            "${pendingUninstalls.size} confirmations remaining",
                            style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                LazyColumn(Modifier.weight(1f)) {
                    items(list, key = { it.packageName }) { a ->
                        val checked = a.packageName in selected
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(
                                    value = checked,
                                    enabled = !uninstalling,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        selected = ArrayList(if (it) selected + a.packageName else selected - a.packageName)
                                    },
                                )
                                .padding(horizontal = spacing.lg, vertical = spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                        ) {
                            AppManagerIcon(a.packageName, vm)
                            Column(Modifier.weight(1f)) {
                                Text(a.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(a.version.takeIf { it.isNotBlank() }?.let { "v$it" }, Format.bytes(a.apkSize),
                                        if (a.installed > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(a.installed)) else null)
                                        .filterNotNull().joinToString(" · "),
                                    style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !uninstalling)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppManagerIcon(packageName: String, vm: AppManagerViewModel) {
    val size = MaterialTheme.spacing.xxxxl
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState<Bitmap?>(null, packageName, sizePx, vm) {
        value = vm.loadIcon(packageName, sizePx)
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size))
    } else {
        Icon(QtIcons.Apps, contentDescription = null, modifier = Modifier.size(size), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
