package com.shubham.speakingclock.ui.screens

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.remote.Arg
import com.shubham.speakingclock.remote.Cmd
import com.shubham.speakingclock.remote.CommandExecutor
import com.shubham.speakingclock.remote.CommandKey
import com.shubham.speakingclock.remote.Commands
import com.shubham.speakingclock.remote.Need
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.NumberDialog
import com.shubham.speakingclock.ui.NumberListEditor
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.WarningCard
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Opens the system screen where the user grants [need]. */
fun openNeedSettings(ctx: Context, need: Need) {
    AppLock.allowExternalTrip()
    val pkg = Uri.parse("package:${ctx.packageName}")
    val intent = when (need) {
        Need.DND -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        Need.ADMIN -> adminIntent(ctx)
        Need.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
        Need.LOCATION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        Need.CAMERA, Need.CALL, Need.HANGUP, Need.CONTACTS, Need.CALL_LOG, Need.MIC -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        Need.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        Need.SECURE_SETTINGS, Need.NONE -> return
    }
    runCatching { ctx.startActivity(intent) }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
    }
}

fun adminIntent(ctx: Context) = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, CommandExecutor.adminComponent(ctx))
    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
        "S-Prime uses the \"lock screen\" permission for the SMS \"lock\" command and so that S-Prime cannot be " +
            "uninstalled until this is turned off again, and \"monitor screen unlock attempts\" only to text you an " +
            "alert after wrong phone PINs (if you turn that alert on). It cannot wipe the phone or change its password.")

fun adbGrantCommand(ctx: Context) = "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"

