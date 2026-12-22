package com.shubham.speakingclock.clock

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.speech.SpeechService
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.util.TimeUtil
import java.time.ZonedDateTime
import kotlin.math.abs

object ClockScheduler {

    /** (Re)schedules the single next announcement, or cancels it when disabled. */
    fun reschedule(context: Context) {
        val s = Graph.settings(context).value
        val rt = Graph.runtime(context)
        val next = if (s.clockEnabled) Announcer.nextSlot(s, ZonedDateTime.now(TimeUtil.zone())) else null
        if (next == null) {
            Alarms.cancel(context, Alarms.ACTION_CLOCK)
            rt.edit { putLong(RuntimeState.NEXT_ANNOUNCE_AT, 0L) }
            return
        }
        val at = next.toInstant().toEpochMilli()
        val exact = Alarms.set(context, Alarms.ACTION_CLOCK, at)
        rt.edit {
            putLong(RuntimeState.NEXT_ANNOUNCE_AT, at)
            putBoolean(RuntimeState.CLOCK_EXACT_OK, exact)
        }
    }

    /** Called by the alarm. Skips stale alarms (e.g. after the user moved the clock). */
    fun onAlarm(context: Context, target: Long) {
        val s = Graph.settings(context).value
        val now = System.currentTimeMillis()
        if (s.clockEnabled && abs(now - target) <= STALE_MS) {
            val slot = TimeUtil.zdt(target).toLocalTime()
            val text = Announcer.text(s, slot)
            if (text.isNotBlank()) SpeechService.speak(context, text)
        }
        reschedule(context)
    }

    fun speakNow(context: Context) {
        val s = Graph.settings(context).value
        val now = ZonedDateTime.now(TimeUtil.zone()).toLocalTime()
        val text = Announcer.text(s.copy(timeEnabled = true), now.withSecond(0).withNano(0))
        SpeechService.speak(context, text)
    }

    private const val STALE_MS = 3 * 60_000L
}
