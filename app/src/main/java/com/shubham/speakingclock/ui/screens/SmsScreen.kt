package com.shubham.speakingclock.ui.screens

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.sms.ReportBuilder
import com.shubham.speakingclock.sms.ReportScheduler
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.NumberDialog
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.TimeRow
import com.shubham.speakingclock.ui.WarningCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmsScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    val recipients by vm.recipients.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Recipient?>(null) }
    var deleting by remember { mutableStateOf<Recipient?>(null) }
    var consentDialog by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<String?>(null) }
    var testFor by remember { mutableStateOf<Recipient?>(null) }
    var editHeader by remember { mutableStateOf<String?>(null) }
    var pickDay by remember { mutableStateOf(false) }
    @Suppress("UNUSED_EXPRESSION") rtv
    val hasSms = remember(perm) { Perms.sms(ctx) }
    val telephony = remember { Perms.hasTelephony(ctx) }
    val enabled = recipients.filter { it.enabled }

    fun compose(numbers: List<String>, text: String) {
        AppLock.allowExternalTrip()
        try { ctx.startActivity(SmsSender.composeIntent(numbers, text)) }
        catch (_: ActivityNotFoundException) { vm.toast("No SMS app found") }
    }

    Page {
        Section("Consent") {
            SwitchRow("I consent to automatic location reports", s.smsConsent,
                "Scheduled reports are only sent when this is ON") { v ->
                if (v) consentDialog = true else vm.update(Section.SMS) { it.copy(smsConsent = false) }
            }
        }

        Section("Sending method") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !s.smsDirect, onClick = { vm.update(Section.NONE) { it.copy(smsDirect = false) } },
                    label = { Text("Review in SMS app") })
                FilterChip(selected = s.smsDirect, onClick = { vm.update(Section.NONE) { it.copy(smsDirect = true) } },
                    label = { Text("Send directly") }, enabled = telephony)
            }
            Hint(if (s.smsDirect) "Direct SMS uses your SIM (carrier charges may apply). A notification confirms every report sent."
                else "At report time you get a notification; tapping it opens your SMS app with the report filled in, and you tap Send.")
            if (!telephony) Hint("This device cannot send SMS directly.")
            if (s.smsDirect && !hasSms) WarningCard("SEND_SMS permission is required for direct sending.", "Fix") { go(Screen.PERMISSIONS) }
            InfoRow("Last SMS result", vm.runtime.string(RuntimeState.SMS_LAST_RESULT).ifBlank { "—" })
        }

        Section("Recipients (${recipients.size}/${AppViewModel.MAX_RECIPIENTS})") {
            recipients.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name.ifBlank { "(no name)" })
                        Text(r.phone, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(r.enabled, { vm.saveRecipient(r.copy(enabled = it)) })
                    IconButton(onClick = { editing = r }) { Icon(Icons.Filled.Edit, "Edit") }
                    IconButton(onClick = { deleting = r }) { Icon(Icons.Filled.Delete, "Delete") }
                }
            }
            if (recipients.isEmpty()) Hint("No recipients yet.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { editing = Recipient(name = "", phone = "") },
                    enabled = recipients.size < AppViewModel.MAX_RECIPIENTS) { Text("Add") }
                OutlinedButton(onClick = { testFor = enabled.firstOrNull() }, enabled = enabled.isNotEmpty()) { Text("Send test SMS") }
            }
        }

        Section("Daily report") {
            SwitchRow("Send daily report", s.dailyEnabled) { v -> vm.update(Section.SMS) { it.copy(dailyEnabled = v) } }
            TimeRow("Sending time", s.dailyTimeMin) { v -> vm.update(Section.SMS) { it.copy(dailyTimeMin = v) } }
            if (s.dailyEnabled) ScheduledSendNote(s.smsConsent, s.smsDirect, hasSms, enabled.isNotEmpty(), go)
            Hint("Reports sent before 6 AM cover the previous day.")
            ClickRow("Title", s.dailyHeader) { editHeader = "daily" }
            InfoRow("Last", vm.runtime.string(RuntimeState.DAILY_LAST_STATUS).ifBlank { "never" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { preview = vm.previewDaily() } }) { Text("Preview") }
                OutlinedButton(onClick = { vm.sendReportNow(ReportScheduler.Kind.DAILY) }, enabled = enabled.isNotEmpty()) { Text("Send now") }
            }
        }

        Section("Monthly report") {
            SwitchRow("Send monthly report", s.monthlyEnabled) { v -> vm.update(Section.SMS) { it.copy(monthlyEnabled = v) } }
            ClickRow("Day of month", "${s.monthlyDay}") { pickDay = true }
            TimeRow("Sending time", s.monthlyTimeMin) { v -> vm.update(Section.SMS) { it.copy(monthlyTimeMin = v) } }
            if (s.monthlyEnabled) ScheduledSendNote(s.smsConsent, s.smsDirect, hasSms, enabled.isNotEmpty(), go)
            Hint("Covers the month ending on the sending date. In short months, day 29–31 becomes the last day.")
            ClickRow("Title", s.monthlyHeader) { editHeader = "monthly" }
            InfoRow("Last", vm.runtime.string(RuntimeState.MONTHLY_LAST_STATUS).ifBlank { "never" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { preview = vm.previewMonthly() } }) { Text("Preview") }
                OutlinedButton(onClick = { vm.sendReportNow(ReportScheduler.Kind.MONTHLY) }, enabled = enabled.isNotEmpty()) { Text("Send now") }
            }
        }

        Section("Custom message") {
            ClickRow("Note added to every report", if (s.reportNote.isBlank()) "None" else "Edit") { editHeader = "note" }
            if (s.reportNote.isNotBlank()) Hint(s.reportNote)
            Hint("Title placeholders: {name}, {date}, {month}")
        }
    }

    editing?.let { r -> RecipientDialog(r, onDismiss = { editing = null }) { vm.saveRecipient(it); editing = null } }
    deleting?.let { r ->
        ConfirmDialog("Delete recipient?", "${r.name} ${r.phone}", "Delete", onDismiss = { deleting = null }) { vm.deleteRecipient(r) }
    }
    if (consentDialog) ConfirmDialog("Consent to SMS reports",
        "Your recorded locations (dates, times and Google Maps links) will be sent by SMS to the enabled recipients " +
            "at the scheduled times. You can turn this off at any time.", "I agree",
        onDismiss = { consentDialog = false }) { vm.update(Section.SMS) { it.copy(smsConsent = true) } }
    preview?.let { text ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("Report preview") },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodySmall)
                Hint("${text.length} characters")
            } },
            confirmButton = { TextButton(onClick = { preview = null }) { Text("Close") } })
    }
    testFor?.let { first ->
        var target by remember { mutableStateOf(first) }
        AlertDialog(onDismissRequest = { testFor = null }, title = { Text("Send test SMS") },
            text = {
                Column {
                    enabled.forEach { r ->
                        FilterChip(selected = target.id == r.id, onClick = { target = r }, label = { Text("${r.name} ${r.phone}") })
                    }
                    Text(ReportBuilder.testMessage(ctx), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (s.smsDirect && SmsSender.canSendDirect(ctx)) vm.sendTestDirect(target)
                    else compose(listOf(target.phone), ReportBuilder.testMessage(ctx))
                    testFor = null
                }) { Text(if (s.smsDirect && SmsSender.canSendDirect(ctx)) "Send" else "Open SMS app") }
            },
            dismissButton = { TextButton(onClick = { testFor = null }) { Text("Cancel") } })
    }
    editHeader?.let { which ->
        val (title, value) = when (which) {
            "daily" -> "Daily report title" to s.dailyHeader
            "monthly" -> "Monthly report title" to s.monthlyHeader
            else -> "Report note" to s.reportNote
        }
        TextDialog(title, value, onDismiss = { editHeader = null }) { v ->
            vm.update(Section.NONE) {
                when (which) {
                    "daily" -> it.copy(dailyHeader = v.ifBlank { it.dailyHeader })
                    "monthly" -> it.copy(monthlyHeader = v.ifBlank { it.monthlyHeader })
                    else -> it.copy(reportNote = v)
                }
            }
            editHeader = null
        }
    }
    if (pickDay) NumberDialog("Day of month (1–31)", s.monthlyDay, 1, 31, onDismiss = { pickDay = false }) { d ->
        vm.update(Section.SMS) { it.copy(monthlyDay = d) }; pickDay = false
    }
}

