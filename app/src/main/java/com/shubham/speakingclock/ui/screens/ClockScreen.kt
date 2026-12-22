package com.shubham.speakingclock.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import com.shubham.speakingclock.clock.Announcer
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.speech.VoiceGender
import com.shubham.speakingclock.speech.VoiceInfo
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.MinuteChoice
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.TimeRow
import com.shubham.speakingclock.util.TimeUtil
import java.time.LocalTime
import java.util.Locale

@Composable
fun ClockScreen(vm: AppViewModel) {
    val s by vm.settings.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    @Suppress("UNUSED_EXPRESSION") rtv
    val next = vm.runtime.long(RuntimeState.NEXT_ANNOUNCE_AT)

    Page {
        Section("Speaking clock") {
            SwitchRow("Enable speaking clock", s.clockEnabled) { v -> vm.update(Section.CLOCK) { it.copy(clockEnabled = v) } }
            InfoRow("Next announcement", if (s.clockEnabled && next > 0) TimeUtil.formatDateTime(next) else "—")
            if (s.clockEnabled && !vm.runtime.bool(RuntimeState.CLOCK_EXACT_OK, true))
                Hint("Exact alarms are not permitted, so announcements may be a few minutes late. Allow them on the Permissions page.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.speakNow() }) { Text("Speak now") }
            }
        }

        Section("Schedule") {
            MinuteChoice("Announcement interval", s.clockIntervalMin, listOf(5, 10, 15, 30, 60),
                onChange = { v -> vm.update(Section.CLOCK) { it.copy(clockIntervalMin = v) } })
            SwitchRow("Full hours only", s.fullHoursOnly, "Announce only at :00 (e.g. 2 o'clock)") { v ->
                vm.update(Section.CLOCK) { it.copy(fullHoursOnly = v) }
            }
            HorizontalDivider()
            Text("Active hours", style = MaterialTheme.typography.labelLarge)
            TimeRow("From", s.clockStartMin) { v -> vm.update(Section.CLOCK) { it.copy(clockStartMin = v) } }
            TimeRow("Until (inclusive)", s.clockEndMin) { v -> vm.update(Section.CLOCK) { it.copy(clockEndMin = v) } }
            Hint("Overnight ranges (e.g. 10 PM – 6 AM) are supported. Same start and end = all day.")
        }

        Section("What to say") {
            SwitchRow("Speak greetings", s.greetingsEnabled, "Spoken on full hours") { v -> vm.update(Section.CLOCK) { it.copy(greetingsEnabled = v) } }
            SwitchRow("Speak the time", s.timeEnabled) { v -> vm.update(Section.CLOCK) { it.copy(timeEnabled = v) } }
            GreetingRow("Morning (4 AM – noon)", s.greetMorning) { v -> vm.update(Section.NONE) { it.copy(greetMorning = v) } }
            GreetingRow("Afternoon (noon – 5 PM)", s.greetAfternoon) { v -> vm.update(Section.NONE) { it.copy(greetAfternoon = v) } }
            GreetingRow("Evening (5 PM – 9 PM)", s.greetEvening) { v -> vm.update(Section.NONE) { it.copy(greetEvening = v) } }
            GreetingRow("Night (9 PM – 4 AM)", s.greetNight) { v -> vm.update(Section.NONE) { it.copy(greetNight = v) } }
            Hint("Use {name} for your name. Examples now:")
            listOf(LocalTime.of(6, 0), LocalTime.of(14, 0), LocalTime.of(14, 15), LocalTime.of(22, 0)).forEach {
                Hint("• ${TimeUtil.TIME.format(it)} → \"${Announcer.text(s, it).ifBlank { "(silent)" }}\"")
            }
        }

        CallerNameSection(vm)
        VoiceSection(vm, s)
    }
}

@Composable
private fun GreetingRow(label: String, value: String, onSave: (String) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { edit = true }.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
    if (edit) TextDialog(label, value, singleLine = true, onDismiss = { edit = false }) { onSave(it); edit = false }
}

