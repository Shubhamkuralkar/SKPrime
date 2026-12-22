package com.shubham.speakingclock.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.location.LocationScheduler
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.InfoRow
import com.shubham.speakingclock.ui.MinuteChoice
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Screen
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.WarningCard
import com.shubham.speakingclock.util.TimeUtil

private const val HISTORY_PAGE = 100

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocationScreen(vm: AppViewModel, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    val rtv by vm.runtimeVersion.collectAsState()
    val list by vm.locations.collectAsState()
    val last by vm.lastLocation.collectAsState()
    var confirmAll by remember { mutableStateOf(false) }
    var confirmOld by remember { mutableStateOf<Int?>(null) }
    var shown by remember { mutableStateOf(HISTORY_PAGE) }
    @Suppress("UNUSED_EXPRESSION") rtv

    val usesService = LocationScheduler.usesService(s.locationIntervalMin)
    val problem = remember(perm, s.locationIntervalMin, rtv) { LocationRecorder.precheck(ctx, fromBackground = !usesService) }

    Page {
        if (problem != null) WarningCard(problem, "Fix") { go(Screen.PERMISSIONS) }

        Section("Location history") {
            SwitchRow("Record location periodically", s.locationEnabled,
                if (usesService) "Frequent mode: ongoing notification while active" else "Battery-friendly background mode") { v ->
                vm.update(Section.LOCATION) { it.copy(locationEnabled = v) }
            }
            MinuteChoice("Interval", s.locationIntervalMin, listOf(15, 30, 60, 120, 240),
                onChange = { v -> vm.update(Section.LOCATION) { it.copy(locationIntervalMin = v) } })
            Hint(if (usesService) "Intervals under 15 minutes need a foreground service with a visible notification and use more battery."
                else "Android may run background samples a few minutes late to save battery.")
            InfoRow("Last attempt", vm.runtime.long(RuntimeState.LOC_LAST_ATTEMPT_AT).takeIf { it > 0 }?.let(TimeUtil::formatDateTime) ?: "—")
            Hint(vm.runtime.string(RuntimeState.LOC_LAST_STATUS).ifBlank { "No attempt yet" })
            Button(onClick = { vm.recordLocationNow() }, enabled = Perms.anyLocation(ctx)) { Text("Record now") }
        }

        Section("Last recorded location") {
            val l = last
            if (l == null) Hint("Nothing recorded yet.") else {
                Text("${l.date}  ${l.time}", fontWeight = FontWeight.SemiBold)
                Text("%.6f, %.6f  (%s)".format(l.latitude, l.longitude, LocationRecorder.accuracyLabel(l)))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openMap(ctx, l) }) { Text("View on map") }
                    OutlinedButton(onClick = { share(ctx, l) }) { Text("Share") }
                }
            }
        }

        Section("Retention") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 365 to "1 year", 0 to "Forever").forEach { (d, label) ->
                    FilterChip(selected = s.retentionDays == d, onClick = {
                        vm.update(Section.NONE) { it.copy(retentionDays = d) }; vm.pruneNow()
                    }, label = { Text(label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { confirmOld = 7 }) { Text("Delete > 7 days") }
                TextButton(onClick = { confirmAll = true }) { Text("Delete all", color = MaterialTheme.colorScheme.error) }
            }
        }

        Section("History (${list.size}${if (list.size >= 1000) "+" else ""})") {
            if (list.isEmpty()) Hint("No locations recorded.")
            var lastDate = ""
            list.take(shown).forEach { r ->
                if (r.date != lastDate) {
                    lastDate = r.date
                    Text(r.date, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp))
                    HorizontalDivider()
                }
                HistoryRow(r, onMap = { openMap(ctx, r) }, onDelete = { vm.deleteLocation(r) })
            }
            if (list.size > shown) TextButton(onClick = { shown += HISTORY_PAGE }) { Text("Show more") }
        }
    }

    if (confirmAll) ConfirmDialog("Delete all history?", "This permanently removes every recorded location.", "Delete",
        onDismiss = { confirmAll = false }) { vm.deleteAllLocations() }
    confirmOld?.let { d ->
        ConfirmDialog("Delete old history?", "Remove locations older than $d days.", "Delete",
            onDismiss = { confirmOld = null }) { vm.deleteOlderThan(d) }
    }
}

@Composable
private fun HistoryRow(r: LocationRecord, onMap: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.time, style = MaterialTheme.typography.bodyLarge)
            Text("%.5f, %.5f · %s".format(r.latitude, r.longitude, LocationRecorder.accuracyLabel(r)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onMap) { Icon(Icons.Filled.LocationOn, "View on map") }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete") }
    }
}

/** Opens the location in any installed map app (geo: URI), falling back to the Google Maps web link. */
fun openMap(ctx: Context, r: LocationRecord) {
    AppLock.allowExternalTrip()
    val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${r.latitude},${r.longitude}?q=${r.latitude},${r.longitude}(${Uri.encode(r.date + " " + r.time)})"))
    try { ctx.startActivity(geo) } catch (_: ActivityNotFoundException) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.mapsLink))) } catch (_: ActivityNotFoundException) {}
    }
}

private fun share(ctx: Context, r: LocationRecord) {
    AppLock.allowExternalTrip()
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "${r.date} ${r.time} – ${r.mapsLink}"), "Share location"))
}
