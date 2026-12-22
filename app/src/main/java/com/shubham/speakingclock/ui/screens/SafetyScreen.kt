package com.shubham.speakingclock.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.remote.CommandExecutor
import com.shubham.speakingclock.remote.MissedCallLoud
import com.shubham.speakingclock.remote.Need
import com.shubham.speakingclock.remote.RecordService
import com.shubham.speakingclock.remote.SimGuard
import com.shubham.speakingclock.remote.VideoAlert
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.MinuteChoice
import com.shubham.speakingclock.ui.NumberDialog
import com.shubham.speakingclock.ui.NumberListEditor
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.WarningCard
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SafetyScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val scope = rememberCoroutineScope()
    val photos by vm.capturedPhotos.collectAsState()
    var lostOn by remember(perm) { mutableStateOf(vm.lostActive()) }
    var confirmLost by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Bitmap?>(null) }
    var confirmClearPhotos by remember { mutableStateOf(false) }
    var editLostMsg by remember { mutableStateOf(false) }
    var editLostMin by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    var editNumber by remember { mutableStateOf(false) }
    var editDelay by remember { mutableStateOf(false) }
    var editLine by remember { mutableStateOf(false) }

    val phonePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.onResume()
        if (granted) { vm.authoriseSim(); vm.update(Section.NONE) { it.copy(simAlertEnabled = true) } }
    }
    val simReadable = remember(perm) { SimGuard.hasPermission(ctx) }

    Page {
        val trusted = s.trustedNumbers()
        Section("Trusted numbers (${trusted.size})") {
            NumberListEditor(trusted, "Add trusted numbers", "No trusted number yet.",
                onMakePrimary = { n -> vm.update(Section.NONE) { it.makePrimary(n) } },
                onRemove = { n -> vm.update(Section.NONE) { it.removeTrusted(n) } },
                onAdd = { list -> vm.update(Section.NONE) { it.addTrusted(list) } })
            Hint("SIM-change, uninstall, low-battery and wrong-PIN alerts are sent to ALL these numbers. " +
                "The primary number is also used for \"call me\" and the lost-phone screen's Call button. " +
                "Adding a number here removes it from the blocked list. Needs Send SMS.")
            if (!Perms.sms(ctx)) WarningCard("Send SMS permission is needed to text these alerts.", "Fix") { go(Screen.PERMISSIONS) }
        }

        SosSection(vm, go)
        SafePlacesSection(vm, go)
        AntiTheftSection(vm)

        Section("SIM-change alert") {
            SwitchRow("Alert if the SIM is changed", s.simAlertEnabled && simReadable,
                if (simReadable) "Current SIM: ${vm.simDescription()}" else "Needs phone permission",
                enabled = simReadable || s.simAlertEnabled) { v ->
                if (!v) vm.update(Section.NONE) { it.copy(simAlertEnabled = false) }
                else if (!simReadable) { AppLock.allowExternalTrip(); phonePerm.launch(Manifest.permission.READ_PHONE_STATE) }
                else { vm.authoriseSim(); vm.update(Section.NONE) { it.copy(simAlertEnabled = true) } }
            }
            if (s.simAlertEnabled && simReadable) OutlinedButton(onClick = { vm.authoriseSim() }) { Text("This is my SIM (save as authorised)") }
            Hint("If a different SIM is inserted, S-Prime notifies and texts your trusted number with the new carrier and last " +
                "known location. Android hides the SIM serial from apps, so a swap to the SAME carrier may not be detected.")
        }

        MissedCallSection(vm)

        Section("Lost mode") {
            InfoRow("Status", if (lostOn) "ACTIVE" else "Off")
            if (!lostOn) Button(onClick = { confirmLost = true }) { Text("Start lost mode now") }
            else Button(onClick = { vm.stopLostMode(); lostOn = false }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Stop lost mode") }
            ClickRow("Lost-screen message", "Edit") { editLostMsg = true }
            Hint(s.lostMessage)
            ClickRow("Send location every", "${s.lostLocationMin} min") { editLostMin = true }
            Hint("Locks the phone, rings loudly, shows an \"if found call…\" screen over the lock screen, and texts your location " +
                "to the trusted number at this interval. You can also trigger it remotely by SMS: \"lost <key>\" / \"found <key>\"; " +
                "\"lost <your message> <key>\" shows your own message, and the location goes to the number that sent it. " +
                "Entering your PIN in S-Prime ends it. For locking, turn on Uninstall protection (device admin) in Security.")
        }

        VideoAlertSection(vm)

        Section("Fake incoming call") {
            ClickRow("Caller name", s.fakeCallerName) { editName = true }
            ClickRow("Caller number", s.fakeCallerNumber) { editNumber = true }
            ClickRow("Start after", "${s.fakeCallDelaySec} s") { editDelay = true }
            ClickRow("Speak when answered (optional)", if (s.fakeCallLine.isBlank()) "None" else "Set") { editLine = true }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.testFakeCall(0) }) { Text("Fake call now") }
                OutlinedButton(onClick = { vm.testFakeCall(s.fakeCallDelaySec) }) { Text("After ${s.fakeCallDelaySec}s") }
            }
            Hint("Shows a realistic incoming-call screen so you can step away from an awkward moment. Also by SMS: \"fake call <key>\".")
        }

        Section("Captured photos (${photos.size})") {
            if (photos.isEmpty()) Text("No photos captured by SMS or lost mode yet.")
            photos.take(50).forEach { p ->
                Row(Modifier.fillMaxWidth().let { m -> p.file?.let { f -> m.clickable { scope.launch { viewing = vm.loadCapturedPhoto(f) } } } ?: m },
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${TimeUtil.formatDateTime(p.timeMillis)} · ${p.source}", style = MaterialTheme.typography.bodyMedium)
                        if (p.note.isNotBlank()) Text(p.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (p.file != null) Text("View", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (photos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmClearPhotos = true }, enabled = photos.any { it.file != null }) { Text("Delete photos") }
                OutlinedButton(onClick = { vm.clearSmsPhotos() }) { Text("Clear list") }
            }
            Hint("Photos from the SMS \"photo\" command. Encrypted on the phone, never uploaded, viewable only here.")
        }

        VoiceRecordings(ctx)
    }

    if (confirmLost) ConfirmDialog("Start lost mode?", "The phone will lock, ring loudly and show a lost-phone message. " +
        "Enter your PIN here to stop it. Useful to test, or if your phone is lost nearby.", "Start",
        onDismiss = { confirmLost = false }) { vm.startLostMode(); lostOn = true }
    if (confirmClearPhotos) ConfirmDialog("Delete all captured photos?", "The list is kept.", "Delete",
        onDismiss = { confirmClearPhotos = false }) { vm.deleteSmsPhotoFiles() }
    viewing?.let { b -> PhotoDialog("Captured photo", b, null) { viewing = null } }

    if (editLostMsg) TextDialog("Lost-screen message ({number})", s.lostMessage, onDismiss = { editLostMsg = false }) { v ->
        vm.update(Section.NONE) { it.copy(lostMessage = v.ifBlank { it.lostMessage }) }; editLostMsg = false
    }
    if (editLostMin) NumberDialog("Send location every (minutes)", s.lostLocationMin, 5, 120, onDismiss = { editLostMin = false }) { v ->
        vm.update(Section.NONE) { it.copy(lostLocationMin = v) }; editLostMin = false
    }
    if (editName) TextDialog("Fake caller name", s.fakeCallerName, singleLine = true, onDismiss = { editName = false }) { v ->
        vm.update(Section.NONE) { it.copy(fakeCallerName = v.ifBlank { it.fakeCallerName }) }; editName = false
    }
    if (editNumber) TextDialog("Fake caller number", s.fakeCallerNumber, singleLine = true, onDismiss = { editNumber = false }) { v ->
        vm.update(Section.NONE) { it.copy(fakeCallerNumber = v.ifBlank { it.fakeCallerNumber }) }; editNumber = false
    }
    if (editDelay) NumberDialog("Fake call delay (seconds)", s.fakeCallDelaySec, 0, 3600, onDismiss = { editDelay = false }) { v ->
        vm.update(Section.NONE) { it.copy(fakeCallDelaySec = v) }; editDelay = false
    }
    if (editLine) TextDialog("Spoken when answered", s.fakeCallLine, onDismiss = { editLine = false }) { v ->
        vm.update(Section.NONE) { it.copy(fakeCallLine = v) }; editLine = false
    }
}

