package com.shubham.speakingclock.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Thin wrapper over AlarmManager. Each alarm kind uses a fixed request code with
 * FLAG_UPDATE_CURRENT, so re-scheduling replaces the previous alarm instead of duplicating it.
 */
object Alarms {
    const val ACTION_CLOCK = "com.shubham.speakingclock.CLOCK"
    const val ACTION_USAGE = "com.shubham.speakingclock.USAGE_CHECK"
    const val ACTION_DAILY = "com.shubham.speakingclock.DAILY_REPORT"
    const val ACTION_MONTHLY = "com.shubham.speakingclock.MONTHLY_REPORT"
    const val ACTION_TASK = "com.shubham.speakingclock.TASK_REMINDER"
    const val ACTION_LOST = "com.shubham.speakingclock.LOST_REPORT"
    const val ACTION_FAKE_CALL = "com.shubham.speakingclock.FAKE_CALL"
    const val ACTION_BIRTHDAY = "com.shubham.speakingclock.BIRTHDAY"
    const val ACTION_SMS_ALARM = "com.shubham.speakingclock.SMS_ALARM"
    const val ACTION_TRACK = "com.shubham.speakingclock.TRACK"
    const val ACTION_SAFE_PLACES = "com.shubham.speakingclock.SAFE_PLACES"
    const val EXTRA_TARGET = "target"

    private fun requestCode(action: String) = when (action) {
        ACTION_CLOCK -> 1; ACTION_USAGE -> 2; ACTION_DAILY -> 3; ACTION_TASK -> 5
        ACTION_LOST -> 6; ACTION_FAKE_CALL -> 7; ACTION_BIRTHDAY -> 8; ACTION_SMS_ALARM -> 9; ACTION_TRACK -> 10; ACTION_SAFE_PLACES -> 11; else -> 4
    }

    private fun pending(context: Context, action: String, target: Long, create: Boolean): PendingIntent? {
        val i = Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_TARGET, target)
        val flags = PendingIntent.FLAG_IMMUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, requestCode(action), i, flags)
    }

    /** Returns true if an exact alarm was set, false if it fell back to an inexact one. */
    fun set(context: Context, action: String, triggerAt: Long): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, action, triggerAt, true)!!
        return if (Perms.exactAlarms(context)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi); true
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi); false
            }
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi); false
        }
    }

    fun cancel(context: Context, action: String) {
        val pi = pending(context, action, 0, false) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }
}
