package com.shubham.speakingclock.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.MainActivity
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.RuntimeState

object Notifications {
    const val CH_SPEECH = "speech"
    const val CH_LOCATION = "location"
    const val CH_REPORTS = "reports"
    const val CH_STATUS = "status"
    const val CH_MONITOR = "monitor"
    const val CH_ALERTS = "device_alerts"
    const val CH_ALERTS_QUIET = "device_alerts_quiet"
    const val CH_SECURITY = "security"
    const val CH_TASKS = "tasks"
    const val CH_REMOTE = "sms_commands"
    private const val CH_USAGE_PREFIX = "usage_alert_v"

    const val ID_SPEECH = 1001
    const val ID_USAGE = 1002
    const val ID_LOCATION = 1003
    const val ID_REPORT_DAILY = 1004
    const val ID_REPORT_MONTHLY = 1005
    const val ID_STATUS_BASE = 1100
    const val ID_TEST_SMS = 1200
    const val ID_MONITOR = 1300
    const val ID_WIFI_EVENT = 1301
    const val ID_BATTERY_EVENT = 1302
    const val ID_SECURITY = 1303
    const val ID_MISSED_LOUD = 1304
    const val ID_TASK_BASE = 2000   // + task id % 1000
    const val ID_REMOTE = 3000
    const val ID_REMOTE_EVENT = 3001   // .. 3050
    const val ID_LOST = 3100
    const val ID_VIDEO_ALERT = 3150
    const val ID_SHARE = 3200
    const val ID_BIRTHDAY = 3300
    const val ID_THEFT = 3400          // ongoing while armed
    const val ID_THEFT_ALARM = 3401
    const val ID_SOS = 3410
    const val ID_SAFE_PLACE = 3420

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SPEECH, "Spoken announcements", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown briefly while the time is being spoken"
                setShowBadge(false)
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_LOCATION, "Location tracking", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Ongoing notification while frequent location tracking is active"
                setShowBadge(false)
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_REPORTS, "SMS reports", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Report sent / ready to send"
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Problems & permissions", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Warnings such as a revoked permission"
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Wi-Fi & battery monitor", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Ongoing notification while Wi-Fi or battery announcements are on"
                setShowBadge(false)
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Wi-Fi & battery alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Wi-Fi and battery events when \"notification only\" is chosen"
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS_QUIET, "Wi-Fi & battery alerts (quiet hours)", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Low-battery warnings outside the announcement hours, without sound"
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_SECURITY, "Security alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Wrong PIN attempts on the S-Prime lock screen"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_TASKS, "Task reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders for your tasks at their date and time"
            })
        nm.createNotificationChannel(
            NotificationChannel(CH_REMOTE, "SMS commands", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Shows every SMS command that was carried out or rejected"
            })
        ensureUsageChannel(context)
    }

    /**
     * Channel sound is immutable once created, so a sound change creates a new versioned channel
     * and deletes the old one.
     */
    fun usageChannelId(context: Context): String {
        val ver = Graph.runtime(context).int(RuntimeState.USAGE_ALERT_CHANNEL_VER, 1)
        return CH_USAGE_PREFIX + ver
    }

    fun ensureUsageChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val id = usageChannelId(context)
        if (nm.getNotificationChannel(id) != null) return
        val soundStr = Graph.settings(context).value.alertSoundUri
        val sound: Uri? = if (soundStr.isBlank()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        else Uri.parse(soundStr)
        nm.createNotificationChannel(
            NotificationChannel(id, "Break reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Attention reminders when phone usage exceeds your limit"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
                setSound(sound, AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            })
    }

    fun recreateUsageChannel(context: Context) {
        val rt = Graph.runtime(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(usageChannelId(context))
        rt.edit { putInt(RuntimeState.USAGE_ALERT_CHANNEL_VER, rt.int(RuntimeState.USAGE_ALERT_CHANNEL_VER, 1) + 1) }
        ensureUsageChannel(context)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(context: Context, screen: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (screen != null) i.putExtra(MainActivity.EXTRA_SCREEN, screen)
        return PendingIntent.getActivity(context, screen.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun post(context: Context, id: Int, n: android.app.Notification) {
        if (!canPost(context)) return
        try {
            context.getSystemService(NotificationManager::class.java).notify(id, n)
        } catch (_: SecurityException) { }
    }

    fun cancel(context: Context, id: Int) =
        context.getSystemService(NotificationManager::class.java).cancel(id)

    fun simple(context: Context, channel: String, title: String, text: String, screen: String? = null) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(context, screen))
            .setAutoCancel(true)
            .build()

    /**
     * Warns once about a missing permission (until it is granted again), so background work
     * never spams the user with duplicate notifications.
     */
    fun warnPermission(context: Context, key: String, title: String, text: String, screen: String) {
        val rt = Graph.runtime(context)
        val k = RuntimeState.PERM_WARNED_PREFIX + key
        if (rt.bool(k)) return
        rt.edit { putBoolean(k, true) }
        post(context, ID_STATUS_BASE + (key.hashCode() and 0x3F), simple(context, CH_STATUS, title, text, screen))
    }

    fun clearPermissionWarning(context: Context, key: String) {
        val rt = Graph.runtime(context)
        val k = RuntimeState.PERM_WARNED_PREFIX + key
        if (rt.bool(k)) {
            rt.edit { putBoolean(k, false) }
            cancel(context, ID_STATUS_BASE + (key.hashCode() and 0x3F))
        }
    }
}
