package com.shubham.speakingclock.ui.screens

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.MinuteChoice
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.TimeRow
import com.shubham.speakingclock.ui.WarningCard
import com.shubham.speakingclock.util.TimeUtil

@Composable
fun UsageScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val status by vm.usage.collectAsState()
    val today by vm.todayUsageMs.collectAsState()
    var editMsg by remember { mutableStateOf(false) }
    LaunchedEffect(perm) { vm.refreshUsage() }
    val hasAccess = remember(perm) { Perms.usageAccess(ctx) }

    val soundPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            vm.alertSoundChanged(uri?.toString() ?: "")
        }
    }

    Page {
        if (!hasAccess) WarningCard("Usage Access permission is required to measure screen time.", "Fix") { go(Screen.PERMISSIONS) }

        Section("Break reminder") {
            SwitchRow("Enable monitoring", s.usageEnabled, enabled = hasAccess || s.usageEnabled) { v ->
                vm.update(Section.USAGE_RESET) { it.copy(usageEnabled = v) }
            }
            InfoRow("Today's active usage", today?.let { TimeUtil.durationLabel(it / 60_000) } ?: "—")
            status?.takeIf { it.enabled }?.let { st ->
                InfoRow("Since last break", "${TimeUtil.durationLabel(st.usedMin)} of ${TimeUtil.durationLabel(st.limitMin.toLong())}")
                LinearProgressIndicator(progress = { (st.usedMin.toFloat() / st.limitMin).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                InfoRow("State", when {
                    st.reminderActive -> "Reminder active – waiting for OK"
                    !st.inWindow -> "Outside monitoring hours"
                    else -> "Counting"
                })
                if (st.nextCheckAt > 0) InfoRow("Next check", TimeUtil.formatTime(st.nextCheckAt))
            }
            Hint("Counts only time when an app is on screen and the screen is on. Overlapping apps are counted once. " +
                "Counting restarts when you press OK on a reminder.")
        }

        Section("Limit") {
            MinuteChoice("Remind me after", s.usageThresholdMin, listOf(30, 60, 120),
                onChange = { v -> vm.update(Section.USAGE_RESET) { it.copy(usageThresholdMin = v) } })
            MinuteChoice("Repeat until acknowledged, every", s.usageRepeatMin, listOf(2, 5, 10, 15), max = 120,
                onChange = { v -> vm.update(Section.USAGE) { it.copy(usageRepeatMin = v) } })
            Text("Monitoring hours")
            TimeRow("From", s.usageStartMin) { v -> vm.update(Section.USAGE_RESET) { it.copy(usageStartMin = v) } }
            // 24:00 (end of day) is shown as 12:00 AM.
            TimeRow("Until", if (s.usageEndMin >= 24 * 60) 0 else s.usageEndMin) { v ->
                vm.update(Section.USAGE_RESET) { it.copy(usageEndMin = v) }
            }
            Hint("Same start and end time = monitor all day.")
        }

        Section("Message & alert") {
            ClickRow("Message", "Edit") { editMsg = true }
            Hint(s.usageMessage)
            Hint("Placeholders: {name}, {duration}")
            SwitchRow("Speak the reminder aloud", s.usageVoice) { v -> vm.update(Section.NONE) { it.copy(usageVoice = v) } }
            ClickRow("Notification sound", if (s.alertSoundUri.isBlank()) "Default" else
                RingtoneManager.getRingtone(ctx, Uri.parse(s.alertSoundUri))?.getTitle(ctx) ?: "Custom") {
                AppLock.allowExternalTrip()
                soundPicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, s.alertSoundUri.takeIf { it.isNotBlank() }?.let(Uri::parse)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.testReminder() }) { Text("Test reminder") }
            }
            Hint("The reminder shows OK, Snooze and More (5/10/15 min snooze, choose when the next reminder comes).")
        }
    }
    if (editMsg) TextDialog("Reminder message", s.usageMessage, onDismiss = { editMsg = false }) { v ->
        vm.update(Section.NONE) { it.copy(usageMessage = v.ifBlank { it.usageMessage }) }; editMsg = false
    }
}
