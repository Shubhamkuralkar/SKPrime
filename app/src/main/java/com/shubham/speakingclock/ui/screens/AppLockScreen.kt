package com.shubham.speakingclock.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.shubham.speakingclock.applock.AppGuard
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.WarningCard

@Composable
fun AppLockScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val accessibilityOn = remember(perm) { vm.appLockAccessibilityOn() }
    val overlayOn = remember(perm) { Settings.canDrawOverlays(ctx) }
    val apps = remember(perm) { vm.installedAppsForLock() }
    val locked = AppGuard.lockedSet(s)
    var query by remember { mutableStateOf("") }
    val shown = remember(query, apps) {
        if (query.isBlank()) apps else apps.filter { it.second.contains(query, true) || it.first.contains(query, true) }
    }

    Page {
        if (!accessibilityOn) WarningCard("App Lock needs the Accessibility permission to detect which app is open. " +
            "Turn on \"S-Prime App Lock\" in Accessibility settings.", "Open") {
            AppLock.allowExternalTrip(); runCatching { ctx.startActivity(AppGuard.accessibilitySettingsIntent()) }
        }

        Section("App lock") {
            SwitchRow("Enable app lock", s.appLockEnabled, "Locked apps ask for your S-Prime PIN", enabled = accessibilityOn || s.appLockEnabled) { v ->
                vm.update(Section.NONE) { it.copy(appLockEnabled = v) }
            }
            InfoRow("Accessibility permission", if (accessibilityOn) "Granted" else "Not granted")
            InfoRow("Display over other apps", if (overlayOn) "Granted" else "Recommended")
            if (!accessibilityOn) OutlinedButton(onClick = {
                AppLock.allowExternalTrip(); runCatching { ctx.startActivity(AppGuard.accessibilitySettingsIntent()) }
            }) { Text("Grant Accessibility") }
            if (!overlayOn) OutlinedButton(onClick = {
                AppLock.allowExternalTrip()
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("Allow display over other apps") }
            Hint("When you open a locked app, S-Prime covers it with its PIN screen; enter the PIN to use it. Leaving the app " +
                "re-locks it. You can also lock/unlock by SMS: \"lock youtube <key>\". Honest limits: this works only while the " +
                "Accessibility permission is on — a person who can reach Settings could turn it off. It does not make apps unremovable.")
        }

        Section("Choose apps to lock (${locked.size})") {
            OutlinedTextField(query, { query = it }, label = { Text("Search apps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            shown.take(200).forEach { (pkg, label) ->
                Row(Modifier.fillMaxWidth().clickable { vm.setAppLocked(pkg, pkg !in locked) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (pkg in locked) FontWeight.SemiBold else FontWeight.Normal)
                    Switch(checked = pkg in locked, onCheckedChange = { vm.setAppLocked(pkg, it) })
                }
            }
        }
    }
}
