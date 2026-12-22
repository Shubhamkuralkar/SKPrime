package com.shubham.speakingclock.remote

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.ui.LostActivity
import com.shubham.speakingclock.util.TimeUtil

/**
 * Lost mode: locks the phone, sounds the alarm, shows a full-screen "if found, call…" message over
 * the lock screen, and texts the location (to the SMS sender, else the trusted number) at a set
 * interval. It is cleared by an SMS "found" command or by unlocking the app with the PIN.
 * Everything it does is a documented capability; it never hides that the phone is doing something.
 */
object LostMode {

    fun isActive(c: Context) = Graph.runtime(c).bool(RuntimeState.LOST_ACTIVE)

    /** The on-screen message: the one sent with "lost <message>", else the saved one. */
    fun message(c: Context, s: AppSettings) =
        Graph.runtime(c).string(RuntimeState.LOST_MSG).ifBlank { s.lostMessage }
            .replace("{number}", s.guardAlertNumber.ifBlank { "the owner" })

    /**
     * Starts lost mode. [customMessage] replaces the screen message for this session; [to] receives
     * the location SMS (blank = trusted number). Returns a truthful summary of what was done.
     */
    fun start(c: Context, customMessage: String = "", to: String = ""): String {
        val s = Graph.settings(c).value
        val number = SmsSender.normalize(to.ifBlank { s.guardAlertNumber })
        Graph.runtime(c).edit {
            putBoolean(RuntimeState.LOST_ACTIVE, true); putString(RuntimeState.LOST_MSG, customMessage.trim().take(300))
            putString(RuntimeState.LOST_TO, number); putInt(RuntimeState.LOST_SENT, 0)
        }
        // Ring for the whole lost session; refreshed each location tick so it keeps going.
        val ringing = RemoteService.start(c, RemoteService.ACTION_RING, 10 * 60)
        val locked = runCatching {
            val dpm = c.getSystemService(DevicePolicyManager::class.java)
            dpm.isAdminActive(CommandExecutor.adminComponent(c)).also { if (it) dpm.lockNow() }
        }.getOrDefault(false)
        val screen = showScreen(c)
        scheduleLocation(c, firstDelayMs = 5_000)

        val min = s.lostLocationMin.coerceIn(5, 120)
        val loc = when {
            number.count { it.isDigit() } < 3 -> "Location SMS: not sent – no trusted number set."
            !SmsSender.canSendDirect(c) -> "Location SMS: not sent – Send SMS permission missing."
            else -> "Location every $min min to $number (first one shortly)."
        }
        return "Lost mode ON. " +
            (if (locked) "Phone locked. " else "Not locked (Uninstall protection is off). ") +
            (if (ringing) "Ringing. " else "Ringing: Android did not allow it. ") +
            (if (screen) "Lost message on screen. " else "Lost message: shown as a notification only (full-screen not allowed). ") +
            "$loc Send \"found <key>\" to stop."
    }

    /** Ends lost mode; returns false if it was not on. */
    fun stop(c: Context): Boolean {
        val was = isActive(c)
        Graph.runtime(c).edit { putBoolean(RuntimeState.LOST_ACTIVE, false); putString(RuntimeState.LOST_MSG, "") }
        RemoteService.stop(c)
        Alarms.cancel(c, Alarms.ACTION_LOST)
        Notifications.cancel(c, Notifications.ID_LOST)
        LostActivity.dismiss(c)
        return was
    }

    /** Alarm tick: re-ring, schedule the next tick, then text the location and battery. */
    suspend fun onLocationAlarm(c: Context) {
        if (!isActive(c)) return
        val s = Graph.settings(c).value
        val rt = Graph.runtime(c)
        RemoteService.start(c, RemoteService.ACTION_RING, 10 * 60)   // keep ringing
        scheduleLocation(c, firstDelayMs = 0)
        val to = rt.string(RuntimeState.LOST_TO).ifBlank { s.guardAlertNumber }
        if (to.isBlank() || !SmsSender.canSendDirect(c)) return
        val sent = rt.int(RuntimeState.LOST_SENT)
        val battery = DeviceStatus.battery(c)?.let { " Battery ${it.level}%${if (it.plugged) " (charging)" else ""}." } ?: ""
        val text = "S-Prime LOST phone #${sent + 1} ${TimeUtil.formatDateTime(System.currentTimeMillis())}: " +
            "${LocationSms.text(c)}.$battery Send \"found <key>\" to stop."
        if (LocationSms.send(c, to, text, "Lost location")) rt.edit { putInt(RuntimeState.LOST_SENT, sent + 1) }
    }

    private fun scheduleLocation(c: Context, firstDelayMs: Long) {
        val min = Graph.settings(c).value.lostLocationMin.coerceIn(5, 120)
        Alarms.set(c, Alarms.ACTION_LOST, System.currentTimeMillis() + (if (firstDelayMs > 0) firstDelayMs else min * 60_000L))
    }

    /** Re-shows the lock-screen message after a reboot or if it was dismissed by the system. */
    fun resume(c: Context) { if (isActive(c)) { showScreen(c); scheduleLocation(c, 60_000) } }

    /** Posts the full-screen notification; false when Android 14+ does not allow full-screen intents. */
    private fun showScreen(c: Context): Boolean {
        val intent = Intent(c, LostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val full = PendingIntent.getActivity(c, 61, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, Notifications.CH_REMOTE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Lost mode active")
            .setContentText(message(c, Graph.settings(c).value))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .build()
        Notifications.post(c, Notifications.ID_LOST, n)
        // Also try to launch directly (works when the app is foreground; otherwise the full-screen intent handles it).
        runCatching { c.startActivity(intent) }
        return Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }
}
