package com.shubham.speakingclock.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.security.FrontCamera
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.Page

@SuppressLint("BatteryLife")
@Composable
fun PermissionsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val tick by vm.permTick.collectAsState()
    val refresh = { vm.onResume() }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    fun open(intent: Intent, fallback: Intent? = null) {
        AppLock.allowExternalTrip()
        try { ctx.startActivity(intent) } catch (_: ActivityNotFoundException) {
            fallback?.let { runCatching { ctx.startActivity(it) } }
        }
    }
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    val st = remember(tick) { PermState(ctx) }

    Page {
        Hint("Each feature only needs its own permissions. Nothing is uploaded anywhere: the app has no internet permission.")

        if (Build.VERSION.SDK_INT >= 33) PermCard("Notifications", st.notifications,
            "Shows break reminders, report notices and warnings.") {
            AppLock.allowExternalTrip(); single.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= 31) PermCard("Alarms & reminders (exact alarms)", st.exact,
            "Lets the speaking clock announce exactly on time and reminders fire on schedule.") {
            open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")), appDetails)
        }
        PermCard("Usage access", st.usage,
            "Needed to measure how long you actively use the phone (Mobile Usage) and to show other apps' cache sizes " +
                "(Device Cleanup). Find \"S-Prime\" in the list and allow it.") {
            open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), appDetails)
        }
        PermCard("Location (precise)", st.fine,
            "Needed to record your location history, and by Android rule to read the Wi-Fi network name for " +
                "Wi-Fi announcements. Approximate location works for history but is less accurate.") {
            AppLock.allowExternalTrip()
            multi.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
        if (Build.VERSION.SDK_INT >= 29) PermCard("Location – Allow all the time", st.background,
            "Needed to record location while the app is closed (hourly history). Choose \"Allow all the time\" on the next screen." +
                if (!st.anyLoc) " Grant location first." else "", enabled = st.anyLoc) {
            // On Android 11+ this opens the system location-permission page for the app.
            AppLock.allowExternalTrip(); single.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        PermCard("Location services (GPS) on", st.gpsOn, "The phone's location setting must be on to get a fix.") {
            open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
        PermCard("Send SMS (optional)", st.sms,
            "Only for \"Send directly\" mode. Without it, reports open in your SMS app for you to send." +
                if (!st.telephony) " This device has no SMS capability." else "", enabled = st.telephony) {
            AppLock.allowExternalTrip(); single.launch(Manifest.permission.SEND_SMS)
        }
        PermCard("Camera (optional)", st.camera,
            "Only for Security capture: one front-camera photo when a wrong PIN is entered repeatedly on S-Prime's lock screen. " +
                "Photos stay encrypted on this phone." + if (!st.frontCamera) " No front camera found." else "") {
            AppLock.allowExternalTrip(); single.launch(Manifest.permission.CAMERA)
        }
        PermCard("Ignore battery optimization", st.battery,
            "Recommended so Android doesn't delay announcements, reminders and location samples.") {
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        PermCard("Text-to-speech voices", null,
            "Install or update voices and languages in your TTS engine settings (works offline once installed).", action = "Open") {
            open(Intent("com.android.settings.TTS_SETTINGS"), Intent(Settings.ACTION_SETTINGS))
        }
        PermCard("All app settings", null, "Open Android's settings page for this app.", action = "Open") { open(appDetails) }
    }
}

private class PermState(c: Context) {
    val notifications = Perms.notifications(c)
    val exact = Perms.exactAlarms(c)
    val usage = Perms.usageAccess(c)
    val fine = Perms.fineLocation(c)
    val anyLoc = Perms.anyLocation(c)
    val background = Perms.backgroundLocation(c)
    val gpsOn = Perms.locationServicesOn(c)
    val sms = Perms.sms(c)
    val telephony = Perms.hasTelephony(c)
    val battery = Perms.ignoringBatteryOptimizations(c)
    val camera = FrontCamera.hasPermission(c)
    val frontCamera = FrontCamera.frontCameraId(c) != null
}

@Composable
private fun PermCard(title: String, granted: Boolean?, why: String, enabled: Boolean = true, action: String = "Grant", onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                when (granted) {
                    true -> Text("Granted", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    false -> Text("Not granted", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    null -> {}
                }
                Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (granted != true) FilledTonalButton(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}
