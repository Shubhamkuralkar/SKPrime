package com.shubham.speakingclock.usage

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.speech.SpeechService
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.util.TimeUtil
import java.time.ZonedDateTime

/**
 * Acknowledgement-based break reminder.
 *
 * Usage is counted since the later of (last acknowledgement, start of the current monitoring window).
 * No service runs continuously: a single alarm is scheduled for the earliest moment the limit could be
 * reached (usage cannot grow faster than wall-clock time), and re-checked then.
 */
object UsageMonitor {
    private const val MIN_MS = 60_000L

    data class Status(
        val enabled: Boolean,
        val hasPermission: Boolean,
        val inWindow: Boolean,
        val usedMin: Long,
        val limitMin: Int,
        val reminderActive: Boolean,
        val nextCheckAt: Long,
    )

    fun windowStart(s: AppSettings, now: ZonedDateTime): Long? {
        val minute = now.hour * 60 + now.minute
        if (!TimeUtil.inWindow(minute, s.usageStartMin, s.usageEndMin, endInclusive = false)) return null
        val allDay = s.usageStartMin == s.usageEndMin || (s.usageStartMin == 0 && s.usageEndMin >= 24 * 60)
        val startDay = if (allDay || minute >= s.usageStartMin) now.toLocalDate() else now.toLocalDate().minusDays(1)
        val startMin = if (allDay) 0 else s.usageStartMin
        return startDay.atStartOfDay(now.zone).plusMinutes(startMin.toLong()).toInstant().toEpochMilli()
    }

