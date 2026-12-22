package com.shubham.speakingclock.remote

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.ui.AntiTheftActivity
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Anti-theft alarm. The owner turns it on and puts the phone down; unplugging the charger or moving the phone then
 * opens a PIN screen and, unless the S-Prime PIN is entered in time, rings at full volume until it is.
 */
object AntiTheft {
    enum class Phase { OFF, ARMING, WATCHING, GRACE, RINGING }

    /** [until]: elapsedRealtime at which ARMING or GRACE ends. */
    data class Status(val phase: Phase, val until: Long = 0)

    val status = MutableStateFlow(Status(Phase.OFF))

    fun isArmed(c: Context) = Graph.runtime(c).bool(RuntimeState.THEFT_ARMED)
    fun reason(c: Context) = Graph.runtime(c).string(RuntimeState.THEFT_REASON)

    fun hasMotionSensor(c: Context) =
        c.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    /** Turns the alarm on. Returns a problem description, or null when it is on. */
    fun arm(c: Context): String? {
        val s = Graph.settings(c).value
        val motion = s.theftMotion && hasMotionSensor(c)
        if (!s.theftCharger && !motion) return "Choose what should set it off first"
        if (!motion && DeviceStatus.battery(c)?.plugged != true) return "Plug in the charger first, or turn on the movement alarm"
        Graph.runtime(c).edit { putBoolean(RuntimeState.THEFT_ARMED, true); putString(RuntimeState.THEFT_REASON, "") }
        if (AntiTheftService.start(c)) return null
        stop(c)
        return "Android did not allow the alarm to start"
    }

    fun stop(c: Context) {
        Graph.runtime(c).edit { putBoolean(RuntimeState.THEFT_ARMED, false); putString(RuntimeState.THEFT_REASON, "") }
        c.stopService(Intent(c, AntiTheftService::class.java))
        status.value = Status(Phase.OFF)
        Notifications.cancel(c, Notifications.ID_THEFT_ALARM)
        AntiTheftActivity.dismiss()
    }

    /** After a restart of the phone or of S-Prime: watch again, or keep ringing if it had gone off. */
    fun resume(c: Context) { if (isArmed(c) && status.value.phase == Phase.OFF) AntiTheftService.start(c) }
}

