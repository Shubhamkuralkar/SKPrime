package com.shubham.speakingclock.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.ProfileSetup
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TimeRow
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
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Central settings hub. Feature-specific settings live on their own screens (to avoid duplicated
 * controls); here they are summarised and one tap away.
 */
@Composable
fun SettingsScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val recipients by vm.recipients.collectAsState()
    val scope = rememberCoroutineScope()
    var editProfile by remember { mutableStateOf(false) }
    var editBirthdayMsg by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<String?>(null) }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                val json = vm.exportBackup()
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
            }.isSuccess
            vm.toast(if (ok) "Settings backed up" else "Backup failed")
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            pendingImport = runCatching {
                withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
            }.getOrNull()
            if (pendingImport == null) vm.toast("Could not read file")
        }
    }

    Page {
        Section("Profile") {
            InfoRow("Name", listOf(s.userName, s.userSurname).filter { it.isNotBlank() }.joinToString(" "))
            InfoRow("Date of birth", if (s.dobMillis > 0L) {
                val age = com.shubham.speakingclock.clock.BirthdayScheduler.ageOn(s.dobMillis, java.time.LocalDate.now(TimeUtil.zone()))
                TimeUtil.formatDate(s.dobMillis) + (age?.let { " · $it years" } ?: "")
            } else "Not set")
            OutlinedButton(onClick = { editProfile = true }) { Text("Edit profile") }
            Hint("Your name personalises every greeting, reminder and SMS report. Anyone can use S-Prime — set your own name here.")
        }

        Section("Birthday greeting") {
            SwitchRow("Wish me a happy birthday", s.birthdayEnabled, enabled = s.dobMillis > 0L || s.birthdayEnabled) { v ->
                vm.update(Section.BIRTHDAY) { it.copy(birthdayEnabled = v) }
            }
            if (s.dobMillis <= 0L) Hint("Set your date of birth above to enable this.")
            SwitchRow("Say it aloud", s.birthdayVoice) { v -> vm.update(Section.NONE) { it.copy(birthdayVoice = v) } }
            TimeRow("Greet at", s.birthdayTimeMin) { v -> vm.update(Section.BIRTHDAY) { it.copy(birthdayTimeMin = v) } }
            ClickRow("Message", "Edit") { editBirthdayMsg = true }
            Hint(s.birthdayMessage)
            Hint("Placeholders: {name}, {age}")
            OutlinedButton(onClick = { vm.testBirthday() }) { Text("Test greeting") }
        }

        TapBrightnessSection(vm)

        Section("Speaking clock") {
            ClickRow("Interval", if (s.fullHoursOnly) "Full hours" else TimeUtil.durationLabel(s.clockIntervalMin.toLong())) { go(Screen.CLOCK) }
            ClickRow("Active hours", "${TimeUtil.minutesLabel(s.clockStartMin)} – ${TimeUtil.minutesLabel(s.clockEndMin)}") { go(Screen.CLOCK) }
            ClickRow("Voice & language", when {
                s.voiceName.isNotBlank() -> s.voiceName
                s.voiceGender != "any" -> s.voiceGender.replaceFirstChar { it.uppercase() }
                else -> "Default"
            }) { go(Screen.CLOCK) }
            ClickRow("Speed / pitch", "%.1f× / %.1f".format(s.speechRate, s.speechPitch)) { go(Screen.CLOCK) }
        }

        Section("Mobile usage") {
            ClickRow("Usage limit", TimeUtil.durationLabel(s.usageThresholdMin.toLong())) { go(Screen.USAGE) }
            ClickRow("Notification sound", if (s.alertSoundUri.isBlank()) "Default" else "Custom") { go(Screen.USAGE) }
        }

        Section("Location & SMS") {
            ClickRow("Location interval", TimeUtil.durationLabel(s.locationIntervalMin.toLong())) { go(Screen.LOCATION) }
            ClickRow("SMS recipients", "${recipients.size} of ${AppViewModel.MAX_RECIPIENTS}") { go(Screen.SMS) }
            ClickRow("Daily report time", if (s.dailyEnabled) TimeUtil.minutesLabel(s.dailyTimeMin) else "Off") { go(Screen.SMS) }
            ClickRow("Monthly report", if (s.monthlyEnabled) "Day ${s.monthlyDay}, ${TimeUtil.minutesLabel(s.monthlyTimeMin)}" else "Off") { go(Screen.SMS) }
        }

        Section("Wi-Fi Reminder") {
            ClickRow("Wi-Fi announcements", if (s.wifiEnabled) "On · ${if (s.wifiVoice) "voice" else "notification"}" else "Off") { go(Screen.WIFI) }
            ClickRow("Active hours", "${TimeUtil.minutesLabel(s.wifiStartMin)} – ${TimeUtil.minutesLabel(s.wifiEndMin)}") { go(Screen.WIFI) }
        }

        Section("Battery Announcements") {
            ClickRow("Low-battery warning", if (s.batteryEnabled) "Below ${s.batteryThreshold}%" else "Off") { go(Screen.BATTERY) }
            ClickRow("Silent hours", "Speak ${TimeUtil.minutesLabel(s.batteryStartMin)} – ${TimeUtil.minutesLabel(s.batteryEndMin)}") { go(Screen.BATTERY) }
        }

        Section("Device Cleanup") {
            ClickRow("Storage, cache & largest files", "Open") { go(Screen.CLEANUP) }
            ClickRow("Media lock (vault)", "Open") { go(Screen.VAULT) }
            ClickRow("Wi-Fi file share", "Open") { go(Screen.SHARE) }
            val last = vm.runtime.long(RuntimeState.CLEAN_LAST_AT)
            Hint("Last cleanup: " + if (last > 0) TimeUtil.formatDateTime(last) else "never")
        }

        Section("Security") {
            ClickRow("Change PIN", "Open") { go(Screen.SECURITY) }
        }

        Section("SMS Commands & Protection") {
            ClickRow("SMS remote commands", if (s.cmdEnabled) "On" else "Off") { go(Screen.COMMANDS) }
            ClickRow("Safety & anti-theft", if (s.simAlertEnabled) "SIM alert on" else "Open") { go(Screen.SAFETY) }
            ClickRow("Uninstall protection", "Open") { go(Screen.SECURITY) }
        }

        Section("App Lock") {
            ClickRow("Lock apps behind the PIN", if (s.appLockEnabled) "On · ${s.lockedPackages.split(',').count { it.isNotBlank() }} app(s)" else "Off") { go(Screen.APP_LOCK) }
        }

        Section("Security Capture") {
            ClickRow("Front-camera capture", if (s.captureEnabled) "On · after ${s.captureThreshold} wrong PINs" else "Off") { go(Screen.SECURITY) }
            ClickRow("Security notification", if (s.captureNotify) "On" else "Off") { go(Screen.SECURITY) }
        }

        Section("Application Branding") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.sprime_logo), "S-Prime logo", Modifier.size(64.dp))
                Column {
                    Text("S-Prime", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Version $version", style = MaterialTheme.typography.bodySmall)
                    Text(ctx.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SwitchRow("Show logo on the dashboard", s.showLogo) { v -> vm.update(Section.NONE) { it.copy(showLogo = v) } }
            Hint("Personal speaking clock and safety assistant. Works offline; nothing is uploaded.")
        }

        Section("Permissions & battery") {
            ClickRow("Permission status", "Open") { go(Screen.PERMISSIONS) }
            Hint("For on-time announcements and reminders, allow the app to ignore battery optimization (Permissions page). " +
                "Some phones add their own limits: on Xiaomi enable Autostart and set Battery saver to \"No restrictions\"; " +
                "on Samsung add the app to \"Never sleeping apps\"; on Oppo/Vivo/Realme allow background activity and auto-launch.")
        }

        Section("Backup & restore") {
            Hint("Saves your settings, SMS recipients, tasks and notes to a file you choose. The PIN, location history and " +
                "security photos are never included. Keep the file private: notes are stored in it as plain text.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    AppLock.allowExternalTrip(); exporter.launch("s-prime-backup-${LocalDate.now()}.json")
                }) { Text("Back up") }
                OutlinedButton(onClick = {
                    AppLock.allowExternalTrip(); importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }) { Text("Restore") }
            }
        }
    }

    if (editProfile) Dialog(onDismissRequest = { editProfile = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ProfileSetup(initialFirst = s.userName.takeIf { it != "Friend" }.orEmpty(), initialSurname = s.userSurname,
                initialDob = s.dobMillis, title = "Edit profile", onSkip = { editProfile = false }) { first, surname, dob ->
                vm.saveProfile(first, surname, dob); editProfile = false
            }
        }
    }
    if (editBirthdayMsg) TextDialog("Birthday message", s.birthdayMessage, onDismiss = { editBirthdayMsg = false }) { v ->
        vm.update(Section.NONE) { it.copy(birthdayMessage = v.ifBlank { it.birthdayMessage }) }; editBirthdayMsg = false
    }
    pendingImport?.let { json ->
        ConfirmDialog("Restore settings?", "This replaces your current settings and SMS recipients.", "Restore",
            onDismiss = { pendingImport = null }) {
            scope.launch { vm.toast(if (vm.importBackup(json)) "Settings restored" else "Not a valid backup file") }
        }
    }
}
