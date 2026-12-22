package com.shubham.speakingclock.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.location.SafePlace
import com.shubham.speakingclock.location.SafePlaces
import com.shubham.speakingclock.location.SafeZone
import com.shubham.speakingclock.remote.AntiTheft
import com.shubham.speakingclock.remote.CallerName
import com.shubham.speakingclock.remote.Sos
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
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.WarningCard
import kotlinx.coroutines.launch
import java.util.Locale

/** One choice out of a few, as chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, text) -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(text) }) }
    }
}

private fun granted(c: Context, vararg p: String) = p.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun SosSection(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val pinned = remember(perm, s.sosEnabled) { Sos.isPinned(ctx) }
    var editMessage by remember { mutableStateOf(false) }
    var editCountdown by remember { mutableStateOf(false) }
    val set = { t: (AppSettings) -> AppSettings -> vm.update(Section.SOS, t) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.onResume() }

    Section("SOS button") {
        SwitchRow("SOS shortcut", s.sosEnabled, "Texts your location to all trusted numbers and calls the first one") { v ->
            set { it.copy(sosEnabled = v) }
            if (v) {
                val need = listOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE, Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION).filterNot { granted(ctx, it) }
                if (need.isNotEmpty()) { AppLock.allowExternalTrip(); ask.launch(need.toTypedArray()) }
            }
        }
        if (s.sosEnabled) {
            if (s.trustedNumbers().isEmpty()) WarningCard("Add a trusted number above, or SOS has nobody to tell.")
            if (remember(perm) { !Perms.sms(ctx) }) WarningCard("Send SMS permission is needed.", "Fix") { go(Screen.PERMISSIONS) }
            if (remember(perm) { !Perms.anyLocation(ctx) }) WarningCard("Without the location permission SOS is sent without your location.", "Fix") { go(Screen.PERMISSIONS) }
            if (!pinned) Button(onClick = {
                AppLock.allowExternalTrip()
                if (!Sos.requestPin(ctx)) vm.toast("This home screen does not accept shortcuts. Long-press the S-Prime icon and drag SOS out.")
            }) { Text("Add SOS to home screen") } else InfoRow("Home screen", "SOS icon added")
        }
        SwitchRow("Also call the primary trusted number", s.sosCall, s.guardAlertNumber.ifBlank { "No trusted number yet" }) { v -> set { it.copy(sosCall = v) } }
        ClickRow("Time to cancel", if (s.sosCountdownSec == 0) "None" else "${s.sosCountdownSec} s") { editCountdown = true }
        ClickRow("Message", "Edit") { editMessage = true }
        Hint(s.sosMessage)
        Hint("Tapping the SOS icon needs no PIN. The first SMS goes out at once; a second one follows with the exact location. " +
            "When you turn this off, Android greys out an icon already on the home screen; you can remove it by hand.")
    }
    if (editCountdown) NumberDialog("Seconds to cancel before SOS is sent", s.sosCountdownSec, 0, 30, onDismiss = { editCountdown = false }) { v ->
        set { it.copy(sosCountdownSec = v) }; editCountdown = false
    }
    if (editMessage) TextDialog("SOS message ({name})", s.sosMessage, onDismiss = { editMessage = false }) { v ->
        set { it.copy(sosMessage = v.ifBlank { it.sosMessage }) }; editMessage = false
    }
}

@Composable
fun AntiTheftSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val status by AntiTheft.status.collectAsState()
    val on = status.phase != AntiTheft.Phase.OFF
    val sensor = remember { AntiTheft.hasMotionSensor(ctx) }
    var editArm by remember { mutableStateOf(false) }
    var editGrace by remember { mutableStateOf(false) }
    val set = { t: (AppSettings) -> AppSettings -> vm.update(Section.NONE, t) }

    Section("Anti-theft alarm") {
        InfoRow("Status", when (status.phase) {
            AntiTheft.Phase.OFF -> "Off"
            AntiTheft.Phase.ARMING -> "Turning on – put the phone down"
            AntiTheft.Phase.WATCHING -> "ON – watching"
            else -> "ALARM"
        })
        if (on) Button(onClick = { AntiTheft.stop(ctx) }) { Text("Turn alarm off") }
        else Button(onClick = { vm.toast(AntiTheft.arm(ctx) ?: "Put the phone down. The alarm is on in ${s.theftArmSec} s.") }) { Text("Turn alarm on") }
        SwitchRow("Ring when the charger is unplugged", s.theftCharger, enabled = !on) { v -> set { it.copy(theftCharger = v) } }
        SwitchRow("Ring when the phone is moved", s.theftMotion && sensor, if (sensor) null else "This phone has no motion sensor",
            enabled = !on && sensor) { v -> set { it.copy(theftMotion = v) } }
        if (s.theftMotion && sensor && !on) Choice("Movement sensitivity", listOf(1 to "Low", 2 to "Medium", 3 to "High"), s.theftSensitivity) { v ->
            set { it.copy(theftSensitivity = v) }
        }
        ClickRow("Time to put the phone down", "${s.theftArmSec} s") { editArm = true }
        ClickRow("Time to enter the PIN before it rings", if (s.theftGraceSec == 0) "None" else "${s.theftGraceSec} s") { editGrace = true }
        SwitchRow("Also text the trusted numbers", s.theftSms, "With the phone's location") { v -> set { it.copy(theftSms = v) } }
        if (remember(perm) { Build.VERSION.SDK_INT >= 34 && !ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() })
            WarningCard("Allow full-screen notifications, so the PIN screen can open over the lock screen.", "Fix") {
                AppLock.allowExternalTrip()
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))) }
            }
        if (remember(perm) { !Settings.canDrawOverlays(ctx) })
            WarningCard("If the screen is already on and unlocked, Android shows only a notification to tap (the alarm still rings). " +
                "Allow \"Display over other apps\" to open the PIN screen directly.", "Allow") {
                AppLock.allowExternalTrip()
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }
            }
        Hint("Rings at full volume, even on silent, until the S-Prime PIN is entered. A power cut looks the same as unplugging the charger. " +
            "The movement alarm keeps the processor awake, so it uses more battery while it is on. Switching the phone off silences it; " +
            "it carries on after the phone is started and unlocked again.")
    }
    if (editArm) NumberDialog("Seconds to put the phone down", s.theftArmSec, 3, 120, onDismiss = { editArm = false }) { v ->
        set { it.copy(theftArmSec = v) }; editArm = false
    }
    if (editGrace) NumberDialog("Seconds to enter the PIN", s.theftGraceSec, 0, 60, onDismiss = { editGrace = false }) { v ->
        set { it.copy(theftGraceSec = v) }; editGrace = false
    }
}

@Composable
fun SafePlacesSection(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val version by vm.runtimeVersion.collectAsState()
    val places = remember(s.safePlacesJson) { SafePlaces.list(s) }
    var editing by remember { mutableStateOf<SafePlace?>(null) }
    var deleting by remember { mutableStateOf<SafePlace?>(null) }
    val set = { t: (AppSettings) -> AppSettings -> vm.update(Section.SAFE_PLACES, t) }

    Section("Safe places (${places.size})") {
        SwitchRow("Tell the trusted numbers by SMS", s.safeEnabled, "When this phone leaves or reaches a safe place") { v -> set { it.copy(safeEnabled = v) } }
        if (s.safeEnabled) {
            if (s.trustedNumbers().isEmpty()) WarningCard("Add a trusted number above, or there is nobody to tell.")
            if (remember(perm) { !Perms.sms(ctx) }) WarningCard("Send SMS permission is needed.", "Fix") { go(Screen.PERMISSIONS) }
            val problem = remember(perm, version) {
                if (Perms.anyLocation(ctx) && !Perms.fineLocation(ctx)) "Precise location is needed; \"approximate\" is too vague"
                else LocationRecorder.precheck(ctx, fromBackground = true)
            }
            if (problem != null) WarningCard("$problem.", "Fix") { go(Screen.PERMISSIONS) }
        }
        places.forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { editing = p }) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge)
                    val state = remember(version, p) { SafePlaces.state(ctx, p) }
                    Text("Safe within ${SafeZone.distanceLabel(p.radiusM)}" + when {
                        !s.safeEnabled -> ""
                        state == SafeZone.State.INSIDE || state == SafeZone.State.LEAVING -> " · here now"
                        state == SafeZone.State.OUTSIDE -> " · away"
                        else -> " · not checked yet"
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { editing = p }) { Text("Edit") }
                IconButton(onClick = { deleting = p }) { Icon(Icons.Filled.Delete, "Delete ${p.name}") }
            }
        }
        OutlinedButton(onClick = { editing = SafePlace(System.currentTimeMillis(), "", Double.NaN, Double.NaN, 1000) }) { Text("Add place") }
        SwitchRow("SMS when leaving", s.safeOnLeave) { v -> set { it.copy(safeOnLeave = v) } }
        SwitchRow("SMS when arriving", s.safeOnArrive) { v -> set { it.copy(safeOnArrive = v) } }
        SwitchRow("SMS if location is turned off", s.safeTellIfOff, "Otherwise no message could wrongly look like \"still there\"") { v -> set { it.copy(safeTellIfOff = v) } }
        MinuteChoice("Check every", s.safeCheckMin, listOf(5, 10, 15, 30), min = 5, max = 120, onChange = { v -> set { it.copy(safeCheckMin = v) } })
        remember(version) { vm.runtime.string(RuntimeState.SAFE_STATUS) }.takeIf { it.isNotBlank() && s.safeEnabled }?.let { Hint("Last check: $it") }
        Hint("Leaving is checked twice, about a minute and a half apart, before an SMS is sent, because phone locations sometimes jump. " +
            "So a message can come a few minutes after the check interval, and later still if Android is saving battery. " +
            "Each message is a normal SMS from this phone's SIM.")
    }

    editing?.let { p ->
        PlaceDialog(vm, p, onDismiss = { editing = null }) { new ->
            SafePlaces.forget(ctx, new.id); set { SafePlaces.save(it, new) }; editing = null
        }
    }
    deleting?.let { p ->
        ConfirmDialog("Delete \"${p.name}\"?", "No more messages are sent about this place.", "Delete", onDismiss = { deleting = null }) {
            SafePlaces.forget(ctx, p.id); set { SafePlaces.remove(it, p.id) }
        }
    }
}

/** Adds or edits one place. A new place has no coordinates yet (NaN). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceDialog(vm: AppViewModel, place: SafePlace, onDismiss: () -> Unit, onSave: (SafePlace) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(place.name) }
    var point by remember { mutableStateOf(if (place.lat.isNaN()) "" else String.format(Locale.US, "%.6f, %.6f", place.lat, place.lon)) }
    var radius by remember { mutableStateOf(place.radiusM.toString()) }
    var finding by remember { mutableStateOf(false) }
    val parsed = SafeZone.parsePoint(point)
    val metres = radius.toIntOrNull()?.takeIf { it in 100..50_000 }

    val locate = {
        finding = true
        scope.launch {
            val (loc, problem) = LocationRecorder.fixOnly(ctx, fromBackground = false)
            finding = false
            if (loc != null) point = String.format(Locale.US, "%.6f, %.6f", loc.latitude, loc.longitude) else vm.toast(problem ?: "No location")
        }
        Unit
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onResume()
        if (Perms.anyLocation(ctx)) locate() else vm.toast("Needs the Location permission")
    }

    AlertDialog(onDismissRequest = {}, title = { Text(if (place.name.isEmpty()) "Add safe place" else "Edit safe place") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it.take(30) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (name.isBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Home", "School", "Tuition").forEach { q -> FilterChip(selected = false, onClick = { name = q }, label = { Text(q) }) }
                }
                OutlinedTextField(point, { point = it }, label = { Text("Location") }, modifier = Modifier.fillMaxWidth(),
                    isError = point.isNotBlank() && parsed == null,
                    supportingText = { Text(if (point.isNotBlank() && parsed == null) "No coordinates found. Use the form 18.520430, 73.856744"
                        else "In Google Maps, press and hold the place, copy the two numbers and paste them here.") })
                OutlinedButton(enabled = !finding, onClick = {
                    if (Perms.anyLocation(ctx)) locate()
                    else { AppLock.allowExternalTrip(); ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
                }) { Text(if (finding) "Finding…" else "Use where I am now") }
                OutlinedTextField(radius, { radius = it.filter(Char::isDigit).take(5) }, label = { Text("Safe distance (metres)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = metres == null,
                    supportingText = { Text(if (metres == null) "Between 100 and 50000" else "Up to ${SafeZone.distanceLabel(metres)} away is safe") })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(500, 1000, 2000, 5000).forEach { m -> FilterChip(selected = metres == m, onClick = { radius = "$m" }, label = { Text(SafeZone.distanceLabel(m)) }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && parsed != null && metres != null,
                onClick = { onSave(place.copy(name = name.trim(), lat = parsed!!.first, lon = parsed.second, radiusM = metres!!)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun CallerNameSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val ok = remember(perm) { CallerName.hasPermissions(ctx) }
    var editMessage by remember { mutableStateOf(false) }
    val set = { t: (AppSettings) -> AppSettings -> vm.update(Section.NONE, t) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onResume()
        if (CallerName.hasPermissions(ctx)) set { it.copy(callerEnabled = true) } else vm.toast("Needs the Phone, Call log and Contacts permissions")
    }

    Section("Caller name") {
        SwitchRow("Speak who is calling", s.callerEnabled && ok, if (ok) null else "Needs the Phone, Call log and Contacts permissions") { v ->
            if (v && !ok) { AppLock.allowExternalTrip(); ask.launch(CallerName.PERMISSIONS) } else set { it.copy(callerEnabled = v) }
        }
        ClickRow("What to say", s.callerMessage) { editMessage = true }
        Choice("How many times", (1..5).map { it to "$it" }, s.callerRepeat) { v -> set { it.copy(callerRepeat = v) } }
        Choice("Numbers not in your contacts", listOf(AppSettings.CALLER_UNKNOWN_SAY to "Say \"Unknown number\"",
            AppSettings.CALLER_UNKNOWN_DIGITS to "Read the number", AppSettings.CALLER_UNKNOWN_SKIP to "Say nothing"), s.callerUnknown) { v ->
            set { it.copy(callerUnknown = v) }
        }
        SwitchRow("Turn the ringtone down while speaking", s.callerLowerRing) { v -> set { it.copy(callerLowerRing = v) } }
        SwitchRow("Speak even on silent, vibrate or Do Not Disturb", s.callerWhenSilent) { v -> set { it.copy(callerWhenSilent = v) } }
        OutlinedButton(onClick = { CallerName.text(s, "", "Mom")?.let { vm.previewVoice(it) } }) { Text("Preview") }
        Hint("Uses the voice below and the media volume. It stops when you answer or decline. {caller} is the name in your contacts. " +
            "WhatsApp and other internet calls are not announced.")
    }
    if (editMessage) TextDialog("What to say ({caller})", s.callerMessage, singleLine = true, onDismiss = { editMessage = false }) { v ->
        set { it.copy(callerMessage = v.ifBlank { it.callerMessage }) }; editMessage = false
    }
}
