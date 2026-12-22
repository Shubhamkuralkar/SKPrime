package com.shubham.speakingclock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ChangePinFlow
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.PinPad
import com.shubham.speakingclock.ui.RecoveryQuestionForm
import com.shubham.speakingclock.ui.Section
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.FailedAttempt
import com.shubham.speakingclock.security.FrontCamera
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.WarningCard
import android.app.admin.DevicePolicyManager
import com.shubham.speakingclock.remote.CommandExecutor
import com.shubham.speakingclock.remote.Need
import com.shubham.speakingclock.remote.Tracking
import com.shubham.speakingclock.remote.WrongPinAlert
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val pm = remember { Graph.pin(ctx) }
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }
    var recovery by remember { mutableStateOf(false) }
    val view = LocalView.current
    val perm by vm.permTick.collectAsState()
    val attempts by vm.failedAttempts.collectAsState()
    var camAllowed by remember(perm) { mutableStateOf(FrontCamera.hasPermission(ctx)) }
    var explainCamera by remember { mutableStateOf(false) }
    var enableAfterGrant by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Bitmap?, String>?>(null) }
    var viewing by remember { mutableStateOf<Bitmap?>(null) }
    var confirmPhotos by remember { mutableStateOf(false) }
    var confirmHistory by remember { mutableStateOf(false) }
    var adminOn by remember(perm) { mutableStateOf(CommandExecutor.needMet(ctx, Need.ADMIN)) }
    var confirmAdminOff by remember { mutableStateOf(false) }
    var editGuardNumber by remember { mutableStateOf(false) }
    var editTrackNumber by remember { mutableStateOf(false) }
    var editWrongPinNumber by remember { mutableStateOf(false) }
    val rtv by vm.runtimeVersion.collectAsState()
    val tracking = remember(rtv) { Tracking.state(ctx) }
    val camPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        camAllowed = granted
        if (granted && enableAfterGrant) vm.update(Section.NONE) { it.copy(captureEnabled = true) }
        if (!granted) vm.toast("Camera permission denied – security capture stays off")
        enableAfterGrant = false
    }

    Page {
        Section("App PIN") {
            InfoRow("Status", "PIN set – app is protected")
            InfoRow("Recovery question", pm.recoveryQuestion().orEmpty().ifBlank { "not set" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { changing = true }) { Text("Change PIN") }
                OutlinedButton(onClick = { recovery = true }) { Text("Change recovery") }
            }
            OutlinedButton(onClick = { AppLock.unlocked = false }) { Text("Lock now") }
            Hint("The PIN protects only this app and its settings — it does not lock your phone. " +
                "It is stored as a salted PBKDF2 hash, encrypted with a key kept in the Android Keystore.")
            androidx.compose.material3.Text("Wrong attempts before a temporary lockout")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5 to "5", 10 to "10", 20 to "20", 0 to "No limit").forEach { (v, l) ->
                    FilterChip(selected = s.pinMaxAttempts == v, onClick = { vm.update(Section.NONE) { it.copy(pinMaxAttempts = v) } }, label = { Text(l) })
                }
            }
            Hint(if (s.pinMaxAttempts == 0)
                "No limit: wrong PINs are never locked out, so entry can be retried any number of times (e.g. a child dismissing a " +
                    "video alert). This also removes brute-force protection for the app lock and vault — use only if that is acceptable."
                else "After ${s.pinMaxAttempts} wrong attempts the app pauses entry with increasing delays (30 s, then longer).")
        }
        Section("Auto-lock") {
            androidx.compose.material3.Text("Lock when the app has been in the background for")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "Immediately", 30 to "30 s", 60 to "1 min", 300 to "5 min", 900 to "15 min").forEach { (v, l) ->
                    FilterChip(selected = s.lockAfterSec == v, onClick = { vm.update(Section.NONE) { it.copy(lockAfterSec = v) } }, label = { Text(l) })
                }
            }
            androidx.compose.material3.Text("Lock after inactivity inside the app")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "1 min", 2 to "2 min", 5 to "5 min", 10 to "10 min", 0 to "Never").forEach { (v, l) ->
                    FilterChip(selected = s.idleLockMin == v, onClick = { vm.update(Section.NONE) { it.copy(idleLockMin = v) } }, label = { Text(l) })
                }
            }
            Hint("Closing the app (Back or swiping it away) always locks it.")
        }

        Section("Uninstall protection") {
            InfoRow("Status", if (adminOn) "ON – S-Prime cannot be uninstalled" else "OFF")
            if (!adminOn) Button(onClick = { AppLock.allowExternalTrip(); runCatching { ctx.startActivity(adminIntent(ctx)) } }) {
                Text("Turn on protection")
            } else OutlinedButton(onClick = { confirmAdminOff = true }) { Text("Turn off protection") }
            SwitchRow("Alert SMS if protection is turned off", s.guardAlert,
                if (Perms.sms(ctx)) "Sent to your trusted number with the last recorded location" else "Needs Send SMS permission") { v ->
                vm.update(Section.NONE) { it.copy(guardAlert = v) }
            }
            ClickRow("Trusted number", s.guardAlertNumber.ifBlank { "Not set" }) { editGuardNumber = true }
            Hint("Uses Android's device admin with only the \"lock screen\" permission. While it is on, Android refuses to " +
                "uninstall S-Prime: someone must first turn it off in Settings › Security › Device admin apps, which needs your " +
                "phone unlocked. Android does not let any app ask for its own password at that step, so keep a strong phone " +
                "screen lock, and also turn on Android's Theft protection and Find My Device. A factory reset still removes everything.")

            val accessOn = com.shubham.speakingclock.applock.AppGuard.isAccessibilityEnabled(ctx)
            SwitchRow("Require PIN for S-Prime's own settings page", s.selfProtect,
                "Asks for the S-Prime PIN when someone opens S-Prime's App info, the uninstall dialog, or the Device-admin page") { v ->
                vm.update(Section.NONE) { it.copy(selfProtect = v) }
            }
            if (s.selfProtect && !accessOn) WarningCard(
                "Needs the Accessibility permission (the same one as App Lock). Turn on \"S-Prime App Lock\" in Accessibility.",
                "Open") { AppLock.allowExternalTrip(); runCatching { ctx.startActivity(com.shubham.speakingclock.applock.AppGuard.accessibilitySettingsIntent()) } }
            Hint("With this on, even someone who knows your phone's lock-screen PIN must enter the S-Prime PIN before they can " +
                "force-stop or uninstall S-Prime, or turn off uninstall protection. Settings screens differ by phone, so detection " +
                "is best-effort; it is bypassed in Safe Mode and by a factory reset.")
        }

        Section("Live tracking by SMS") {
            InfoRow("Status", tracking?.let {
                "ON – every ${it.intervalMin} min to ${it.to} until ${TimeUtil.formatDateTime(it.until)} (${it.sent} sent)"
            } ?: "Off")
            Text("Send the location every")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 30, 60).forEach { m ->
                    FilterChip(selected = s.trackIntervalMin == m, onClick = { vm.update(Section.NONE) { it.copy(trackIntervalMin = m) } },
                        label = { Text("$m min") })
                }
            }
            Text("For")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 4, 8, 24).forEach { h ->
                    FilterChip(selected = s.trackHours == h, onClick = { vm.update(Section.NONE) { it.copy(trackHours = h) } },
                        label = { Text("$h h") })
                }
            }
            ClickRow("Send to", s.trackNumber.ifBlank { s.guardAlertNumber.ifBlank { "Not set" }.let { "Trusted number ($it)" } }) { editTrackNumber = true }
            if (tracking == null) Button(onClick = {
                val problem = Tracking.start(ctx, s.trackIntervalMin, s.trackHours, s.trackNumber.ifBlank { s.guardAlertNumber })
                vm.toast(if (problem == null) "Live tracking started" else "Not started: $problem")
            }) { Text("Start tracking") }
            else OutlinedButton(onClick = { Tracking.stop(ctx); vm.toast("Live tracking stopped") }) { Text("Stop tracking") }
            Hint("Texts a map link of the phone's location at each interval, then stops by itself. By SMS: \"track 15 <key>\" " +
                "(or \"track 15 2h <key>\") sends the updates to the number that asked; \"track off <key>\" stops. Needs Location " +
                "\"Allow all the time\" and Send SMS. Each update is one normal SMS.")
        }

        Section("Wrong PIN alert by SMS") {
            SwitchRow("Text me after wrong PINs", s.wrongPinSms,
                if (Perms.sms(ctx)) "Includes the time and the phone's location" else "Needs Send SMS permission") { v ->
                if (v && WrongPinAlert.numbers(ctx).isEmpty()) editWrongPinNumber = true
                vm.update(Section.NONE) { it.copy(wrongPinSms = v) }
            }
            ClickRow("Alert number", s.wrongPinSmsNumber.ifBlank { s.guardAlertNumber.ifBlank { "Not set" }.let { "Trusted number ($it)" } }) {
                editWrongPinNumber = true
            }
            Text("Send after")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 3, 5).forEach { n ->
                    FilterChip(selected = s.wrongPinSmsAfter == n, onClick = { vm.update(Section.NONE) { it.copy(wrongPinSmsAfter = n) } },
                        label = { Text("$n wrong attempt${if (n > 1) "s" else ""}") })
                }
            }
            InfoRow("Phone screen lock", when {
                WrongPinAlert.watchesPhoneLock(ctx) -> "Watched too"
                adminOn -> "Not watched – turn uninstall protection off and on again"
                else -> "Not watched – turn on uninstall protection"
            })
            Hint("Covers wrong S-Prime PINs and, through uninstall protection, wrong PINs/patterns on the phone's own lock " +
                "screen. At most one SMS every 10 minutes. Android reports lock-screen attempts only after the phone has been " +
                "unlocked once since it was switched on.")
        }

        Section("Low-battery last location") {
            SwitchRow("Text my location when the battery is nearly empty", s.lowBatLocation,
                s.trustedNumbers().let { n -> if (n.isEmpty()) "Set a trusted number first (Uninstall protection above)" else "Sent once per discharge to ${n.size} trusted number(s)" }) { v ->
                vm.update(Section.MONITOR) { it.copy(lowBatLocation = v) }
            }
            Text("Send at")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(3, 5, 10, 15).forEach { p ->
                    FilterChip(selected = s.lowBatLocationLevel == p, onClick = { vm.update(Section.NONE) { it.copy(lowBatLocationLevel = p) } },
                        label = { Text("$p%") })
                }
            }
            Hint("If the phone is lost and its battery runs out, you still know where it was last. Uses the Wi-Fi/battery " +
                "monitor, so its small ongoing notification stays on while this is enabled. Re-arms after the phone is charged.")
        }

        Section("Security capture (wrong PIN)") {
            SwitchRow("Take a front-camera photo on wrong PINs", s.captureEnabled,
                if (camAllowed) "Camera permission granted" else "Needs camera permission") { v ->
                if (v) explainCamera = true else vm.update(Section.NONE) { it.copy(captureEnabled = false) }
            }
            Text("Start capturing after")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppSettings.CAPTURE_THRESHOLDS.forEach { n ->
                    FilterChip(selected = s.captureThreshold == n, onClick = { vm.update(Section.NONE) { it.copy(captureThreshold = n) } },
                        label = { Text("$n wrong attempts") })
                }
            }
            SwitchRow("Security notification", s.captureNotify, "Notify when the threshold is reached") { v ->
                vm.update(Section.NONE) { it.copy(captureNotify = v) }
            }
            SwitchRow("Delete photos after I've reviewed them", s.captureAutoDelete,
                "After you unlock and close the review, its photos are deleted") { v -> vm.update(Section.NONE) { it.copy(captureAutoDelete = v) } }
            OutlinedButton(onClick = {
                if (!camAllowed) { AppLock.allowExternalTrip(); camPermission.launch(Manifest.permission.CAMERA) }
                else scope.launch {
                    testing = true
                    testResult = vm.testFrontCamera(view.display?.rotation ?: 0)
                    testing = false
                }
            }, enabled = !testing) { Text(if (testing) "Testing…" else "Test front camera") }
            InfoRow("Front camera", if (FrontCamera.frontCameraId(ctx) != null) "available" else "not found on this device")
            Hint("Wrong PINs are always recorded with date and time. With capture on, from the chosen attempt onwards S-Prime " +
                "opens the front camera for about a second while its lock screen is on screen — Android's camera indicator will show. " +
                "Android blocks the camera for apps in the background or while the phone is locked; then the attempt is recorded and a " +
                "notification is shown instead. Photos are encrypted in the app's private storage, never uploaded, and viewable only here.")
        }

        Section("Failed PIN attempts") {
            if (attempts.isEmpty()) Text("No wrong PIN attempts recorded.")
            attempts.take(50).forEach { a -> AttemptRow(a) { name -> scope.launch { viewing = vm.loadPhoto(name) } } }
            if (attempts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmPhotos = true }, enabled = attempts.any { it.photoFile != null }) { Text("Delete photos") }
                OutlinedButton(onClick = { confirmHistory = true }) { Text("Clear history") }
            }
        }
    }

    if (explainCamera) ConfirmDialog("Use the front camera?",
        "When someone enters a wrong PIN ${s.captureThreshold} or more times, S-Prime will take one photo with the front camera " +
            "while its lock screen is open. Android shows its camera indicator; the photo stays encrypted on this phone and is " +
            "shown only after you unlock. You can turn this off at any time.", "Allow",
        onDismiss = { explainCamera = false }) {
        if (camAllowed) vm.update(Section.NONE) { it.copy(captureEnabled = true) }
        else { enableAfterGrant = true; AppLock.allowExternalTrip(); camPermission.launch(Manifest.permission.CAMERA) }
    }
    if (confirmAdminOff) ConfirmDialog("Turn off uninstall protection?",
        "S-Prime can then be uninstalled, and the SMS \"lock\" command stops working.", "Turn off",
        onDismiss = { confirmAdminOff = false }) {
        ctx.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(CommandExecutor.adminComponent(ctx))
        vm.toast("Protection turned off"); adminOn = false
    }
    if (editGuardNumber) TextDialog("Trusted number (with country code)", s.guardAlertNumber, singleLine = true,
        onDismiss = { editGuardNumber = false }) { v ->
        vm.update(Section.NONE) { it.copy(guardAlertNumber = SmsSender.normalize(v)) }; editGuardNumber = false
    }
    if (editTrackNumber) TextDialog("Tracking number (blank = trusted number)", s.trackNumber, singleLine = true,
        onDismiss = { editTrackNumber = false }) { v ->
        vm.update(Section.NONE) { it.copy(trackNumber = SmsSender.normalize(v)) }; editTrackNumber = false
    }
    if (editWrongPinNumber) TextDialog("Wrong-PIN alert number (blank = trusted number)", s.wrongPinSmsNumber, singleLine = true,
        onDismiss = { editWrongPinNumber = false }) { v ->
        vm.update(Section.NONE) { it.copy(wrongPinSmsNumber = SmsSender.normalize(v)) }; editWrongPinNumber = false
    }
    if (confirmPhotos) ConfirmDialog("Delete all captured photos?", "The attempt history is kept.", "Delete",
        onDismiss = { confirmPhotos = false }) { vm.deleteCapturedPhotos() }
    if (confirmHistory) ConfirmDialog("Clear failed-attempt history?", "Removes all records and photos.", "Clear",
        onDismiss = { confirmHistory = false }) { vm.clearAttemptHistory() }
    testResult?.let { (bmp, msg) -> PhotoDialog("Front camera test", bmp, msg) { testResult = null } }
    viewing?.let { bmp -> PhotoDialog("Captured photo", bmp, null) { viewing = null } }

    if (changing) FullScreen({ changing = false }) { ChangePinFlow { ok -> changing = false; if (ok) vm.toast("PIN changed") } }
    if (recovery) FullScreen({ recovery = false }) {
        var verified by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        if (!verified) PinPad("Current PIN", "Confirm it's you before changing recovery", error) { pin ->
            scope.launch {
                val r = withContext(Dispatchers.Default) { pm.verifyPin(pin) }
                if (r.ok) verified = true else error = if (r.lockedForMs > 0) "Locked for ${r.lockedForMs / 1000} s" else "Wrong PIN"
            }
        } else RecoveryQuestionForm("Change recovery question", "Used by \"Forgot PIN?\" on the lock screen.") { q, a ->
            scope.launch {
                withContext(Dispatchers.Default) { pm.changeRecovery(q, a) }
                recovery = false; vm.toast("Recovery question updated")
            }
        }
    }
}

@Composable
fun AttemptRow(a: FailedAttempt, onPhoto: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().let { m -> a.photoFile?.let { f -> m.clickable { onPhoto(f) } } ?: m },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${TimeUtil.formatDateTime(a.timeMillis)} · attempt ${a.attemptNo}", style = MaterialTheme.typography.bodyMedium)
            if (a.captureNote.isNotBlank()) Text(a.captureNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (a.photoFile != null) Text("View photo", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun PhotoDialog(title: String, bmp: Bitmap?, message: String?, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 420.dp), contentScale = ContentScale.Fit)
                else if (message == null) Text("The photo could not be decrypted.")
                if (message != null) Text(message)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun FullScreen(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) { content() }
    }
}
