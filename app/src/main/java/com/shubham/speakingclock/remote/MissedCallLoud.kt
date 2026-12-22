package com.shubham.speakingclock.remote

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.CallLog.Calls
import android.telephony.TelephonyManager
import android.util.Log
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Someone calling again and again probably needs you: after the chosen number of missed calls from the
 * same number within the chosen time, a silenced phone is switched to normal ringing at full volume, so
 * the NEXT call is heard. Answering, declining or calling the number back restarts its count.
 */
object MissedCallLoud {
    val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG)

    fun hasPermissions(c: Context) = PERMISSIONS.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private enum class Outcome { NOT_LOGGED_YET, DONE }

    /** Called when a call that rang at [ringAt] ended unanswered. Android writes the call log a moment later. */
    suspend fun onUnansweredCall(c: Context, ringAt: Long) {
        repeat(8) {
            delay(1000)
            if (check(c, ringAt) == Outcome.DONE) return
        }
    }

    private fun check(c: Context, ringAt: Long): Outcome {
        val s = Graph.settings(c).value
        val rt = Graph.runtime(c)
        // Calls that already triggered once are not counted again.
        val since = maxOf(System.currentTimeMillis() - s.missedLoudWindowMin * 60_000L, rt.long(RuntimeState.MISSED_LOUD_AT))
        var number = ""
        var who = ""
        var missed = 0
        c.contentResolver.query(Calls.CONTENT_URI, arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.DATE, Calls.TYPE),
            "${Calls.DATE} > ?", arrayOf(since.toString()), "${Calls.DATE} DESC")?.use { cur ->
            while (cur.moveToNext()) {
                val n = cur.getString(0).orEmpty()
                val type = cur.getInt(3)
                if (number.isEmpty()) {   // newest entry: must be the call that just ended
                    if (cur.getLong(2) < ringAt - 10_000) return Outcome.NOT_LOGGED_YET
                    if (type != Calls.MISSED_TYPE || AppSettings.numberKey(n).isEmpty()) return Outcome.DONE   // declined, or hidden number
                    number = n; who = cur.getString(1).orEmpty().ifBlank { n }
                }
                if (!AppSettings.sameNumber(n, number)) continue
                if (type == Calls.MISSED_TYPE) missed++
                else if (type == Calls.INCOMING_TYPE || type == Calls.OUTGOING_TYPE || type == Calls.REJECTED_TYPE) break
            }
        }
        if (number.isEmpty()) return Outcome.NOT_LOGGED_YET
        if (missed < s.missedLoudCount || !isQuiet(c)) return Outcome.DONE

        rt.edit { putLong(RuntimeState.MISSED_LOUD_AT, System.currentTimeMillis()) }
        val result = CommandExecutor.loud(c)
        Log.i("S-Prime", "Missed-call loud mode: $missed missed calls -> $result")
        Notifications.post(c, Notifications.ID_MISSED_LOUD, Notifications.simple(c, Notifications.CH_ALERTS,
            "$missed missed calls from $who", result, "safety"))
        return Outcome.DONE
    }

    /** Silent, vibrate, Do Not Disturb or ring volume at zero. A phone that already rings is left alone. */
    private fun isQuiet(c: Context): Boolean {
        val am = c.getSystemService(AudioManager::class.java)
        return am.ringerMode != AudioManager.RINGER_MODE_NORMAL || am.getStreamVolume(AudioManager.STREAM_RING) == 0 ||
            c.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }
}

/** Follows ringing → idle without an answer in between. Android sends each state twice, once with the number. */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (!Graph.settings(context).value.missedLoudEnabled || !MissedCallLoud.hasPermissions(context)) return
        val rt = Graph.runtime(context)
        val ringAt = rt.long(RuntimeState.CALL_RING_AT)
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> if (ringAt == 0L) rt.edit { putLong(RuntimeState.CALL_RING_AT, System.currentTimeMillis()) }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> if (ringAt != 0L) rt.edit { putLong(RuntimeState.CALL_RING_AT, 0) }   // answered
            TelephonyManager.EXTRA_STATE_IDLE -> if (ringAt != 0L) {
                rt.edit { putLong(RuntimeState.CALL_RING_AT, 0) }
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try { MissedCallLoud.onUnansweredCall(context.applicationContext, ringAt) }
                    catch (e: Exception) { Log.w("S-Prime", "Missed-call check failed", e) }
                    finally { pending.finish() }
                }
            }
        }
    }
}
