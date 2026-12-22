package com.shubham.speakingclock.monitor

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.remote.LowBatteryAlert
import com.shubham.speakingclock.speech.Speaker
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * One foreground service for both Wi-Fi and battery announcements. Android does not deliver
 * connectivity or battery-level broadcasts to closed apps, so a running process is required;
 * it only reacts to system callbacks (no polling) and shows a low-priority ongoing notification.
 * Runs only while at least one of them (or the low-battery location SMS) is enabled.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val speech = Channel<Pair<String, () -> Unit>>(Channel.UNLIMITED)
    private var wifi: WifiWatcher? = null
    private var batteryRegistered = false
    private var flags: BatteryRules.Flags? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            DeviceStatus.parseBattery(intent)?.let(::onBattery)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            val speaker = Speaker(this@MonitorService)
            for ((text, onFail) in speech) {
                val ok = !inCall() && speaker.speak(text, settings())
                Log.i(TAG, "Spoke ok=$ok: $text")
                if (!ok) onFail()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_MONITOR, notification(), type)
        } catch (e: Exception) {
            Log.w(TAG, "Monitor could not start in foreground", e)
            stopSelf(); return START_NOT_STICKY
        }
        running = true
        sync()
        return START_STICKY
    }

    /** Starts/stops the individual watchers to match the settings. */
    private fun sync() {
        val s = settings()
        if (!needed(s)) { shutdown(); return }

        if (s.wifiEnabled && wifi == null) wifi = WifiWatcher(this, ::onWifi).also { it.start() }
        if (!s.wifiEnabled) { wifi?.stop(); wifi = null }

        val wantBattery = s.batteryEnabled || s.lowBatLocation
        if (wantBattery && !batteryRegistered) {
            ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            batteryRegistered = true
        }
        if (!wantBattery && batteryRegistered) { unregisterReceiver(batteryReceiver); batteryRegistered = false }

        Notifications.post(this, Notifications.ID_MONITOR, notification())
    }

    // --- Wi-Fi ---

    private fun onWifi(connected: Boolean, ssid: String?, initial: Boolean) {
        val s = settings()
        val rt = Graph.runtime(this)
        val prev = rt.string(RuntimeState.WIFI_STATE)
        val cur = if (connected) "on:${ssid.orEmpty()}" else "off"
        if (prev == cur) return
        rt.edit { putString(RuntimeState.WIFI_STATE, cur) }
        // Baseline after (re)starting: remember the state silently, never re-announce it.
        if (initial || prev.isEmpty()) return

        val wasOn = prev.startsWith("on:")
        val prevSsid = prev.removePrefix("on:")
        val event = when {
            connected && !wasOn -> true
            !connected && wasOn -> false
            // Still connected; only the name changed. Announce a switch to a different named network
            // only when names are announced (a name becoming known/unknown is not an event).
            connected && s.wifiSayName && prevSsid.isNotEmpty() && !ssid.isNullOrEmpty() -> true
            else -> return
        }
        if (event && !s.wifiOnConnect || !event && !s.wifiOnDisconnect) return
        val text = wifiText(s, event, ssid)
        rt.edit {
            putString(RuntimeState.WIFI_LAST_EVENT, if (event) "Connected${ssid?.let { " to $it" } ?: ""}" else "Disconnected")
            putLong(RuntimeState.WIFI_LAST_EVENT_AT, System.currentTimeMillis())
        }
        if (!inWindow(s.wifiStartMin, s.wifiEndMin)) return
        announce(text, s.wifiVoice, Notifications.ID_WIFI_EVENT, "Wi-Fi", quiet = false)
    }

    // --- Battery ---

    private fun onBattery(b: DeviceStatus.Battery) {
        val s = settings()
        if (s.lowBatLocation) scope.launch(Dispatchers.IO) { LowBatteryAlert.check(this@MonitorService, b) }
        if (!s.batteryEnabled) return
        val rt = Graph.runtime(this)
        val prev = flags ?: loadFlags(rt)
        val (next, events) = BatteryRules.evaluate(prev, b, s.batteryThreshold, s.batteryOncePerCycle)
        if (next != prev) saveFlags(rt, next)
        flags = next

        val active = inWindow(s.batteryStartMin, s.batteryEndMin)
        for (e in events) {
            val enabled = when (e) {
                BatteryRules.Kind.LOW -> true
                BatteryRules.Kind.CHARGING -> s.batteryCharging
                BatteryRules.Kind.P50 -> s.battery50
                BatteryRules.Kind.P80 -> s.battery80
                BatteryRules.Kind.FULL -> s.batteryFull
                BatteryRules.Kind.HOT -> s.batteryTemp
            }
            if (!enabled) continue
            val text = batteryText(s, e, b)
            rt.edit {
                putString(RuntimeState.BAT_LAST_EVENT, text)
                putLong(RuntimeState.BAT_LAST_EVENT_AT, System.currentTimeMillis())
            }
            when {
                active -> announce(text, s.batteryVoice, Notifications.ID_BATTERY_EVENT, "Battery", quiet = false)
                // Quiet hours: a low-battery warning is still shown, silently; other events are skipped.
                e == BatteryRules.Kind.LOW -> notify(text, Notifications.ID_BATTERY_EVENT, "Battery", quiet = true)
            }
        }
    }

    private fun loadFlags(rt: RuntimeState) = BatteryRules.Flags(
        known = rt.bool(RuntimeState.BAT_KNOWN), plugged = rt.bool(RuntimeState.BAT_PLUGGED),
        lowDone = rt.bool(RuntimeState.BAT_LOW_DONE), lowLevel = rt.int(RuntimeState.BAT_LOW_LEVEL, 101),
        done50 = rt.bool(RuntimeState.BAT_50_DONE), done80 = rt.bool(RuntimeState.BAT_80_DONE),
        fullDone = rt.bool(RuntimeState.BAT_FULL_DONE), tempDone = rt.bool(RuntimeState.BAT_TEMP_DONE))

    private fun saveFlags(rt: RuntimeState, f: BatteryRules.Flags) = rt.edit {
        putBoolean(RuntimeState.BAT_KNOWN, f.known); putBoolean(RuntimeState.BAT_PLUGGED, f.plugged)
        putBoolean(RuntimeState.BAT_LOW_DONE, f.lowDone); putInt(RuntimeState.BAT_LOW_LEVEL, f.lowLevel)
        putBoolean(RuntimeState.BAT_50_DONE, f.done50); putBoolean(RuntimeState.BAT_80_DONE, f.done80)
        putBoolean(RuntimeState.BAT_FULL_DONE, f.fullDone); putBoolean(RuntimeState.BAT_TEMP_DONE, f.tempDone)
    }

    // --- Output ---

    private fun announce(text: String, voice: Boolean, id: Int, title: String, quiet: Boolean) {
        if (voice) speech.trySend(text to { notify(text, id, title, quiet) })   // falls back to a notification
        else notify(text, id, title, quiet)
    }

    private fun notify(text: String, id: Int, title: String, quiet: Boolean) =
        Notifications.post(this, id, Notifications.simple(this,
            if (quiet) Notifications.CH_ALERTS_QUIET else Notifications.CH_ALERTS, title, text,
            if (id == Notifications.ID_WIFI_EVENT) "wifi" else "battery"))

    private fun inCall(): Boolean {
        val mode = getSystemService(AudioManager::class.java).mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun inWindow(start: Int, end: Int): Boolean {
        val t = LocalTime.now(TimeUtil.zone())
        return TimeUtil.inWindow(t.hour * 60 + t.minute, start, end)
    }

    private fun settings() = Graph.settings(this).value

    private fun notification() = NotificationCompat.Builder(this, Notifications.CH_MONITOR)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("S-Prime is listening for changes")
        .setContentText(settings().let { s ->
            listOfNotNull("Wi-Fi announcements".takeIf { s.wifiEnabled }, "Battery announcements".takeIf { s.batteryEnabled },
                "Low-battery location SMS".takeIf { s.lowBatLocation })
                .joinToString(" · ").ifBlank { "Starting…" } + " on"
        })
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(Notifications.openAppIntent(this, "home"))
        .build()

    private fun shutdown() {
        wifi?.stop(); wifi = null
        if (batteryRegistered) { unregisterReceiver(batteryReceiver); batteryRegistered = false }
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        wifi?.stop(); wifi = null
        if (batteryRegistered) runCatching { unregisterReceiver(batteryReceiver) }
        batteryRegistered = false
        running = false
        speech.close()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "S-Prime"
        @Volatile private var running = false

        fun wifiText(s: AppSettings, connected: Boolean, ssid: String?): String {
            val base = (if (connected) s.wifiConnectMsg else s.wifiDisconnectMsg).replace("{name}", s.userName).trim()
            if (!connected) return base.replace("{network}", "Wi-Fi")
            val net = ssid ?: "an unnamed network"
            return when {
                "{network}" in base -> base.replace("{network}", if (s.wifiSayName) net else "Wi-Fi")
                s.wifiSayName && ssid != null -> "$base Network: $ssid."
                else -> base
            }
        }

        fun batteryText(s: AppSettings, e: BatteryRules.Kind, b: DeviceStatus.Battery): String = when (e) {
            BatteryRules.Kind.LOW -> s.batteryLowMsg.replace("{name}", s.userName)
                .replace("{threshold}", s.batteryThreshold.toString()).replace("{level}", b.level.toString()).trim()
            BatteryRules.Kind.CHARGING -> "${s.userName}, charging started. Battery at ${b.level}%."
            BatteryRules.Kind.P50 -> "Battery has reached 50%."
            BatteryRules.Kind.P80 -> "Battery has reached 80%."
            BatteryRules.Kind.FULL -> "${s.userName}, the battery is fully charged."
            BatteryRules.Kind.HOT -> "Warning: the battery is hot, ${b.tempC?.toInt()} degrees Celsius."
        }

        private fun needed(s: AppSettings) = s.wifiEnabled || s.batteryEnabled || s.lowBatLocation

        /** Starts, re-syncs or stops the service to match the settings. Returns false if Android refused. */
        fun apply(context: Context): Boolean {
            val s = Graph.settings(context).value
            val intent = Intent(context, MonitorService::class.java)
            if (!needed(s)) {
                if (running) context.stopService(intent)
                return true
            }
            return try {
                // A running foreground service may simply be re-synced; a new start must be a foreground start.
                if (running) context.startService(intent) else ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Could not start monitor", e); false
            }
        }
    }
}
