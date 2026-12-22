package com.shubham.speakingclock.sms

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.util.TimeUtil
import java.time.LocalDate
import java.time.LocalTime

object ReportBuilder {
    /** Max lines in a daily SMS; extra points are thinned to the first fix of each hour. */
    private const val MAX_DAILY_LINES = 24

    /** A report sent before 6 AM covers the previous day (otherwise it would be nearly empty). */
    fun dailyReportDate(sendTime: LocalTime, today: LocalDate): LocalDate =
        if (sendTime.isBefore(LocalTime.of(6, 0))) today.minusDays(1) else today

    suspend fun daily(context: Context, date: LocalDate): String {
        val s = Graph.settings(context).value
        val dao = Graph.db(context).locations()
        val from = TimeUtil.startOfDay(date)
        val to = TimeUtil.startOfDay(date.plusDays(1))
        val all = dao.between(from, to)
        val shown = if (all.size <= MAX_DAILY_LINES) all
            else all.groupBy { TimeUtil.zdt(it.timeMillis).hour }.values.map { it.first() }
        val last = all.lastOrNull() ?: dao.last()?.takeIf { it.timeMillis < to }

        return buildString {
            appendLine(fill(s.dailyHeader, s.userName, date))
            appendLine("Date: ${TimeUtil.DATE.format(date)}")
            appendLine()
            if (all.isEmpty()) appendLine("No locations were recorded on this date.")
            else {
                appendLine("Recorded locations:")
                shown.forEach { appendLine("${it.time} – ${it.mapsLink}") }
                if (shown.size < all.size) appendLine("(${all.size} fixes recorded; first fix of each hour shown)")
            }
            appendLine()
            append("Last recorded location: ")
            appendLine(last?.let { "${it.mapsLink} (${it.date} ${it.time})" } ?: "none")
            if (s.reportNote.isNotBlank()) { appendLine(); appendLine(s.reportNote.trim()) }
        }.trim()
    }

    /** Date-wise summary covering the month that ends on [endDate] (inclusive). */
    suspend fun monthly(context: Context, endDate: LocalDate): String {
        val s = Graph.settings(context).value
        val dao = Graph.db(context).locations()
        val startDate = endDate.minusMonths(1).plusDays(1)
        val all = dao.between(TimeUtil.startOfDay(startDate), TimeUtil.startOfDay(endDate.plusDays(1)))
        val byDay: Map<LocalDate, List<LocationRecord>> = all.groupBy { TimeUtil.zdt(it.timeMillis).toLocalDate() }
        var missing = 0
        return buildString {
            appendLine(fill(s.monthlyHeader, s.userName, endDate))
            appendLine("Period: ${TimeUtil.DATE.format(startDate)} to ${TimeUtil.DATE.format(endDate)}")
            appendLine()
            var d = startDate
            while (!d.isAfter(endDate)) {
                val recs = byDay[d]
                if (recs.isNullOrEmpty()) missing++
                else {
                    val l = recs.last()
                    appendLine("${TimeUtil.DAY_MONTH.format(d)}: ${recs.size} fixes, last ${l.time} ${l.mapsLink}")
                }
                d = d.plusDays(1)
            }
            if (all.isEmpty()) appendLine("No locations were recorded in this period.")
            else if (missing > 0) appendLine("No data on $missing day(s).")
            if (s.reportNote.isNotBlank()) { appendLine(); appendLine(s.reportNote.trim()) }
        }.trim()
    }

    fun testMessage(context: Context): String {
        val s = Graph.settings(context).value
        return "Test message from ${s.userName}'s S-Prime app. " +
            "You are configured to receive location reports. Sent ${TimeUtil.formatDateTime(System.currentTimeMillis())}."
    }

    private fun fill(template: String, name: String, date: LocalDate) = template
        .replace("{name}", name)
        .replace("{date}", TimeUtil.DATE.format(date))
        .replace("{month}", date.month.name.lowercase().replaceFirstChar { it.uppercase() } + " " + date.year)
}