class AntiTheftService : Service(), SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private val sound by lazy { AlarmSound(this) }
    private var detector: MotionDetector? = null
    private var chargerRegistered = false
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "S-Prime:antitheft")
            .apply { setReferenceCounted(false) }
    }

    private val chargerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = trip("the charger was unplugged")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_THEFT, notification("Starting…"), type)
        } catch (e: Exception) {
            Log.w(TAG, "Anti-theft could not start in foreground", e); stopSelf(); return START_NOT_STICKY
        }
        if (!AntiTheft.isArmed(this)) { stopSelf(); return START_NOT_STICKY }
        if (AntiTheft.status.value.phase != AntiTheft.Phase.OFF) return START_STICKY   // already on: nothing to redo
        wake(true)
        if (AntiTheft.reason(this).isNotEmpty()) { ring(); return START_STICKY }
        val s = Graph.settings(this).value
        phase(AntiTheft.Phase.ARMING, s.theftArmSec, "Turning on in ${s.theftArmSec} s – put the phone down")
        handler.postDelayed(::watch, s.theftArmSec * 1000L)
        return START_STICKY
    }

    private fun watch() {
        val s = Graph.settings(this).value
        if (s.theftCharger) {
            ContextCompat.registerReceiver(this, chargerReceiver, IntentFilter(Intent.ACTION_POWER_DISCONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
            chargerRegistered = true
        }
        val sm = getSystemService(SensorManager::class.java)
        val sensor = if (s.theftMotion) sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
        if (sensor != null) {
            detector = MotionDetector(s.theftSensitivity)
            sm.registerListener(this, sensor, 200_000)   // 5 readings a second
        }
        wake(sensor != null)   // the sensor is silent while the processor sleeps; the charger event wakes it by itself
        val what = listOfNotNull("unplugged".takeIf { s.theftCharger }, "moved".takeIf { sensor != null }).joinToString(" or ")
        phase(AntiTheft.Phase.WATCHING, 0, "Rings if the phone is $what. Tap and enter your PIN to turn it off.")
    }

    override fun onSensorChanged(e: SensorEvent) {
        // While it rings for a call or a call is on, movement is expected (and vibration shakes the phone).
        if (getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        if (detector?.moved(e.values[0], e.values[1], e.values[2]) == true) trip("the phone was moved")
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun trip(reason: String) {
        if (AntiTheft.status.value.phase != AntiTheft.Phase.WATCHING) return
        Log.i(TAG, "Anti-theft: $reason")
        wake(true)
        unwatch()
        Graph.runtime(this).edit { putString(RuntimeState.THEFT_REASON, reason) }
        val grace = Graph.settings(this).value.theftGraceSec
        if (grace <= 0) { ring(); return }
        phase(AntiTheft.Phase.GRACE, grace, "Enter your PIN: $reason")
        showScreen()
        handler.postDelayed(::ring, grace * 1000L)
    }

    private fun ring() {
        val reason = AntiTheft.reason(this)
        phase(AntiTheft.Phase.RINGING, 0, "ALARM: $reason. Enter the S-Prime PIN to stop it.")
        if (!AntiTheftActivity.showing) showScreen()   // e.g. sent away with Home during the countdown
        sound.start()
        keepLoud()
        val s = Graph.settings(this).value
        val app = applicationContext
        if (s.theftSms) Graph.appScope.launch(Dispatchers.IO) {
            LocationSms.sendAll(app, s.trustedNumbers(), "S-Prime ALARM: $reason on ${s.userName}'s phone at " +
                "${TimeUtil.formatDateTime(System.currentTimeMillis())}. Location: ${LocationSms.text(app)}", "Anti-theft alarm")
        }
    }

    /** Volume keys cannot quieten it for more than a moment. */
    private fun keepLoud() {
        sound.fullVolume()
        handler.postDelayed(::keepLoud, 1000)
    }

    private fun showScreen() {
        val intent = Intent(this, AntiTheftActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val n = NotificationCompat.Builder(this, Notifications.CH_SECURITY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Anti-theft alarm")
            .setContentText("Enter the S-Prime PIN to stop it")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(screenIntent(), true)
            .setContentIntent(screenIntent())
            .build()
        Notifications.post(this, Notifications.ID_THEFT_ALARM, n)
        runCatching { startActivity(intent) }
    }

    private fun screenIntent() = PendingIntent.getActivity(this, 64, Intent(this, AntiTheftActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun phase(p: AntiTheft.Phase, seconds: Int, text: String) {
        AntiTheft.status.value = AntiTheft.Status(p, SystemClock.elapsedRealtime() + seconds * 1000L)
        Notifications.post(this, Notifications.ID_THEFT, notification(text))
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, Notifications.CH_MONITOR)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Anti-theft alarm is on")
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(screenIntent())
        .build()

    private fun wake(on: Boolean) { if (on) wakeLock.acquire() else if (wakeLock.isHeld) wakeLock.release() }

    private fun unwatch() {
        if (chargerRegistered) unregisterReceiver(chargerReceiver)
        chargerRegistered = false
        getSystemService(SensorManager::class.java).unregisterListener(this)
        detector = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unwatch()
        sound.stop()
        wake(false)
        AntiTheft.status.value = AntiTheft.Status(AntiTheft.Phase.OFF)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "S-Prime"

        fun start(c: Context): Boolean = try {
            ContextCompat.startForegroundService(c, Intent(c, AntiTheftService::class.java)); true
        } catch (e: Exception) { Log.w(TAG, "Could not start anti-theft", e); false }
    }
}
