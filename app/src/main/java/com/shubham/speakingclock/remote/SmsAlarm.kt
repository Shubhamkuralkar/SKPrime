package com.shubham.speakingclock.remote

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Alarms

/**
 * The one alarm the SMS "alarm" command can set. It rings through [RemoteService] (alarm volume,
 * Stop button in the notification, or the "stop" command) and survives reboots. A new alarm
 * replaces the previous one.
 */
object SmsAlarm {
    const val RING_SEC = 5 * 60

    fun set(c: Context, at: Long) {
        Graph.runtime(c).edit { putLong(RuntimeState.SMS_ALARM_AT, at) }
        Alarms.set(c, Alarms.ACTION_SMS_ALARM, at)
    }

    /** Returns the cancelled alarm's time, or 0 if none was set. */
    fun cancel(c: Context): Long {
        val at = Graph.runtime(c).long(RuntimeState.SMS_ALARM_AT)
        Graph.runtime(c).edit { putLong(RuntimeState.SMS_ALARM_AT, 0L) }
        Alarms.cancel(c, Alarms.ACTION_SMS_ALARM)
        return if (at > System.currentTimeMillis()) at else 0L
    }

    fun onAlarm(c: Context) {
        if (Graph.runtime(c).long(RuntimeState.SMS_ALARM_AT) == 0L) return   // cancelled meanwhile
        Graph.runtime(c).edit { putLong(RuntimeState.SMS_ALARM_AT, 0L) }
        RemoteService.start(c, RemoteService.ACTION_ALARM, RING_SEC)
    }

    /** After reboot / time change: re-arm a future alarm, drop a missed one. */
    fun reschedule(c: Context) {
        val at = Graph.runtime(c).long(RuntimeState.SMS_ALARM_AT)
        if (at == 0L) return
        if (at > System.currentTimeMillis()) Alarms.set(c, Alarms.ACTION_SMS_ALARM, at)
        else Graph.runtime(c).edit { putLong(RuntimeState.SMS_ALARM_AT, 0L) }
    }
}