    private fun nextWindowStart(s: AppSettings, now: ZonedDateTime): Long {
        var t = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(s.usageStartMin.toLong())
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    fun limitMin(context: Context): Int {
        val next = Graph.runtime(context).int(RuntimeState.USAGE_NEXT_LIMIT_MIN, 0)
        return if (next > 0) next else Graph.settings(context).value.usageThresholdMin
    }

    fun status(context: Context): Status {
        val s = Graph.settings(context).value
        val rt = Graph.runtime(context)
        val perm = Perms.usageAccess(context)
        val now = ZonedDateTime.now(TimeUtil.zone())
        val ws = windowStart(s, now)
        val used = if (perm && ws != null) usedSince(context, ws) / MIN_MS else 0
        return Status(s.usageEnabled, perm, ws != null, used, limitMin(context),
            rt.bool(RuntimeState.USAGE_REMINDER_ACTIVE), rt.long(RuntimeState.USAGE_NEXT_CHECK_AT))
    }

    fun todayMillis(context: Context): Long? =
        if (!Perms.usageAccess(context)) null
        else UsageCalculator.activeMillis(context, TimeUtil.startOfToday(), System.currentTimeMillis())

    private fun usedSince(context: Context, windowStart: Long): Long {
        val rt = Graph.runtime(context)
        val now = System.currentTimeMillis()
        var baseline = rt.long(RuntimeState.USAGE_BASELINE)
        if (baseline > now) { // clock moved backwards
            baseline = now
            rt.edit { putLong(RuntimeState.USAGE_BASELINE, now) }
        }
        return UsageCalculator.activeMillis(context, maxOf(baseline, windowStart), now)
    }

    /** Main entry point: evaluates state and schedules the next check. Safe to call any time. */
    fun check(context: Context) {
        val s = Graph.settings(context).value
        val rt = Graph.runtime(context)
        if (!s.usageEnabled) {
            Alarms.cancel(context, Alarms.ACTION_USAGE)
            Notifications.cancel(context, Notifications.ID_USAGE)
            rt.edit { putBoolean(RuntimeState.USAGE_REMINDER_ACTIVE, false); putLong(RuntimeState.USAGE_NEXT_CHECK_AT, 0) }
            return
        }
        if (!Perms.usageAccess(context)) {
            Alarms.cancel(context, Alarms.ACTION_USAGE)
            Notifications.warnPermission(context, "usage", "Usage access is off",
                "Break reminders are paused. Open the app and grant Usage Access.", "usage")
            return
        }
        Notifications.clearPermissionWarning(context, "usage")

        val nowZ = ZonedDateTime.now(TimeUtil.zone())
        val now = nowZ.toInstant().toEpochMilli()
        val ws = windowStart(s, nowZ)
        if (ws == null) {
            // Outside monitoring hours: end any pending reminder and wake up when the window opens.
            Notifications.cancel(context, Notifications.ID_USAGE)
            rt.edit { putBoolean(RuntimeState.USAGE_REMINDER_ACTIVE, false) }
            schedule(context, nextWindowStart(s, nowZ))
            return
        }

        if (rt.bool(RuntimeState.USAGE_REMINDER_ACTIVE)) {
            val due = rt.long(RuntimeState.USAGE_NEXT_CHECK_AT)
            if (now >= due - 30_000) {
                // Repeat only while the user is actually looking at the phone.
                if (context.getSystemService(PowerManager::class.java).isInteractive) fire(context)
                schedule(context, now + s.usageRepeatMin * MIN_MS)
            } else schedule(context, due)
            return
        }

        val limitMs = limitMin(context) * MIN_MS
        val used = usedSince(context, ws)
        if (used >= limitMs) {
            rt.edit { putBoolean(RuntimeState.USAGE_REMINDER_ACTIVE, true) }
            fire(context)
            schedule(context, now + s.usageRepeatMin * MIN_MS)
        } else {
            val wait = (limitMs - used).coerceIn(MIN_MS, 60 * MIN_MS)
            schedule(context, now + wait)
        }
    }

    private fun schedule(context: Context, at: Long) {
        Alarms.set(context, Alarms.ACTION_USAGE, at)
        Graph.runtime(context).edit { putLong(RuntimeState.USAGE_NEXT_CHECK_AT, at) }
    }

    fun message(context: Context): String {
        val s = Graph.settings(context).value
        return s.usageMessage
            .replace("{name}", s.userName)
            .replace("{duration}", TimeUtil.spokenDuration(limitMin(context)))
    }

    private fun fire(context: Context) {
        val s = Graph.settings(context).value
        val text = message(context)
        Graph.runtime(context).edit { putLong(RuntimeState.USAGE_LAST_FIRED_AT, System.currentTimeMillis()) }
        Notifications.ensureUsageChannel(context)
        val open = PendingIntent.getActivity(context, 20,
            Intent(context, ReminderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, Notifications.usageChannelId(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Time for a break")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "OK", ReminderActionReceiver.intent(context, ReminderActionReceiver.ACTION_OK, 0))
            .addAction(0, "Snooze 5 min", ReminderActionReceiver.intent(context, ReminderActionReceiver.ACTION_SNOOZE, 5))
            .addAction(0, "More…", open)
            .build()
        Notifications.post(context, Notifications.ID_USAGE, n)
        if (s.usageVoice) SpeechService.speak(context, text)
    }

    /** User pressed OK. Usage counting restarts now; [nextLimitMin] (if > 0) applies to the next reminder only. */
    fun acknowledge(context: Context, nextLimitMin: Int = 0) {
        val now = System.currentTimeMillis()
        Graph.runtime(context).edit {
            putBoolean(RuntimeState.USAGE_REMINDER_ACTIVE, false)
            putLong(RuntimeState.USAGE_BASELINE, now)
            putInt(RuntimeState.USAGE_NEXT_LIMIT_MIN, nextLimitMin)
        }
        Notifications.cancel(context, Notifications.ID_USAGE)
        check(context)
    }

    fun snooze(context: Context, minutes: Int) {
        val rt = Graph.runtime(context)
        if (!rt.bool(RuntimeState.USAGE_REMINDER_ACTIVE)) return
        Notifications.cancel(context, Notifications.ID_USAGE)
        schedule(context, System.currentTimeMillis() + minutes * MIN_MS)
    }

    /** Settings changed: restart counting from now so the new limit applies cleanly. */
    fun resetAndCheck(context: Context) {
        Graph.runtime(context).edit {
            putLong(RuntimeState.USAGE_BASELINE, System.currentTimeMillis())
            putInt(RuntimeState.USAGE_NEXT_LIMIT_MIN, 0)
            putBoolean(RuntimeState.USAGE_REMINDER_ACTIVE, false)
        }
        Notifications.cancel(context, Notifications.ID_USAGE)
        check(context)
    }

    /** Manual test from the UI: shows the reminder once without changing counters. */
    fun test(context: Context) = fire(context)
}
