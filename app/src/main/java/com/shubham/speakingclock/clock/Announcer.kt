package com.shubham.speakingclock.clock

import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.util.TimeUtil
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object Announcer {

    fun greeting(s: AppSettings, hour: Int): String {
        val template = when (hour) {
            in 4..11 -> s.greetMorning
            in 12..16 -> s.greetAfternoon
            in 17..20 -> s.greetEvening
            else -> s.greetNight
        }
        return template.replace("{name}", s.userName).trim()
    }

    /** e.g. "Good afternoon, Shubham. Time is 2 o'clock." or "Time is 3:30 o'clock." Empty = nothing to say. */
    fun text(s: AppSettings, time: LocalTime): String {
        val h12 = (time.hour % 12).let { if (it == 0) 12 else it }
        val fullHour = time.minute == 0
        val parts = mutableListOf<String>()
        if (fullHour && s.greetingsEnabled) parts += greeting(s, time.hour)
        if (s.timeEnabled) {
            // Written with a colon so TTS reads "3:30" as "three thirty" (a dot would be read as a decimal).
            parts += if (fullHour) "Time is $h12 o'clock."
            else "Time is $h12:${time.minute.toString().padStart(2, '0')} o'clock."
        }
        return parts.filter { it.isNotBlank() }.joinToString(" ")
    }

    /**
     * Next announcement strictly after [now]. Slots are multiples of the interval counted from
     * midnight (so "every 15 minutes" means :00, :15, :30, :45), filtered by active hours and,
     * optionally, by full hours only. Returns null if nothing qualifies within 3 days.
     */
    fun nextSlot(s: AppSettings, now: ZonedDateTime): ZonedDateTime? {
        val interval = s.clockIntervalMin.coerceIn(1, 24 * 60)
        for (dayOffset in 0..2) {
            val date: LocalDate = now.toLocalDate().plusDays(dayOffset.toLong())
            var minute = 0
            while (minute < 24 * 60) {
                val candidate = date.atStartOfDay(now.zone).plusMinutes(minute.toLong())
                if (candidate.isAfter(now) && qualifies(s, minute)) return candidate
                minute += interval
            }
        }
        return null
    }

    private fun qualifies(s: AppSettings, minuteOfDay: Int): Boolean {
        if (s.fullHoursOnly && minuteOfDay % 60 != 0) return false
        if (!s.greetingsEnabled && !s.timeEnabled) return false
        if (!s.timeEnabled && minuteOfDay % 60 != 0) return false // greeting-only happens on full hours
        return TimeUtil.inWindow(minuteOfDay, s.clockStartMin, s.clockEndMin, endInclusive = true)
    }
}