/** Repeated missed calls from one number turn a silenced phone to full volume. */
@Composable
private fun MissedCallSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val granted = remember(perm) { MissedCallLoud.hasPermissions(ctx) }
    val dndOk = remember(perm) { CommandExecutor.needMet(ctx, Need.DND) }
    var editCount by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onResume()
        if (MissedCallLoud.hasPermissions(ctx)) vm.update(Section.NONE) { it.copy(missedLoudEnabled = true) }
        else vm.toast("Needs the Phone and Call log permissions")
    }

    Section("Missed calls → full volume") {
        SwitchRow("Turn silent off after repeated missed calls", s.missedLoudEnabled && granted,
            if (granted) "${s.missedLoudCount} missed calls from the same number within ${TimeUtil.durationLabel(s.missedLoudWindowMin.toLong())}"
            else "Needs the Phone and Call log permissions") { v ->
            if (v && !granted) { AppLock.allowExternalTrip(); ask.launch(MissedCallLoud.PERMISSIONS) }
            else vm.update(Section.NONE) { it.copy(missedLoudEnabled = v) }
        }
        ClickRow("Missed calls needed", "${s.missedLoudCount}") { editCount = true }
        MinuteChoice("Within", s.missedLoudWindowMin, listOf(5, 10, 15, 30, 60),
            onChange = { v -> vm.update(Section.NONE) { it.copy(missedLoudWindowMin = v) } })
        if (s.missedLoudEnabled && !dndOk) WarningCard("Without Do Not Disturb access Android does not let S-Prime turn silent mode off.",
            "Grant") { openNeedSettings(ctx, Need.DND) }
        Hint("Works from silent, vibrate and Do Not Disturb: the ringer goes to normal at 100% volume, so the next call is heard, " +
            "and a notification says who called. Answering, declining or calling back restarts the count. Hidden numbers are not counted. " +
            "The phone stays loud until you silence it again.")
    }
    if (editCount) NumberDialog("Missed calls from the same number", s.missedLoudCount, 1, 10, onDismiss = { editCount = false }) { v ->
        vm.update(Section.NONE) { it.copy(missedLoudCount = v) }; editCount = false
    }
}

