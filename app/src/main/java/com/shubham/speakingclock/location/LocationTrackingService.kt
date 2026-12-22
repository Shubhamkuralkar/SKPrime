package com.shubham.speakingclock.location

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service used only for intervals shorter than 15 minutes (WorkManager's minimum).
 * Shows a persistent notification for as long as tracking is active.
 */
class LocationTrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastSaved = 0L
    private var intervalMs = 0L
    private var registered = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val now = System.currentTimeMillis()
            if (now - lastSaved < intervalMs - 15_000) return
            lastSaved = now
            scope.launch {
                val rec = LocationRecorder.save(this@LocationTrackingService, location)
                setStatus("OK – ±${rec.accuracyM.toInt()} m via ${rec.provider}")
                updateNotification("Last fix ${TimeUtil.formatTime(rec.timeMillis)}")
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) { setStatus("Location services back on – waiting for fix") }
        override fun onProviderDisabled(provider: String) { setStatus("Failed – Location services (GPS) are turned off") }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Graph.settings(this).update { it.copy(locationEnabled = false) }
            stopTracking(); return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_LOCATION, notification("Waiting for first fix…"), type)
        } catch (e: Exception) {
            setStatus("Failed – could not start tracking in background; open the app")
            stopSelf(); return START_NOT_STICKY
        }
        intervalMs = Graph.settings(this).value.locationIntervalMin * 60_000L
        startUpdates()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        val lm = getSystemService(LocationManager::class.java)
        if (registered) lm.removeUpdates(listener)
        val pre = LocationRecorder.precheck(this, fromBackground = false)
        if (pre != null) { setStatus("Failed – $pre"); return }
        val provider = LocationRecorder.providers(lm, com.shubham.speakingclock.system.Perms.fineLocation(this)).firstOrNull()
        if (provider == null) { setStatus("Failed – no location provider enabled"); return }
        try {
            lm.requestLocationUpdates(provider, intervalMs, 0f, listener, Looper.getMainLooper())
            registered = true
        } catch (e: SecurityException) {
            setStatus("Failed – location permission revoked")
        }
    }

    private fun setStatus(s: String) = Graph.runtime(this).edit {
        putLong(RuntimeState.LOC_LAST_ATTEMPT_AT, System.currentTimeMillis())
        putString(RuntimeState.LOC_LAST_STATUS, s)
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, Notifications.CH_LOCATION)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Location tracking is active")
        .setContentText("Every ${Graph.settings(this).value.locationIntervalMin} min · $text")
        .setOngoing(true)
        .setContentIntent(Notifications.openAppIntent(this, "location"))
        .addAction(0, "Stop tracking", PendingIntent.getService(this, 31,
            Intent(this, LocationTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun updateNotification(text: String) = Notifications.post(this, Notifications.ID_LOCATION, notification(text))

    private fun stopTracking() {
        if (registered) getSystemService(LocationManager::class.java).removeUpdates(listener)
        registered = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (registered) getSystemService(LocationManager::class.java).removeUpdates(listener)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "stop"

        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, LocationTrackingService::class.java)); true
        } catch (e: Exception) { false }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationTrackingService::class.java))
        }
    }
}
