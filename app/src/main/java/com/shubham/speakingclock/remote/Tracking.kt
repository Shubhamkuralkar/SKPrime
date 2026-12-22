package com.shubham.speakingclock.remote

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil

/**
 * Live tracking: texts the phone's location to one number every few minutes until it is stopped
 * or the session time runs out. Started by the SMS "track" command (to the sender) or from the
 * Security screen (to the tracking/trusted number). A notification shows while it is on.
 */
object Tracking {
    data class State(val until: Long, val intervalMin: Int, val to: String, val sent: Int)

    private const val NOTIFICATION_ID = Notifications.ID_REMOTE_EVENT + 43

    fun state(c: Context): State? {
        val rt = Graph.runtime(c)
        val until = rt.long(RuntimeState.TRACK_UNTIL)
        if (until <= System.currentTimeMillis()) return null
        return State(until, rt.int(RuntimeState.TRACK_INTERVAL, 15), rt.string(RuntimeState.TRACK_TO), rt.int(RuntimeState.TRACK_SENT))
    }

    /** Starts (or restarts) tracking. Returns a problem description, or null when it started. */
    fun start(c: Context, intervalMin: Int, hours: Int, to: String): String? {
        val number = SmsSender.normalize(to)
        if (number.count { it.isDigit() } < 3) return "no number to send the location to"
        if (!SmsSender.canSendDirect(c)) return "Send SMS permission is missing"
        LocationRecorder.precheck(c, fromBackground = true)?.let { return it }
        val interval = intervalMin.coerceIn(5, 120)
        val until = System.currentTimeMillis() + hours.coerceIn(1, 24) * 3_600_000L
        Graph.runtime(c).edit {
            putLong(RuntimeState.TRACK_UNTIL, until); putInt(RuntimeState.TRACK_INTERVAL, interval)
            putString(RuntimeState.TRACK_TO, number); putInt(RuntimeState.TRACK_SENT, 0)
        }
        Alarms.set(c, Alarms.ACTION_TRACK, System.currentTimeMillis() + 5_000)   // first location right away
        Notifications.post(c, NOTIFICATION_ID, Notifications.simple(c, Notifications.CH_REMOTE, "Live tracking is on",
            "Location is texted to $number every $interval min until ${TimeUtil.formatDateTime(until)}.", "security"))
        return null
    }

    /** Stops tracking; returns false if it was not running. */
    fun stop(c: Context): Boolean {
        val was = state(c) != null
        clear(c)
        return was
    }

    private fun clear(c: Context) {
        Graph.runtime(c).edit { putLong(RuntimeState.TRACK_UNTIL, 0L) }
        Alarms.cancel(c, Alarms.ACTION_TRACK)
        Notifications.cancel(c, NOTIFICATION_ID)
    }

    suspend fun onAlarm(c: Context) {
        val rt = Graph.runtime(c)
        val until = rt.long(RuntimeState.TRACK_UNTIL)
        if (until == 0L) return
        val to = rt.string(RuntimeState.TRACK_TO)
        val sent = rt.int(RuntimeState.TRACK_SENT)
        if (System.currentTimeMillis() >= until) {
            clear(c)
            LocationSms.send(c, to, "S-Prime: live tracking ended after $sent location update(s).", "Tracking")
            return
        }
        val interval = rt.int(RuntimeState.TRACK_INTERVAL, 15)
        Alarms.set(c, Alarms.ACTION_TRACK, System.currentTimeMillis() + interval * 60_000L)   // next tick first
        val text = "S-Prime track #${sent + 1} ${TimeUtil.formatDateTime(System.currentTimeMillis())}: ${LocationSms.text(c)}" +
            " (every $interval min; send \"track off <key>\" to stop)"
        if (LocationSms.send(c, to, text, "Tracking")) rt.edit { putInt(RuntimeState.TRACK_SENT, sent + 1) }
    }

    /** After reboot / time change: continue a running session, drop an expired one. */
    fun resume(c: Context) {
        if (state(c) != null) Alarms.set(c, Alarms.ACTION_TRACK, System.currentTimeMillis() + 60_000)
        else if (Graph.runtime(c).long(RuntimeState.TRACK_UNTIL) != 0L) clear(c)
    }
}
