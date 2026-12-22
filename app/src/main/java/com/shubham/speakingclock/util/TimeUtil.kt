package com.shubham.speakingclock.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeUtil {
    val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US)
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)
    val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a", Locale.US)
    val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM", Locale.US)

    fun zone(): ZoneId = ZoneId.systemDefault()
    fun zdt(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(zone())
    fun formatDate(millis: Long): String = DATE.format(zdt(millis))
    fun formatTime(millis: Long): String = TIME.format(zdt(millis))
    fun formatDateTime(millis: Long): String = DATE_TIME.format(zdt(millis))

    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(zone()).toInstant().toEpochMilli()
    fun startOfToday(): Long = startOfDay(LocalDate.now(zone()))

    /** "6:00 AM" style label for minutes from midnight. */
    fun minutesLabel(min: Int): String {
        if (min >= 24 * 60) return "12:00 AM (midnight)"
        return TIME.format(LocalTime.of(min / 60, min % 60)).trimStart('0')
    }

    fun durationLabel(totalMin: Long): String {
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> if (h == 1L) "1 hour" else "$h hours"
            else -> "$h h $m min"
        }
    }

    /** Spoken form, e.g. "1 hour", "2 hours", "1 hour 30 minutes", "45 minutes". */
    fun spokenDuration(totalMin: Int): String {
        val h = totalMin / 60
        val m = totalMin % 60
        val hs = if (h == 1) "1 hour" else "$h hours"
        val ms = if (m == 1) "1 minute" else "$m minutes"
        return when {
            h == 0 -> ms
            m == 0 -> hs
            else -> "$hs $ms"
        }
    }

    /**
     * Whether [minuteOfDay] lies inside the window [start, end]. Windows may wrap past midnight
     * (e.g. 22:00–06:00). start == end means "all day". [endInclusive] controls the boundary.
     */
    fun inWindow(minuteOfDay: Int, start: Int, end: Int, endInclusive: Boolean = true): Boolean {
        if (start == end || (start == 0 && end >= 24 * 60)) return true
        val e = end.coerceAtMost(24 * 60)
        return if (start < e) {
            minuteOfDay >= start && (if (endInclusive) minuteOfDay <= e else minuteOfDay < e)
        } else {
            minuteOfDay >= start || (if (endInclusive) minuteOfDay <= e else minuteOfDay < e)
        }
    }
}
