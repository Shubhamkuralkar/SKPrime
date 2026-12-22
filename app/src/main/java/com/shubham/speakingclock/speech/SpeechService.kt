package com.shubham.speakingclock.speech

import android.app.Service
import android.content.Context
import android.content.Intent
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
import com.shubham.speakingclock.system.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service that speaks queued texts and stops itself.
 * Started from exact alarms (an allowed foreground-service start). Android defers showing the
 * notification for ~10 s, so a normal announcement finishes without a visible notification.
 */
class SpeechService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, Notifications.CH_SPEECH)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Speaking…")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_SPEECH, n, type)
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        intent?.getStringExtra(EXTRA_TEXT)?.let { queue.trySend(it) }
        if (!started) {
            started = true
            scope.launch {
                val speaker = Speaker(this@SpeechService)
                while (true) {
                    val text = queue.tryReceive().getOrNull() ?: break
                    if (inCall()) { Log.i(TAG, "Skipped (in call): $text"); continue }
                    val ok = speaker.speak(text, Graph.settings(this@SpeechService).value)
                    Log.i(TAG, "Spoke ok=$ok: $text")
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun inCall(): Boolean {
        val mode = getSystemService(AudioManager::class.java).mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_TEXT = "text"
        private const val TAG = "SpeakingClock"

        /** Returns false if the system refused to start the service (caller may fall back). */
        fun speak(context: Context, text: String): Boolean = try {
            ContextCompat.startForegroundService(context,
                Intent(context, SpeechService::class.java).putExtra(EXTRA_TEXT, text))
            true
        } catch (e: Exception) {
            false
        }
    }
}