@Composable
fun CommandsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    val keyStore = remember { CommandKey(ctx) }
    val scope = rememberCoroutineScope()
    var keySet by remember(perm) { mutableStateOf(keyStore.isSet()) }
    val canReceive = remember(perm) {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val canReply = remember(perm) { Perms.sms(ctx) && Perms.hasTelephony(ctx) }
    var editKey by remember { mutableStateOf(false) }
    var keyMenu by remember { mutableStateOf(false) }   // hidden "Change key" revealed (resets when leaving the screen)
    var keyTaps by remember { mutableStateOf(0) }
    var lastKeyTap by remember { mutableStateOf(0L) }
    var editCmd by remember { mutableStateOf<Cmd?>(null) }
    var editTorch by remember { mutableStateOf(false) }
    var editRing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onResume() }
    val smsPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        vm.onResume()
        if (r[Manifest.permission.RECEIVE_SMS] == true && keyStore.isSet()) vm.update(Section.NONE) { it.copy(cmdEnabled = true) }
    }
    val needs = remember(perm) { Need.entries.associateWith { CommandExecutor.needMet(ctx, it) } }

    Page {
        if (!Perms.hasTelephony(ctx)) WarningCard("This device cannot receive SMS, so SMS commands cannot work here.")
        if (!keySet) WarningCard("Set a security key first. Commands only work when the message ends with this key.", "Set key") { editKey = true }

        Section("SMS commands") {
            SwitchRow("Accept SMS commands", s.cmdEnabled && canReceive,
                if (canReceive) "Messages must end with your security key" else "Needs permission to receive SMS",
                enabled = keySet || s.cmdEnabled) { v ->
                if (!v) vm.update(Section.NONE) { it.copy(cmdEnabled = false) }
                else if (!canReceive || (s.cmdReply && !Perms.sms(ctx))) {
                    AppLock.allowExternalTrip()
                    smsPerms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS))
                } else vm.update(Section.NONE) { it.copy(cmdEnabled = true) }
            }
            Hint("From any phone, send: <command> <your key>\nExamples: \"torch on Blue77k\", \"turn on torch Blue77k\", " +
                "\"say Dinner is ready Blue77k\", \"remind Call mom at 6:30 pm Blue77k\".\n" +
                "Wrong keys get no reply; 5 wrong keys block that number for 30 minutes. Normal messages are ignored and never stored.")
        }

        Section("Security key") {
            // Once a key is set, "Change key" is hidden: tap the Key row 5 times quickly (no ripple, no hint) to reveal it.
            Box(Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                val now = System.currentTimeMillis()
                keyTaps = if (now - lastKeyTap < 1500) keyTaps + 1 else 1
                lastKeyTap = now
                if (keyTaps >= 5) { keyTaps = 0; keyMenu = true }
            }) { InfoRow("Key", if (keySet) "Set (stored only as a secure hash)" else "Not set") }
            if (!keySet || keyMenu) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { editKey = true }) { Text(if (keySet) "Change key" else "Set key") }
                if (keySet) OutlinedButton(onClick = { keyMenu = false }) { Text("Hide") }
            }
            Hint("Use letters and digits, e.g. Blue77k (6–24 characters, case-sensitive). A digits-only key can look like a " +
                "one-time code, which newer Android versions may hold back from apps for hours. S-Prime cannot delete received " +
                "SMS, so the key stays visible in your inbox and the sender's Sent folder – change it if someone may have seen it.")
        }

        Section("Replies & senders") {
            SwitchRow("Reply to the sender by SMS", s.cmdReply, if (canReply) "Sends the result back, e.g. \"Torch is ON\"" else "Needs Send SMS permission") { v ->
                if (v && !Perms.sms(ctx)) { AppLock.allowExternalTrip(); smsPerms.launch(arrayOf(Manifest.permission.SEND_SMS)) }
                vm.update(Section.NONE) { it.copy(cmdReply = v) }
            }
            SwitchRow("Only accept from allowed numbers", s.cmdAllowedOnly) { v -> vm.update(Section.NONE) { it.copy(cmdAllowedOnly = v) } }
            ClickRow("Torch turns off after", "${s.cmdTorchMin} min") { editTorch = true }
            ClickRow("Ring for", "${s.cmdRingSec} s") { editRing = true }
        }

        val allowed = s.allowedNumbers()
        Section("Allowed numbers (${allowed.size})") {
            NumberListEditor(allowed, "Add allowed numbers", "No allowed numbers.",
                onRemove = { n -> vm.update(Section.NONE) { it.removeAllowed(n) } },
                onAdd = { list -> vm.update(Section.NONE) { it.addAllowed(list) } })
            Hint(if (s.cmdAllowedOnly) "Only these numbers can send commands." +
                    if (allowed.isEmpty()) " The list is empty, so every command is ignored." else ""
                else "Not enforced: turn on \"Only accept from allowed numbers\" above to use this list.")
        }

        val blocked = s.blockedList()
        Section("Blocked numbers (${blocked.size})") {
            NumberListEditor(blocked, "Block numbers", "No blocked numbers.",
                onRemove = { n -> vm.update(Section.NONE) { it.removeBlocked(n) } },
                onAdd = { list -> vm.update(Section.NONE) { it.addBlocked(list) } })
            Hint("Commands from these numbers are always ignored, even with the correct key, and get no reply. " +
                "Blocking a number also removes it from your trusted and allowed numbers.")
        }

        Section("Extra permissions (only for some commands)") {
            NeedRow("Do Not Disturb access", "For ringer silent and DND on/off", needs[Need.DND] == true) { openNeedSettings(ctx, Need.DND) }
            NeedRow("Device admin (lock only)", "For the \"lock\" command; also blocks uninstalling S-Prime", needs[Need.ADMIN] == true) { openNeedSettings(ctx, Need.ADMIN) }
            NeedRow("Modify system settings", "For brightness and auto-rotate", needs[Need.WRITE_SETTINGS] == true) { openNeedSettings(ctx, Need.WRITE_SETTINGS) }
            NeedRow("Location \"Allow all the time\"", "For the \"where\" reply", needs[Need.LOCATION] == true) { openNeedSettings(ctx, Need.LOCATION) }
            NeedRow("Call phone", "For the \"call\" command (places a normal, visible call)", needs[Need.CALL] == true) {
                AppLock.allowExternalTrip(); callPerm.launch(Manifest.permission.CALL_PHONE)
            }
            if (android.os.Build.VERSION.SDK_INT >= 28)
                NeedRow("Answer phone calls", "For the \"answer\" and \"hangup\" commands", needs[Need.HANGUP] == true) {
                    AppLock.allowExternalTrip(); callPerm.launch(Manifest.permission.ANSWER_PHONE_CALLS)
                }
            NeedRow("Contacts", "For the \"contact <name>\" reply", needs[Need.CONTACTS] == true) {
                AppLock.allowExternalTrip(); callPerm.launch(Manifest.permission.READ_CONTACTS)
            }
            NeedRow("Call log", "For the \"missed\" calls reply", needs[Need.CALL_LOG] == true) {
                AppLock.allowExternalTrip(); callPerm.launch(Manifest.permission.READ_CALL_LOG)
            }
            NeedRow("Microphone", "For the \"record\" command (a visible audio clip)", needs[Need.MIC] == true) {
                AppLock.allowExternalTrip(); callPerm.launch(Manifest.permission.RECORD_AUDIO)
            }
            NeedRow("Usage access", "For the \"data usage\" reply", needs[Need.USAGE_ACCESS] == true) { openNeedSettings(ctx, Need.USAGE_ACCESS) }
            Text("GPS on/off (PC step)", fontWeight = FontWeight.SemiBold)
            Text(if (needs[Need.SECURE_SETTINGS] == true) "Granted" else "Not granted",
                color = if (needs[Need.SECURE_SETTINGS] == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelLarge)
            Hint("Android allows switching location only to apps granted this from a computer, once. Connect the phone with " +
                "USB debugging and run:\n${adbGrantCommand(ctx)}")
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", adbGrantCommand(ctx)))
                vm.toast("Command copied")
            }) { Text("Copy command") }
        }

        Section("Commands") {
            Hint("Tap a command to change its words (comma-separated alternatives). Switch off any you don't want.")
            Cmd.entries.forEach { c ->
                val conf = Commands.conf(s, c)
                Row(Modifier.fillMaxWidth().clickable { editCmd = c }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = MaterialTheme.typography.bodyLarge)
                        Text(conf.words + if (c.arg != Arg.NONE) "  …" else "", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                        if (c.example.isNotBlank()) Text("e.g. ${c.example} <key>", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.need != Need.NONE && needs[c.need] != true) Text("Needs: ${c.need.label}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Switch(checked = conf.enabled, onCheckedChange = { v ->
                        vm.update(Section.NONE) { it.copy(cmdConfigJson = Commands.withConf(it, c, conf.copy(enabled = v))) }
                    })
                }
            }
        }

        Section("Not possible on Android") {
            Hint("Mobile data, Wi-Fi, hotspot, Bluetooth, airplane mode and NFC can only be switched by system apps or on rooted " +
                "phones. If someone sends e.g. \"wifi off <key>\", S-Prime replies that it's not possible instead of pretending. " +
                "Remote photos/recordings are also blocked by Android for background apps.")
        }

        Section("History") {
            @Suppress("UNUSED_EXPRESSION") rtv
            val log = runCatching { JSONArray(vm.runtime.string(RuntimeState.CMD_LOG, "[]")) }.getOrDefault(JSONArray())
            if (log.length() == 0) Text("No commands received yet.")
            for (i in 0 until minOf(log.length(), 30)) {
                val o = log.getJSONObject(i)
                Column {
                    Text("${TimeUtil.formatDateTime(o.optLong("t"))} · ${o.optString("from")} · ${o.optString("cmd")}",
                        style = MaterialTheme.typography.bodyMedium)
                    Text(o.optString("result"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (log.length() > 0) OutlinedButton(onClick = { confirmClear = true }) { Text("Clear history") }
        }
    }

    if (editKey) KeyDialog(onDismiss = { editKey = false }) { key ->
        editKey = false; keyMenu = false
        scope.launch {
            withContext(Dispatchers.Default) { keyStore.set(key) }   // PBKDF2 hashing off the main thread
            keySet = true; vm.toast("Security key saved")
        }
    }
    editCmd?.let { c ->
        val conf = Commands.conf(s, c)
        TextDialog("Words for \"${c.title}\"", conf.words, singleLine = true, onDismiss = { editCmd = null }) { v ->
            val words = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").ifBlank { c.words }
            vm.update(Section.NONE) { it.copy(cmdConfigJson = Commands.withConf(it, c, conf.copy(words = words))) }
            editCmd = null
        }
    }
    if (editTorch) NumberDialog("Torch auto-off (minutes)", s.cmdTorchMin, 1, 60, onDismiss = { editTorch = false }) { v ->
        vm.update(Section.NONE) { it.copy(cmdTorchMin = v) }; editTorch = false
    }
    if (editRing) NumberDialog("Ring duration (seconds)", s.cmdRingSec, 10, 300, onDismiss = { editRing = false }) { v ->
        vm.update(Section.NONE) { it.copy(cmdRingSec = v) }; editRing = false
    }
    if (confirmClear) ConfirmDialog("Clear command history?", "All entries will be removed.", "Clear", onDismiss = { confirmClear = false }) {
        vm.runtime.edit { putString(RuntimeState.CMD_LOG, "[]") }
    }
}

@Composable
private fun NeedRow(title: String, why: String, granted: Boolean, onGrant: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(if (granted) "Granted" else "Not granted", style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) FilledTonalButton(onClick = onGrant) { Text("Grant") }
    }
}

@Composable
private fun KeyDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val problem = CommandKey.validate(key)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Security key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val vt = if (show) VisualTransformation.None else PasswordVisualTransformation()
                OutlinedTextField(key, { key = it.trim() }, label = { Text("New key") }, singleLine = true, visualTransformation = vt,
                    supportingText = { Text(if (key.isEmpty()) "Letters + digits, 6–24 characters" else problem ?: "OK") },
                    isError = key.isNotEmpty() && problem != null)
                OutlinedTextField(confirm, { confirm = it.trim() }, label = { Text("Repeat key") }, singleLine = true, visualTransformation = vt,
                    isError = confirm.isNotEmpty() && confirm != key)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = show, onCheckedChange = { show = it }); Text("  Show key")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = problem == null && key == confirm, onClick = { onSave(key) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
