package com.shubham.speakingclock.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.data.VaultItem
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.launch

@Composable
fun VaultScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val items by vm.vaultItems.collectAsState()
    val scope = rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<VaultItem?>(null) }
    var exportItem by remember { mutableStateOf<VaultItem?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            val n = vm.importToVault(uris)
            busy = false
            vm.toast("Locked $n file(s) in the vault")
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val item = exportItem; exportItem = null
        if (uri != null && item != null) scope.launch {
            vm.toast(if (vm.exportVaultItem(item, uri)) "Exported ${item.name}" else "Export failed")
        }
    }

    Page {
        Section("Media lock") {
            Button(onClick = { AppLock.allowExternalTrip(); picker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Locking…" else "Add files to vault")
            }
            Hint("Pick photos, videos or any files. They are copied into S-Prime, encrypted with a key in the Android " +
                "Keystore, and shown only here behind your PIN. Nothing is uploaded. After adding, you can delete the " +
                "originals from their gallery/files app. Use Export to get a file back out.")
        }

        Section("Locked files (${items.size})") {
            if (items.isEmpty()) Text("The vault is empty.")
            items.forEach { item ->
                Row(Modifier.fillMaxWidth().clickable(enabled = item.isImage) {
                    scope.launch { viewing = vm.loadVaultImage(item) }
                }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.bodyMedium)
                        Text("${Cleaner.mb(item.sizeBytes)} · ${TimeUtil.formatDateTime(item.addedAt)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.isImage) Text("View", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { AppLock.allowExternalTrip(); exportItem = item; exporter.launch(item.name) }) { Text("Export") }
                    TextButton(onClick = { removing = item }) { Text("Remove") }
                }
            }
        }
    }

    viewing?.let { b -> PhotoDialog("Locked photo", b, null) { viewing = null } }
    removing?.let { item ->
        ConfirmDialog("Remove from vault?", "\"${item.name}\" will be permanently deleted from the vault. " +
            "If you didn't export it, it's gone.", "Remove", onDismiss = { removing = null }) { vm.removeVaultItem(item) }
    }
}
