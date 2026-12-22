package com.shubham.speakingclock.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.WarningCard
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens Android's storage manager ("Free up space"), falling back to the storage settings page. */
fun openSystemStorage(ctx: Context) {
    AppLock.allowExternalTrip()
    val tries = listOf(Intent(StorageManager.ACTION_MANAGE_STORAGE), Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    for (i in tries) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { }
    }
}

private fun openAppInfo(ctx: Context, pkg: String) {
    AppLock.allowExternalTrip()
    runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
}

/** Result of the one-tap clean, shared by the dashboard button and this screen. */
@Composable
fun CleanResultDialog(freed: Long, otherAppsCache: Long?, onDismiss: () -> Unit, onDetails: (() -> Unit)?) {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Cleanup completed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cleanup completed. Freed ${Cleaner.mb(freed)}.")
                Text("This cleared S-Prime's own cache. " + (otherAppsCache?.let {
                    "Other apps hold about ${Cleaner.mb(it)} of cache; Android only lets you clear that yourself, in its storage settings."
                } ?: "Android does not let an app clear other apps' caches; use the system storage settings for that."),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            Row {
                TextButton(onClick = { openSystemStorage(ctx); onDismiss() }) { Text("Android storage") }
                if (onDetails != null) TextButton(onClick = { onDetails(); onDismiss() }) { Text("Details") }
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CleanupScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val info by vm.cleanup.collectAsState()
    val perm by vm.permTick.collectAsState()
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<Long?>(null) }
    var loadingApps by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<Cleaner.Picked>() }
    val selected = remember { mutableStateListOf<Uri>() }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteResult by remember { mutableStateOf<String?>(null) }
    val selectedBig = remember { mutableStateListOf<Uri>() }
    var confirmBig by remember { mutableStateOf(false) }
    val bigFilesList by vm.bigFiles.collectAsState()

    LaunchedEffect(perm) { loadingApps = true; vm.refreshCleanup(withApps = true).join(); loadingApps = false }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val files = withContext(Dispatchers.IO) { Cleaner.describe(ctx, uris) }
            picked.clear(); picked.addAll(files)
            selected.clear()   // nothing is pre-selected: the user ticks each file to delete
        }
    }

    Page {
        Section("Storage") {
            val st = info?.storage
            if (st != null) {
                InfoRow("Available", "${Cleaner.gb(st.freeBytes)} of ${Cleaner.gb(st.totalBytes)}")
                LinearProgressIndicator(progress = { if (st.totalBytes > 0) 1f - st.freeBytes.toFloat() / st.totalBytes else 0f },
                    modifier = Modifier.fillMaxWidth())
            } else InfoRow("Available", "…")
            InfoRow("S-Prime cache", info?.ownCache?.let(Cleaner::mb) ?: "…")
            InfoRow("All apps' cache", info?.let { i -> i.allAppsCache?.let(Cleaner::mb) ?: "needs Usage access" } ?: "…")
            InfoRow("Recoverable (estimate)", info?.let { i -> Cleaner.mb(i.ownCache + (i.allAppsCache ?: 0)) } ?: "…")
            InfoRow("Last cleanup", info?.takeIf { it.lastAt > 0 }?.let { "${TimeUtil.formatDateTime(it.lastAt)} · freed ${Cleaner.mb(it.lastFreed)}" } ?: "never")
            Button(onClick = { scope.launch { result = vm.cleanOwnCache() } }, modifier = Modifier.fillMaxWidth()) {
                Text("CLEAN S-PRIME CACHE")
            }
            OutlinedButton(onClick = { openSystemStorage(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Open Android storage manager") }
            Hint("A normal app can only clear its own cache. Other apps' caches, thumbnails and files can be cleared only by you, " +
                "in Android's storage settings. Clearing cache does not free RAM.")
        }

        Section("Apps with the most cache") {
            when {
                info?.apps == null && !loadingApps -> WarningCard("Grant Usage access to see each app's cache size.", "Fix") { go(Screen.PERMISSIONS) }
                loadingApps && info?.apps == null -> Text("Measuring…")
                info?.apps.isNullOrEmpty() -> Text("No app cache found.")
                else -> info?.apps?.forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable { openAppInfo(ctx, a.packageName) }, verticalAlignment = Alignment.CenterVertically) {
                        Text(a.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(Cleaner.mb(a.cacheBytes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Hint("Tap an app to open its App info page, then Storage › Clear cache. Android shows each app's cache; S-Prime cannot clear it for you.")
        }

        Section("Largest files (pick a folder)") {
            val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) { AppLock.allowExternalTrip(); selectedBig.clear(); vm.scanLargest(uri) }
            }
            OutlinedButton(onClick = { AppLock.allowExternalTrip(); treePicker.launch(null) }) { Text("Choose folder to scan") }
            Hint("Scans a folder you choose (e.g. Download, DCIM, WhatsApp) and lists its files biggest first, so you can " +
                "delete large ones. Nothing is deleted without ticking it and confirming. Other folders are never touched.")
            when {
                bigFilesList == null -> {}
                bigFilesList!!.isEmpty() -> Text("No files found in that folder.")
                else -> {
                    bigFilesList!!.take(60).forEach { f ->
                        Row(Modifier.fillMaxWidth().clickable { if (f.uri in selectedBig) selectedBig.remove(f.uri) else selectedBig.add(f.uri) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = f.uri in selectedBig, onCheckedChange = { c -> if (c) selectedBig.add(f.uri) else selectedBig.remove(f.uri) })
                            Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(Cleaner.mb(f.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Button(onClick = { confirmBig = true }, enabled = selectedBig.isNotEmpty()) {
                        Text("Delete selected (${selectedBig.size})")
                    }
                }
            }
        }

        Section("Temporary files you choose") {
            Hint("Pick files such as old downloads, logs or .tmp files with Android's file picker. Nothing is deleted automatically: " +
                "you tick each file and confirm. Photos, videos and documents are never removed unless you select them yourself.")
            OutlinedButton(onClick = { AppLock.allowExternalTrip(); picker.launch(arrayOf("*/*")) }) { Text("Choose files…") }
            if (picked.isNotEmpty()) {
                picked.forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { if (f.uri in selected) selected.remove(f.uri) else selected.add(f.uri) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = f.uri in selected, onCheckedChange = { c -> if (c) selected.add(f.uri) else selected.remove(f.uri) })
                        Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(if (f.sizeBytes >= 0) Cleaner.mb(f.sizeBytes) else "?", style = MaterialTheme.typography.bodySmall)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty()) { Text("Delete selected (${selected.size})") }
                    OutlinedButton(onClick = { picked.clear(); selected.clear() }) { Text("Clear list") }
                }
            }
        }
    }

    result?.let { freed -> CleanResultDialog(freed, info?.allAppsCache, onDismiss = { result = null }, onDetails = null) }
    if (confirmDelete) {
        val files = picked.filter { it.uri in selected }
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete ${files.size} file(s)?") },
            text = {
                Text("These files will be permanently deleted:\n" + files.joinToString("\n") { "• ${it.name}" } +
                    "\n\nTotal ${Cleaner.mb(files.sumOf { it.sizeBytes.coerceAtLeast(0) })}. This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val (freed, failed) = withContext(Dispatchers.IO) { Cleaner.deletePicked(ctx, files) }
                        picked.removeAll { p -> files.any { it.uri == p.uri } && p.name !in failed }
                        selected.clear()
                        deleteResult = "Cleanup completed. Freed ${Cleaner.mb(freed)}." +
                            if (failed.isNotEmpty()) "\nCould not delete: ${failed.joinToString()}" else ""
                        vm.refreshCleanup()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
    if (confirmBig) {
        val files = (bigFilesList ?: emptyList()).filter { it.uri in selectedBig }
        AlertDialog(onDismissRequest = { confirmBig = false }, title = { Text("Delete ${files.size} file(s)?") },
            text = { Text("Permanently delete:\n" + files.take(15).joinToString("\n") { "• ${it.name} (${Cleaner.mb(it.sizeBytes)})" } +
                (if (files.size > 15) "\n…and ${files.size - 15} more" else "") +
                "\n\nTotal ${Cleaner.mb(files.sumOf { it.sizeBytes })}. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBig = false
                    scope.launch {
                        val (freed, failed) = vm.deleteBig(files)
                        selectedBig.clear()
                        deleteResult = "Cleanup completed. Freed ${Cleaner.mb(freed)}." +
                            if (failed.isNotEmpty()) "\nCould not delete ${failed.size} file(s)." else ""
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmBig = false }) { Text("Cancel") } })
    }
    deleteResult?.let { msg ->
        AlertDialog(onDismissRequest = { deleteResult = null }, title = { Text("Cleanup result") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { deleteResult = null }) { Text("OK") } })
    }
}