/** Voice settings — shared by Speaking Clock and break-reminder announcements. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSection(vm: AppViewModel, s: AppSettings) {
    LaunchedEffect(Unit) { vm.loadVoices() }
    val data by vm.voices.collectAsState()
    var pickLang by remember { mutableStateOf(false) }
    var pickVoice by remember { mutableStateOf(false) }

    Section("Voice") {
        val d = data
        if (d == null) { Hint("Loading installed voices…"); return@Section }
        if (!d.engineOk) { Hint("No working Text-to-Speech engine found. Install/enable one in Android Settings › Text-to-speech."); return@Section }

        val lang = if (s.languageTag.isBlank()) "System default (${Locale.getDefault().displayName})" else Locale.forLanguageTag(s.languageTag).displayName
        ClickRow("Language", lang) { pickLang = true }

        val locale = if (s.languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.languageTag)
        val forLang = d.voices.filter { it.locale.language == locale.language }
        val males = forLang.count { it.gender == VoiceGender.MALE }
        val females = forLang.count { it.gender == VoiceGender.FEMALE }

        Text("Voice type", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(AppSettings.GENDER_ANY to "Default", AppSettings.GENDER_MALE to "Male ($males)", AppSettings.GENDER_FEMALE to "Female ($females)")
                .forEach { (k, label) ->
                    FilterChip(selected = s.voiceGender == k && s.voiceName.isBlank(), onClick = {
                        vm.update(Section.NONE) { it.copy(voiceGender = k, voiceName = "") }
                    }, label = { Text(label) })
                }
        }
        if (s.voiceGender != AppSettings.GENDER_ANY && s.voiceName.isBlank() &&
            ((s.voiceGender == AppSettings.GENDER_MALE && males == 0) || (s.voiceGender == AppSettings.GENDER_FEMALE && females == 0)))
            Hint("Your TTS engine doesn't label any ${s.voiceGender} voice for this language, so the default voice is used. " +
                "Pick a specific voice below and use Preview to find one you like.")

        ClickRow("Specific voice", if (s.voiceName.isBlank()) "Automatic" else s.voiceName) { pickVoice = true }
        Hint("${forLang.size} voice(s) installed for this language. Voices marked 'network' need internet.")

        Text("Speed: ${"%.1f".format(s.speechRate)}×", style = MaterialTheme.typography.labelLarge)
        Slider(s.speechRate, { v -> vm.update(Section.NONE) { it.copy(speechRate = (v * 10).toInt() / 10f) } }, valueRange = 0.5f..2.0f)
        Text("Pitch: ${"%.1f".format(s.speechPitch)}", style = MaterialTheme.typography.labelLarge)
        Slider(s.speechPitch, { v -> vm.update(Section.NONE) { it.copy(speechPitch = (v * 10).toInt() / 10f) } }, valueRange = 0.5f..2.0f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.previewVoice() }) { Text("Preview") }
            TextButton(onClick = { vm.update(Section.NONE) { it.copy(speechRate = 1f, speechPitch = 1f) } }) { Text("Reset speed & pitch") }
        }

        if (pickLang) {
            PickerDialog("Language", listOf("" to "System default") + d.languages.map { it.toLanguageTag() to it.displayName },
                selected = s.languageTag, onDismiss = { pickLang = false }) { tag ->
                vm.update(Section.NONE) { it.copy(languageTag = tag, voiceName = "") }; pickLang = false
            }
        }
        if (pickVoice) {
            val list = (forLang.ifEmpty { d.voices })
            PickerDialog("Voice", listOf("" to "Automatic") + list.map { it.name to label(it) },
                selected = s.voiceName, onDismiss = { pickVoice = false },
                onPreview = { name -> vm.update(Section.NONE) { it.copy(voiceName = name) }; vm.previewVoice() }) { name ->
                vm.update(Section.NONE) { it.copy(voiceName = name) }; pickVoice = false
            }
        }
    }
}

private fun label(v: VoiceInfo): String {
    val g = when (v.gender) { VoiceGender.MALE -> "male"; VoiceGender.FEMALE -> "female"; else -> "unlabelled" }
    return "${v.name}\n${v.locale.displayName} · $g" + if (v.needsNetwork) " · network" else ""
}

@Composable
private fun PickerDialog(
    title: String, options: List<Pair<String, String>>, selected: String,
    onDismiss: () -> Unit, onPreview: ((String) -> Unit)? = null, onPick: (String) -> Unit,
) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(options, key = { it.first }) { (k, label) ->
                Row(Modifier.fillMaxWidth().clickable { onPick(k) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = k == selected, onClick = { onPick(k) })
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (k == selected) FontWeight.Bold else FontWeight.Normal)
                    if (onPreview != null && k.isNotEmpty()) TextButton(onClick = { onPreview(k) }) { Text("Play") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}
