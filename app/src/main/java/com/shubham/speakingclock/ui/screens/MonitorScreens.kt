package com.shubham.speakingclock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.monitor.BatteryRules
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.monitor.MonitorService
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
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
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.delay

/** "Voice announcement" vs "Notification only" chooser shared by the Wi-Fi and battery screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputChoice(voice: Boolean, onChange: (Boolean) -> Unit) {
    Text("How to tell you")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = voice, onClick = { onChange(true) }, label = { Text("Voice announcement") })
        FilterChip(selected = !voice, onClick = { onChange(false) }, label = { Text("Notification only") })
    }
}

@Composable
fun WifiScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    val perm by vm.permTick.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
    val (connected, ssid) = remember(tick, rtv, perm) { DeviceStatus.wifi(ctx) }
    var editConnect by remember { mutableStateOf(false) }
    var editDisconnect by remember { mutableStateOf(false) }
    val rt = vm.runtime
    val nameNeedsPerm = s.wifiSayName && !(Perms.fineLocation(ctx) && Perms.backgroundLocation(ctx) && Perms.locationServicesOn(ctx))

    Page {
        if (nameNeedsPerm) WarningCard("Android reveals the Wi-Fi name only with precise location \"Allow all the time\" and " +
            "Location turned on. Without it S-Prime just says \"Wi-Fi connected\".", "Fix") { go(Screen.PERMISSIONS) }

        Section("Wi-Fi reminder") {
            SwitchRow("Enable Wi-Fi announcements", s.wifiEnabled) { v -> vm.update(Section.MONITOR) { it.copy(wifiEnabled = v) } }
            InfoRow("Now", if (connected) "Connected${ssid?.let { " to $it" } ?: ""}" else "Not on Wi-Fi")
            InfoRow("Last change", rt.string(RuntimeState.WIFI_LAST_EVENT).ifBlank { "—" }.let { e ->
                val at = rt.long(RuntimeState.WIFI_LAST_EVENT_AT)
                if (at > 0) "$e · ${TimeUtil.formatDateTime(at)}" else e
            })
            SwitchRow("Announce when Wi-Fi connects", s.wifiOnConnect) { v -> vm.update(Section.NONE) { it.copy(wifiOnConnect = v) } }
            SwitchRow("Announce when Wi-Fi disconnects", s.wifiOnDisconnect) { v -> vm.update(Section.NONE) { it.copy(wifiOnDisconnect = v) } }
            SwitchRow("Say the network name", s.wifiSayName, "Needs location permission (Android rule for Wi-Fi names)") { v ->
                vm.update(Section.NONE) { it.copy(wifiSayName = v) }
            }
            OutputChoice(s.wifiVoice) { v -> vm.update(Section.NONE) { it.copy(wifiVoice = v) } }
            Hint("Uses Android's network callbacks — no polling. Short drops (a few seconds) are ignored, and the same state " +
                "is never announced twice. While on, a small \"S-Prime is listening for changes\" notification stays in the shade, " +
                "because Android only delivers these events to a running app. Wi-Fi passwords are never read.")
        }

        Section("Active hours") {
            TimeRow("From", s.wifiStartMin) { v -> vm.update(Section.NONE) { it.copy(wifiStartMin = v) } }
            TimeRow("Until", s.wifiEndMin) { v -> vm.update(Section.NONE) { it.copy(wifiEndMin = v) } }
            Hint("Outside these hours changes are noted but not announced. Same start and end = all day.")
        }

        Section("Messages") {
            ClickRow("When connected", "Edit") { editConnect = true }
            Hint(s.wifiConnectMsg)
            ClickRow("When disconnected", "Edit") { editDisconnect = true }
            Hint(s.wifiDisconnectMsg)
            Hint("Placeholders: {name}, {network}. With \"Say the network name\" on and no {network}, the name is added at the end.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.previewAnnouncement(MonitorService.wifiText(s, true, ssid ?: "Home WiFi"), s.wifiVoice) }) { Text("Test connect") }
                OutlinedButton(onClick = { vm.previewAnnouncement(MonitorService.wifiText(s, false, null), s.wifiVoice) }) { Text("Test disconnect") }
            }
        }
    }
    if (editConnect) TextDialog("Wi-Fi connected message", s.wifiConnectMsg, onDismiss = { editConnect = false }) { v ->
        vm.update(Section.NONE) { it.copy(wifiConnectMsg = v.ifBlank { it.wifiConnectMsg }) }; editConnect = false
    }
    if (editDisconnect) TextDialog("Wi-Fi disconnected message", s.wifiDisconnectMsg, onDismiss = { editDisconnect = false }) { v ->
        vm.update(Section.NONE) { it.copy(wifiDisconnectMsg = v.ifBlank { it.wifiDisconnectMsg }) }; editDisconnect = false
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatteryScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
    val b = remember(tick, rtv) { DeviceStatus.battery(ctx) }
    var editMsg by remember { mutableStateOf(false) }
    var customThreshold by remember { mutableStateOf(false) }
    val rt = vm.runtime

    Page {
        Section("Battery announcements") {
            SwitchRow("Enable battery announcements", s.batteryEnabled) { v -> vm.update(Section.MONITOR) { it.copy(batteryEnabled = v) } }
            InfoRow("Battery now", b?.let { "${it.level}%" + if (it.full) " · full" else if (it.plugged) " · charging" else "" } ?: "unknown")
            InfoRow("Temperature", b?.tempC?.let { "%.1f °C".format(it) } ?: "not reported by this device")
            InfoRow("Low-battery warning", when {
                !s.batteryEnabled -> "Off"
                rt.bool(RuntimeState.BAT_LOW_DONE) -> "Given this cycle – re-armed when charging"
                else -> "Armed – below ${s.batteryThreshold}%"
            })
            InfoRow("Last announcement", rt.string(RuntimeState.BAT_LAST_EVENT).ifBlank { "—" })
            OutputChoice(s.batteryVoice) { v -> vm.update(Section.NONE) { it.copy(batteryVoice = v) } }
        }

        Section("Low battery") {
            Text("Warn when the battery drops below")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val presets = listOf(5, 10, 15, 20, 30)
                presets.forEach { p ->
                    FilterChip(selected = s.batteryThreshold == p, onClick = { vm.update(Section.NONE) { it.copy(batteryThreshold = p) } },
                        label = { Text("$p%") })
                }
                FilterChip(selected = s.batteryThreshold !in presets, onClick = { customThreshold = true },
                    label = { Text(if (s.batteryThreshold in presets) "Custom" else "Custom: ${s.batteryThreshold}%") })
            }
            SwitchRow("Only once per discharge cycle", s.batteryOncePerCycle,
                if (s.batteryOncePerCycle) "Warns once; connecting the charger re-arms it" else "Repeats at every further 1% drop") { v ->
                vm.update(Section.NONE) { it.copy(batteryOncePerCycle = v) }
            }
            ClickRow("Message", "Edit") { editMsg = true }
            Hint(s.batteryLowMsg)
            Hint("Placeholders: {name}, {threshold}, {level}")
            OutlinedButton(onClick = {
                val demo = DeviceStatus.Battery(level = (s.batteryThreshold - 1).coerceAtLeast(1), plugged = false, full = false, tempC = null)
                vm.previewAnnouncement(MonitorService.batteryText(s, BatteryRules.Kind.LOW, demo), s.batteryVoice)
            }) { Text("Test warning") }
        }

        Section("More announcements (optional)") {
            SwitchRow("Charging started", s.batteryCharging) { v -> vm.update(Section.NONE) { it.copy(batteryCharging = v) } }
            SwitchRow("Battery reaches 50% while charging", s.battery50) { v -> vm.update(Section.NONE) { it.copy(battery50 = v) } }
            SwitchRow("Battery reaches 80% while charging", s.battery80) { v -> vm.update(Section.NONE) { it.copy(battery80 = v) } }
            SwitchRow("Battery fully charged", s.batteryFull) { v -> vm.update(Section.NONE) { it.copy(batteryFull = v) } }
            SwitchRow("Battery temperature warning", s.batteryTemp,
                if (b?.tempC == null) "This device does not report battery temperature" else "At ${BatteryRules.HOT_C.toInt()} °C or above",
                enabled = b?.tempC != null || s.batteryTemp) { v -> vm.update(Section.NONE) { it.copy(batteryTemp = v) } }
        }

        Section("Silent hours") {
            Text("Speak only between")
            TimeRow("From", s.batteryStartMin) { v -> vm.update(Section.NONE) { it.copy(batteryStartMin = v) } }
            TimeRow("Until", s.batteryEndMin) { v -> vm.update(Section.NONE) { it.copy(batteryEndMin = v) } }
            Hint("Outside these hours a low-battery warning is shown as a silent notification; other battery events are skipped.")
        }
        Hint("Reacts to Android's battery broadcasts (no polling). Each event is announced once and the state survives " +
            "restarts, so nothing is repeated. Uses the voice set on the Speaking Clock page.")
    }
    if (editMsg) TextDialog("Low-battery message", s.batteryLowMsg, onDismiss = { editMsg = false }) { v ->
        vm.update(Section.NONE) { it.copy(batteryLowMsg = v.ifBlank { it.batteryLowMsg }) }; editMsg = false
    }
    if (customThreshold) NumberDialog("Low-battery threshold (%)", s.batteryThreshold, 5, 50, onDismiss = { customThreshold = false }) { v ->
        vm.update(Section.NONE) { it.copy(batteryThreshold = v) }; customThreshold = false
    }
}
