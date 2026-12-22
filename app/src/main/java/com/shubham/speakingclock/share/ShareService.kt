package com.shubham.speakingclock.share

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.R
import com.shubham.speakingclock.system.Notifications

/**
 * Keeps the local Wi-Fi share server alive while sharing is on, so transfers continue with the
 * screen off. Runs only between Start and Stop in the Share screen; it shows an ongoing notification
 * with the address and a Stop action.
 */
class ShareService : Service() {
    private var server: ShareServer? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        val ip = ShareState.localIp()
        if (ip == null) { ShareState.setRunning(false, null); shutdown(); return START_NOT_STICKY }

        val srv = ShareServer(applicationContext).also { server = it }
        val port = srv.start()
        if (port < 0) { ShareState.setRunning(false, null); shutdown(); return START_NOT_STICKY }
        val url = "http://$ip:$port"
        ShareState.setRunning(true, url)

        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_SHARE, notification(url), type)
        } catch (e: Exception) { shutdown(); return START_NOT_STICKY }
        return START_STICKY
    }

    private fun notification(url: String) = NotificationCompat.Builder(this, Notifications.CH_MONITOR)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Wi-Fi sharing active")
        .setContentText("Open $url in a browser on the same Wi-Fi")
        .setStyle(NotificationCompat.BigTextStyle().bigText("Open $url in a browser on the same Wi-Fi to download the shared files."))
        .setOngoing(true)
        .setContentIntent(Notifications.openAppIntent(this, "share"))
        .addAction(0, "Stop sharing", PendingIntentStop(this))
        .build()

    private fun shutdown() {
        server?.stop(); server = null
        ShareState.setRunning(false, null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { server?.stop(); server = null; ShareState.setRunning(false, null); super.onDestroy() }

    companion object {
        const val ACTION_STOP = "stop"
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, ShareService::class.java)); true
        } catch (_: Exception) { false }
        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, ShareService::class.java).setAction(ACTION_STOP)) }
        }
    }
}

private fun PendingIntentStop(context: Context) = android.app.PendingIntent.getService(
    context, 71, Intent(context, ShareService::class.java).setAction(ShareService.ACTION_STOP),
    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
