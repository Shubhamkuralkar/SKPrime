package com.shubham.speakingclock.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.launch

@Composable
fun ShareScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val files by vm.shareFiles.collectAsState()
    val received by vm.shareReceived.collectAsState()
    val running by vm.shareRunning.collectAsState()
    val url by vm.shareUrl.collectAsState()
    var allowUpload by remember { mutableStateOf(false) }
    var useCode by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf<java.io.File?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addShareFiles(uris)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = exporting; exporting = null
        if (uri != null && f != null) scope.launch { vm.toast(if (vm.exportReceived(f, uri)) "Saved ${f.name}" else "Save failed") }
    }

    Page {
        if (running && url != null) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Open this in a browser on the same Wi-Fi:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(url!!, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (useCode && code.isNotBlank()) Text("Access code: $code", color = MaterialTheme.colorScheme.onPrimaryContainer)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("url", url))
                        vm.toast("Address copied")
                    }) { Text("Copy") }
                    Button(onClick = { vm.stopSharing() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Stop sharing") }
                }
            }
        }

        Section("Files to share (${files.size})") {
            Button(onClick = { AppLock.allowExternalTrip(); picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Add files") }
            if (files.isEmpty()) Text("No files added yet.")
            files.forEach { f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(if (f.size >= 0) Cleaner.mb(f.size) else "?", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.removeShareFile(f.uri) }) { Text("Remove") }
                }
            }
        }

        if (!running) Section("Options") {
            SwitchRow("Allow uploads to this phone", allowUpload, "Receiver's browser can also send files to you") { allowUpload = it }
            SwitchRow("Require an access code", useCode, "Browser must enter this code first") { useCode = it; if (!it) code = "" }
            if (useCode) androidx.compose.material3.OutlinedTextField(code, { code = it.filter(Char::isLetterOrDigit).take(8) },
                label = { Text("Access code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.startSharing(allowUpload, code) }, enabled = files.isNotEmpty() || allowUpload, modifier = Modifier.fillMaxWidth()) {
                Text("Start sharing")
            }
            Hint("Both devices must be on the same Wi-Fi. The server runs only while sharing is on and serves ONLY the files " +
                "above — never the rest of your phone. It stops when you tap Stop or leave. Plain HTTP on your local network; " +
                "nothing goes to the internet. Some public/guest Wi-Fi blocks device-to-device traffic.")
        }

        if (received.isNotEmpty()) Section("Received files (${received.size})") {
            received.forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text("${Cleaner.mb(r.size)} · ${TimeUtil.formatDateTime(r.at)}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { AppLock.allowExternalTrip(); exporting = r.file; exporter.launch(r.name) }) { Text("Save") }
                    TextButton(onClick = { vm.deleteReceived(r.file) }) { Text("Delete") }
                }
            }
            Hint("Files other devices uploaded, kept in S-Prime's storage. Use Save to copy one into your Downloads/Files.")
        }
    }
}