/**
 * Explains, at the point of enabling a scheduled report, exactly why it might not auto-send — the
 * common reasons a user thinks "it didn't send at the time I set".
 */
@Composable
private fun ScheduledSendNote(consent: Boolean, direct: Boolean, hasSms: Boolean, hasRecipients: Boolean, go: (Screen) -> Unit) {
    when {
        !hasRecipients -> WarningCard("Add and enable at least one recipient, or nothing will be sent at the scheduled time.")
        !consent -> WarningCard("Turn on Consent above — scheduled reports are never sent without it.")
        !direct -> WarningCard("In \"Review in SMS app\" mode the scheduled report only shows a notification at the set time; " +
            "it is NOT sent automatically — you tap the notification to send. For automatic sending at the exact time, choose \"Send directly\" above.")
        !hasSms -> WarningCard("\"Send directly\" needs the Send SMS permission, or the report falls back to a tap-to-send notification.", "Fix") { go(Screen.PERMISSIONS) }
        else -> Hint("✓ Will be sent automatically by SMS at the set time. On some phones, also allow the app to ignore " +
            "battery optimization (Permissions) so the alarm is not delayed.")
    }
}

@Composable
private fun RecipientDialog(initial: Recipient, onDismiss: () -> Unit, onSave: (Recipient) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone) }
    val valid = SmsSender.isValid(phone)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "Add recipient" else "Edit recipient") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Mobile number (with country code)") }, singleLine = true,
                    isError = phone.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(initial.copy(name = name, phone = phone)) }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