/**
 * Any number of named videos (record one or pick a file) that the "video alert <name>" SMS command plays
 * full-screen over the lock screen until the S-Prime PIN is entered.
 */
@Composable
private fun VideoAlertSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    val videos = remember(refresh) { VideoAlert.list(ctx) }
    // Also true when S-Prime locked itself during a long recording: the video is still there to be named.
    var naming by remember { mutableStateOf(VideoAlert.hasPending(ctx)) }
    var copying by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<VideoAlert.Video?>(null) }
    var deleting by remember { mutableStateOf<VideoAlert.Video?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            copying = true
            val ok = withContext(Dispatchers.IO) { VideoAlert.stage(ctx, uri) }
            copying = false
            if (ok) naming = true else vm.toast("Could not read that video")
        }
    }
    val record = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        if (ok && VideoAlert.hasPending(ctx)) naming = true else VideoAlert.discardPending(ctx)
    }
    val startRecording = {
        AppLock.allowExternalTrip()
        runCatching { record.launch(VideoAlert.captureUri(ctx)) }.onFailure { vm.toast("No camera app found") }
        Unit
    }
    // Android refuses to open the camera app for us until S-Prime's own camera permission is granted.
    val cameraPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else vm.toast("Recording needs the Camera permission")
    }

    Section("Video alerts (${videos.size})") {
        if (videos.isEmpty()) Text("No videos yet. Add one for Mom, Dad, Brother – as many as you want.")
        videos.forEach { v ->
            val seconds by produceState<Int?>(null, v) { value = withContext(Dispatchers.IO) { VideoAlert.durationSec(v.file) } }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(v.name, style = MaterialTheme.typography.bodyLarge)
                    Text("video alert ${v.name.lowercase()} <key>" + (seconds?.let { " · $it s" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { VideoAlert.start(ctx, v.name) }) { Text("Play") }
                IconButton(onClick = { renaming = v }) { Icon(Icons.Filled.Edit, "Rename ${v.name}") }
                IconButton(onClick = { deleting = v }) { Icon(Icons.Filled.Delete, "Delete ${v.name}") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { AppLock.allowExternalTrip(); pick.launch("video/*") }, enabled = !copying) {
                Text(if (copying) "Copying…" else "Add video")
            }
            OutlinedButton(onClick = {
                if (ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startRecording()
                else { AppLock.allowExternalTrip(); cameraPerm.launch(Manifest.permission.CAMERA) }
            }, enabled = !copying) { Text("Record") }
        }
        Hint("Send the SMS shown under a name to play that video full-screen over the lock screen; the S-Prime PIN dismisses it. " +
            "With only one video saved, \"video alert <key>\" is enough. \"Play\" shows the real alert, so you need the PIN to close it. " +
            "Videos stay inside S-Prime and are never uploaded. " +
            "To let a child retry the PIN without locking the app, set \"Wrong attempts before a temporary lockout\" to No limit in Security.")
    }

    if (naming) VideoNameDialog("Whose video is this?", "", videos.map { it.name }, canReplace = true,
        onDismiss = { naming = false; VideoAlert.discardPending(ctx) }) { name ->
        naming = false
        vm.toast(if (VideoAlert.savePending(ctx, name)) "Video saved" else "Could not save the video")
        refresh++
    }
    renaming?.let { v ->
        VideoNameDialog("Rename video", v.name, videos.map { it.name } - v.name, canReplace = false, onDismiss = { renaming = null }) { name ->
            renaming = null
            if (!VideoAlert.rename(ctx, v, name)) vm.toast("Could not rename the video")
            refresh++
        }
    }
    deleting?.let { v ->
        ConfirmDialog("Delete \"${v.name}\"?", "The video is removed from S-Prime. This cannot be undone.", "Delete",
            onDismiss = { deleting = null }) { VideoAlert.delete(ctx, v); refresh++ }
    }
}

/** Asks for a video's name, with quick picks. A name in [taken] is replaced or refused, depending on [canReplace]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoNameDialog(
    title: String, initial: String, taken: List<String>, canReplace: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val name = VideoAlert.cleanName(text)
    val clash = taken.any { it.equals(name, true) }
    AlertDialog(onDismissRequest = {}, title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = clash,
                    supportingText = {
                        Text(when {
                            clash && canReplace -> "\"$name\" already exists and will be replaced."
                            clash -> "\"$name\" already exists."
                            else -> "Letters and numbers. You type this name in the SMS."
                        })
                    })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Mom", "Dad", "Brother", "Sister").filter { q -> taken.none { it.equals(q, true) } }.forEach { q ->
                        FilterChip(selected = name.equals(q, true), onClick = { text = q }, label = { Text(q) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotEmpty() && (canReplace || !clash)) {
                Text(if (clash && canReplace) "Replace" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Lists the clips recorded by the SMS "record" command, with play and delete. */
@Composable
private fun VoiceRecordings(ctx: Context) {
    var refresh by remember { mutableStateOf(0) }
    val files = remember(refresh) { RecordService.list(ctx) }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { runCatching { player.release() } } }
    val stop = {
        runCatching { if (player.isPlaying) player.stop() }
        runCatching { player.reset() }
        playing = null
    }
    Section("Voice recordings (${files.size})") {
        if (files.isEmpty()) Text("No recordings yet. Send \"record 20 <key>\" by SMS; the clip appears here to play.")
        files.take(50).forEach { f ->
            val isThis = playing == f.absolutePath
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(TimeUtil.formatDateTime(f.lastModified()), style = MaterialTheme.typography.bodyMedium)
                    Text("${f.length() / 1024} KB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    if (isThis) stop() else {
                        stop()
                        runCatching {
                            player.setDataSource(f.absolutePath)
                            player.setOnCompletionListener { playing = null }
                            player.prepare(); player.start(); playing = f.absolutePath
                        }.onFailure { playing = null }
                    }
                }) { Text(if (isThis) "Stop" else "Play") }
                TextButton(onClick = { if (isThis) stop(); f.delete(); refresh++ }) { Text("Delete") }
            }
        }
        if (files.isNotEmpty()) OutlinedButton(onClick = { stop(); files.forEach { it.delete() }; refresh++ }) { Text("Delete all") }
        Hint("Clips from the SMS \"record\" command. Stored only inside S-Prime (app-private), never uploaded. " +
            "The phone shows its microphone indicator while recording.")
    }
}
