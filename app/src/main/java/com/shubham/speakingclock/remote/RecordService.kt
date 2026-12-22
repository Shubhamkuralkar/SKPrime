package com.shubham.speakingclock.remote

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records a short ambient audio clip after the key-protected SMS "record" command, so the owner can
 * hear their phone's surroundings if it is lost or stolen. It is never covert: a foreground-service
 * notification shows while recording, Android's on-screen microphone indicator is lit the whole time,
 * and the clip is saved only in S-Prime's private storage (never uploaded) to play in the app.
 */
class RecordService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var outFile: File? = null
    private val stop = Runnable { finish(ok = true) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { finish(ok = true); return START_NOT_STICKY }
        val seconds = (intent?.getIntExtra(EXTRA_SECONDS, 20) ?: 20).coerceIn(MIN_SEC, MAX_SEC)
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_REMOTE, notification("Recording audio for $seconds s (microphone in use)"), type)
        } catch (e: Exception) {
            Log.w(TAG, "Record service could not start in foreground", e); stopSelf(); return START_NOT_STICKY
        }
        if (!startRecording()) { finish(ok = false); return START_NOT_STICKY }
        handler.postDelayed(stop, seconds * 1000L)
        return START_NOT_STICKY
    }

    private fun startRecording(): Boolean = try {
        val dir = recordingsDir(this)
        val file = File(dir, "rec_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".m4a")
        outFile = file
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(96_000)
        r.setAudioSamplingRate(44_100)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        true
    } catch (e: Exception) {
        Log.w(TAG, "Recording failed to start", e)
        outFile?.delete(); outFile = null
        false
    }

    private fun finish(ok: Boolean) {
        handler.removeCallbacks(stop)
        val file = outFile
        val recorded = recorder?.let {
            runCatching { it.stop() }.isSuccess.also { _ -> runCatching { it.release() } }
        } ?: false
        recorder = null
        if (ok && recorded && file != null && file.length() > 0) {
            Notifications.post(this, Notifications.ID_REMOTE_EVENT + 44,
                Notifications.simple(this, Notifications.CH_REMOTE, "Audio recorded",
                    "${file.length() / 1024} KB saved. Open S-Prime › Safety to play it.", "commands"))
        } else {
            file?.delete()
            Notifications.post(this, Notifications.ID_REMOTE_EVENT + 44,
                Notifications.simple(this, Notifications.CH_REMOTE, "Audio not recorded",
                    "Android did not allow recording on this phone.", "commands"))
        }
        outFile = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(stop)
        runCatching { recorder?.release() }
        recorder = null
        super.onDestroy()
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, Notifications.CH_REMOTE)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("S-Prime SMS command")
        .setContentText(text)
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(Notifications.openAppIntent(this, "commands"))
        .addAction(0, "Stop", PendingIntent.getService(this, 45, Intent(this, RecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        private const val TAG = "S-Prime"
        const val ACTION_RECORD = "record"
        const val ACTION_STOP = "stop_record"
        const val EXTRA_SECONDS = "seconds"
        const val MIN_SEC = 5
        const val MAX_SEC = 60

        /** S-Prime-private folder holding the recorded clips (not visible to other apps, never uploaded). */
        fun recordingsDir(c: Context): File = File(c.filesDir, "recordings").apply { mkdirs() }

        /** Clips newest first. */
        fun list(c: Context): List<File> =
            recordingsDir(c).listFiles { f -> f.isFile && f.extension == "m4a" }?.sortedByDescending { it.lastModified() } ?: emptyList()

        /** Starts a recording of [seconds]; returns false if the service could not be started. */
        fun start(c: Context, seconds: Int): Boolean = try {
            ContextCompat.startForegroundService(c, Intent(c, RecordService::class.java)
                .setAction(ACTION_RECORD).putExtra(EXTRA_SECONDS, seconds))
            true
        } catch (e: Exception) { Log.w(TAG, "Could not start record service", e); false }
    }
}
