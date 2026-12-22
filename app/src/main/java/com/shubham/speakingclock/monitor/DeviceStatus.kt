package com.shubham.speakingclock.monitor

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import androidx.core.content.ContextCompat

/** One-off reads of the current Wi-Fi and battery state (no listeners, no polling). */
object DeviceStatus {
    data class Battery(val level: Int, val plugged: Boolean, val full: Boolean, val tempC: Float?)

    /** Reads the sticky ACTION_BATTERY_CHANGED broadcast; registering with a null receiver stores nothing. */
    fun battery(context: Context): Battery? =
        ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)?.let(::parseBattery)

    fun parseBattery(i: Intent): Battery? {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val pct = (level * 100 + scale / 2) / scale
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return Battery(
            level = pct.coerceIn(0, 100),
            plugged = plugged,
            full = plugged && (status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100),
            // Devices without a temperature sensor report nothing (or 0).
            tempC = if (temp == Int.MIN_VALUE || temp == 0) null else temp / 10f,
        )
    }

    /** Whether the device currently uses Wi-Fi, and its name when Android reveals it. */
    fun wifi(context: Context): Pair<Boolean, String?> {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val connected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        return connected to if (connected) currentSsid(context) else null
    }

    /**
     * Network name via WifiManager. Android only reveals it with location permission and location
     * turned on; otherwise it reports "<unknown ssid>", which is returned as null.
     */
    fun currentSsid(context: Context): String? = try {
        @Suppress("DEPRECATION")
        cleanSsid(context.applicationContext.getSystemService(WifiManager::class.java).connectionInfo?.ssid)
    } catch (_: SecurityException) { null }

    fun cleanSsid(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"") ?: return null
        return if (s.isBlank() || s == WifiManager.UNKNOWN_SSID.removeSurrounding("\"") || s == "<unknown ssid>") null else s
    }
}
