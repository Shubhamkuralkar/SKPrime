package com.shubham.speakingclock.remote

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.R
import com.shubham.speakingclock.system.Notifications

/**
 * Keeps S-Prime alive while the torch is on (Android switches a torch off when the app that set
 * it goes away) and plays the "find my phone" alarm. Shows an ongoing notification with Stop.
 * Stops itself after the configured time.
 */
class RemoteService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var torchId: String? = null
    private var player: MediaPlayer? = null
    private var savedAlarmVolume = -1
    private val stopAll = Runnable { stopEverything() }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            // Torch switched off elsewhere (quick settings, another app): nothing left to keep alive.
            if (cameraId == torchId && !enabled) { torchId = null; if (player == null) stopEverything() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopEverything(); return START_NOT_STICKY }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val what = when (intent?.action) {
            ACTION_RING -> "Ringing (find my phone)"
            ACTION_ALARM -> "Alarm (set by SMS)"
            else -> "Torch is on"
        }
        try {
            ServiceCompat.startForeground(this, Notifications.ID_REMOTE, notification(what), type)
        } catch (e: Exception) {
            Log.w(TAG, "Remote service could not start in foreground", e); stopSelf(); return START_NOT_STICKY
        }
        val seconds = intent?.getIntExtra(EXTRA_SECONDS, 60) ?: 60
        when (intent?.action) {
            ACTION_TORCH -> {
                torchId = intent.getStringExtra(EXTRA_CAMERA)
                runCatching { getSystemService(CameraManager::class.java).registerTorchCallback(torchCallback, handler) }
            }
            ACTION_RING, ACTION_ALARM -> startRinging()
        }
        handler.removeCallbacks(stopAll)
        handler.postDelayed(stopAll, seconds * 1000L)
        return START_NOT_STICKY
    }

    private fun startRinging() {
        if (player != null) return
        val am = getSystemService(AudioManager::class.java)
        savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        player = try {
            MediaPlayer().apply {
                // Alarm usage plays even when the ringer is on silent or vibrate.
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@RemoteService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) { Log.w(TAG, "Ring failed", e); null }
    }

    private fun stopEverything() {
        handler.removeCallbacks(stopAll)
        player?.runCatching { stop(); release() }
        player = null
        if (savedAlarmVolume >= 0) {
            runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0) }
            savedAlarmVolume = -1
        }
        val cm = getSystemService(CameraManager::class.java)
        runCatching { cm.unregisterTorchCallback(torchCallback) }
        torchId?.let { id -> runCatching { cm.setTorchMode(id, false) } }
        torchId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopAll)
        player?.runCatching { stop(); release() }
        player = null
        super.onDestroy()
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, Notifications.CH_REMOTE)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("S-Prime SMS command")
        .setContentText(text)
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(Notifications.openAppIntent(this, "commands"))
        .addAction(0, "Stop", PendingIntent.getService(this, 41, Intent(this, RemoteService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        private const val TAG = "S-Prime"
        const val ACTION_TORCH = "torch"
        const val ACTION_RING = "ring"
        const val ACTION_ALARM = "alarm"
        const val ACTION_STOP = "stop"
        private const val EXTRA_SECONDS = "seconds"
        private const val EXTRA_CAMERA = "camera"

        /** Camera id that has a flash unit, or null. */
        fun flashCameraId(context: Context): String? = try {
            val cm = context.getSystemService(CameraManager::class.java)
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        } catch (_: Exception) { null }

        fun start(context: Context, action: String, seconds: Int, cameraId: String? = null): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, RemoteService::class.java)
                .setAction(action).putExtra(EXTRA_SECONDS, seconds).putExtra(EXTRA_CAMERA, cameraId))
            true
        } catch (e: Exception) { Log.w(TAG, "Could not start remote service", e); false }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, RemoteService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
