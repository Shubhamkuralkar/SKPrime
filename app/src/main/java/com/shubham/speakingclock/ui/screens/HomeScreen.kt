package com.shubham.speakingclock.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import com.shubham.speakingclock.R
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.remote.CommandExecutor
import com.shubham.speakingclock.remote.Need
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.location.LocationScheduler
import com.shubham.speakingclock.security.PinManager
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BIG_TIME = DateTimeFormatter.ofPattern("hh:mm:ss a", Locale.US)
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.US)

@Composable
fun HomeScreen(vm: AppViewModel, go: (Screen) -> Unit, simple: Boolean = false) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    val perm by vm.permTick.collectAsState()
    val usage by vm.usage.collectAsState()
    val today by vm.todayUsageMs.collectAsState()
    val last by vm.lastLocation.collectAsState()
    val rt = vm.runtime
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1000 - now % 1000) }
    }
    LaunchedEffect(now / 60_000) { vm.refreshUsage() }
    val ok = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    @Suppress("UNUSED_EXPRESSION") rtv; @Suppress("UNUSED_EXPRESSION") perm

    val slow = now / 10_000   // device status is refreshed every 10 s, not every second
    val wifi = remember(slow, perm) { DeviceStatus.wifi(ctx) }
    val battery = remember(slow) { DeviceStatus.battery(ctx) }
    val cleanup by vm.cleanup.collectAsState()
    LaunchedEffect(slow / 6) { vm.refreshCleanup() }
    val attempts by vm.failedAttempts.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val notes by vm.notes.collectAsState()
    var cleanResult by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()

    Page {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.showLogo) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    Image(painterResource(R.drawable.sprime_logo), "S-Prime logo", Modifier.size(44.dp))
                    Text("S-Prime", Modifier.padding(start = 10.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                val z = TimeUtil.zdt(now)
                Text(BIG_TIME.format(z), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(LONG_DATE.format(z), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Hello, ${s.userName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.speakNow() }) { Text("Speak time now") }
                }
            }
        }

        val next = rt.long(RuntimeState.NEXT_ANNOUNCE_AT)
        Tile("Speaking clock", onClick = { go(Screen.CLOCK) },
            status = if (s.clockEnabled) "ON · every ${TimeUtil.durationLabel(s.clockIntervalMin.toLong())}" else "OFF",
            statusColor = if (s.clockEnabled) ok else bad,
            lines = listOf("Next announcement" to if (s.clockEnabled && next > 0) TimeUtil.formatDateTime(next) else "—") +
                if (s.clockEnabled && !rt.bool(RuntimeState.CLOCK_EXACT_OK, true)) listOf("Note" to "Exact alarms not allowed – may be late") else emptyList())

        val nextTask = tasks.filter { !it.done && !it.announced && it.dueMillis > now }.minByOrNull { it.dueMillis }
        val todayDate = TimeUtil.zdt(now).toLocalDate()
        Tile("Tasks & notes", onClick = { go(Screen.TASKS) },
            status = "${tasks.count { !it.done && TimeUtil.zdt(it.dueMillis).toLocalDate() == todayDate }} today",
            statusColor = ok,
            lines = listOf(
                "Next reminder" to (nextTask?.let { "${TimeUtil.formatDateTime(it.dueMillis)} · ${it.title}" } ?: "—"),
                "Notes" to "${notes.size} saved"))

        if (!simple) {
        val u = usage
        Tile("Mobile usage", onClick = { go(Screen.USAGE) },
            status = when {
                !Perms.usageAccess(ctx) -> "Usage access needed"
                s.usageEnabled -> "Monitoring ON"
                else -> "Monitoring OFF"
            },
            statusColor = if (s.usageEnabled && Perms.usageAccess(ctx)) ok else bad,
            lines = listOf(
                "Today's usage" to (today?.let { TimeUtil.durationLabel(it / 60_000) } ?: "—"),
                "Next break reminder" to when {
                    u == null || !s.usageEnabled -> "—"
                    u.reminderActive -> "Active – waiting for OK"
                    !u.inWindow -> "Outside monitoring hours"
                    else -> "after ${TimeUtil.durationLabel((u.limitMin - u.usedMin).coerceAtLeast(0))} more use"
                }))

        Tile("Location", onClick = { go(Screen.LOCATION) },
            status = when {
                !s.locationEnabled -> "Tracking OFF"
                LocationRecorder.precheck(ctx, fromBackground = !LocationScheduler.usesService(s.locationIntervalMin)) != null -> "Needs attention"
                else -> "Tracking ON · every ${TimeUtil.durationLabel(s.locationIntervalMin.toLong())}"
            },
            statusColor = if (s.locationEnabled && LocationRecorder.precheck(ctx, false) == null) ok else bad,
            lines = listOf(
                "Last recorded" to (last?.let { "${it.date} ${it.time}" } ?: "none yet"),
                "Last attempt" to rt.string(RuntimeState.LOC_LAST_STATUS).ifBlank { "—" }))

        Tile("Daily SMS report", onClick = { go(Screen.SMS) },
            status = when {
                !s.dailyEnabled -> "OFF"
                !s.smsConsent -> "Consent needed"
                else -> "ON · ${TimeUtil.minutesLabel(s.dailyTimeMin)}"
            },
            statusColor = if (s.dailyEnabled && s.smsConsent) ok else bad,
            lines = listOf("Last daily report" to rt.string(RuntimeState.DAILY_LAST_STATUS).ifBlank { "never" }))

        val (wifiOn, ssid) = wifi
        Tile("Wi-Fi", onClick = { go(Screen.WIFI) },
            status = if (wifiOn) "Connected" else "Not connected", statusColor = if (wifiOn) ok else bad,
            lines = listOf(
                "Network" to if (wifiOn) ssid ?: "name hidden by Android" else "—",
                "Announcements" to if (s.wifiEnabled) (if (s.wifiVoice) "ON · voice" else "ON · notification") else "OFF"))

        Tile("Battery", onClick = { go(Screen.BATTERY) },
            status = battery?.let { "${it.level}%" + if (it.full) " · full" else if (it.plugged) " · charging" else "" } ?: "unknown",
            statusColor = if ((battery?.level ?: 100) < s.batteryThreshold && battery?.plugged != true) bad else ok,
            lines = listOf(
                "Low-battery announcement" to if (s.batteryEnabled) "ON · below ${s.batteryThreshold}%" else "OFF",
                "Temperature" to (battery?.tempC?.let { "%.1f °C".format(it) } ?: "not reported")))
        }

        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Device storage", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(cleanup?.storage?.let { "${Cleaner.gb(it.freeBytes)} free" } ?: "…", color = ok, style = MaterialTheme.typography.labelLarge)
                }
                Row {
                    Text("Last cleanup", Modifier.weight(0.45f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(cleanup?.takeIf { it.lastAt > 0 }?.let { TimeUtil.formatDateTime(it.lastAt) } ?: "never", Modifier.weight(0.55f),
                        style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { cleanResult = vm.cleanOwnCache() } }) { Text("CLEAN DEVICE") }
                    OutlinedButton(onClick = { go(Screen.CLEANUP) }) { Text("Details") }
                }
            }
        }

        if (!simple) {
        val pinSet = Graph.pin(ctx).state() == PinManager.State.SET
        val since = rt.long(RuntimeState.SEC_SEEN_UNTIL)
        Tile("Security", onClick = { go(Screen.SECURITY) },
            status = if (pinSet) "Protected" else "Not set", statusColor = if (pinSet) ok else bad,
            lines = listOf(
                "Auto-lock" to if (s.lockAfterSec == 0) "Immediately when leaving" else "After ${s.lockAfterSec} s away",
                "Security capture" to if (s.captureEnabled) "ON · after ${s.captureThreshold} wrong PINs" else "OFF",
                "Uninstall protection" to if (CommandExecutor.needMet(ctx, Need.ADMIN)) "ON" else "OFF",
                "SMS commands" to if (s.cmdEnabled) "ON" else "OFF",
                "Failed PIN attempts" to "${attempts.count { it.timeMillis > since }} new · ${attempts.size} recorded"))

        Tile("Safety & anti-theft", onClick = { go(Screen.SAFETY) },
            status = if (com.shubham.speakingclock.remote.LostMode.isActive(ctx)) "LOST MODE ON" else "Ready",
            statusColor = if (com.shubham.speakingclock.remote.LostMode.isActive(ctx)) bad else ok,
            lines = listOf(
                "SOS button" to if (s.sosEnabled) "ON" else "OFF",
                "Safe places" to if (s.safeEnabled) rt.string(RuntimeState.SAFE_STATUS).ifBlank { "ON" } else "OFF",
                "Anti-theft alarm" to if (com.shubham.speakingclock.remote.AntiTheft.isArmed(ctx)) "ON" else "OFF",
                "SIM-change alert" to if (s.simAlertEnabled) "ON" else "OFF",
                "Trusted number" to s.guardAlertNumber.ifBlank { "not set" }))

        OutlinedButton(onClick = { go(Screen.PERMISSIONS) }, modifier = Modifier.fillMaxWidth()) { Text("Check permissions") }
        }
    }

    cleanResult?.let { freed ->
        CleanResultDialog(freed, cleanup?.allAppsCache, onDismiss = { cleanResult = null }, onDetails = { go(Screen.CLEANUP) })
    }
}

@Composable
private fun Tile(title: String, status: String, statusColor: Color, lines: List<Pair<String, String>>, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(status, color = statusColor, style = MaterialTheme.typography.labelLarge)
            }
            lines.forEach { (k, v) ->
                Row {
                    Text(k, Modifier.weight(0.45f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v, Modifier.weight(0.55f), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
