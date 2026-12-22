package com.shubham.speakingclock.sms

import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object ReportScheduler {
    enum class Kind { DAILY, MONTHLY }

    fun nextDaily(s: AppSettings, now: ZonedDateTime): ZonedDateTime {
        var t = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(s.dailyTimeMin.toLong())
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t
    }

    fun nextMonthly(s: AppSettings, now: ZonedDateTime): ZonedDateTime {
        var month = now.toLocalDate().withDayOfMonth(1)
        repeat(3) {
            val day = s.monthlyDay.coerceAtMost(month.lengthOfMonth())
            val t = month.withDayOfMonth(day).atStartOfDay(now.zone).plusMinutes(s.monthlyTimeMin.toLong())
            if (t.isAfter(now)) return t
            month = month.plusMonths(1)
        }
        return now.plusMonths(1)
    }

    fun reschedule(context: Context) {
        val s = Graph.settings(context).value
        val now = ZonedDateTime.now(TimeUtil.zone())
        if (s.dailyEnabled) {
            // Catch up on today's report if it was missed (e.g. phone was off) within the last 6 hours.
            val todaySlot = now.toLocalDate().atStartOfDay(now.zone).plusMinutes(s.dailyTimeMin.toLong())
            val missed = !todaySlot.isAfter(now) && todaySlot.isAfter(now.minusHours(6)) &&
                Graph.runtime(context).string(RuntimeState.DAILY_LAST_AT) != now.toLocalDate().toString()
            val at = if (missed) now.plusMinutes(1) else nextDaily(s, now)
            Alarms.set(context, Alarms.ACTION_DAILY, at.toInstant().toEpochMilli())
        } else Alarms.cancel(context, Alarms.ACTION_DAILY)
        if (s.monthlyEnabled) Alarms.set(context, Alarms.ACTION_MONTHLY, nextMonthly(s, now).toInstant().toEpochMilli())
        else Alarms.cancel(context, Alarms.ACTION_MONTHLY)
    }

    /** Alarm entry point. De-duplicates by calendar date so a report is never sent twice for the same day. */
    suspend fun onAlarm(context: Context, kind: Kind) {
        val rt = Graph.runtime(context)
        val today = LocalDate.now(TimeUtil.zone())
        val (lastKey, statusKey) = if (kind == Kind.DAILY)
            RuntimeState.DAILY_LAST_AT to RuntimeState.DAILY_LAST_STATUS
        else RuntimeState.MONTHLY_LAST_AT to RuntimeState.MONTHLY_LAST_STATUS
        if (rt.string(lastKey) != today.toString()) {
            val status = send(context, kind, automatic = true)
            // Only mark the day done when something actually happened; a skip (no consent / no recipients)
            // leaves it un-marked so the catch-up can retry once the user fixes the configuration.
            rt.edit {
                putString(statusKey, status)
                if (!status.contains("skipped")) putString(lastKey, today.toString())
            }
        }
        reschedule(context)
    }

    /**
     * Builds and delivers a report. Automatic sends require explicit consent and enabled recipients.
     * Direct mode sends via SMS and always posts a visible "sent" notification; otherwise the user
     * gets a notification that opens their SMS app pre-filled for approval.
     */
    suspend fun send(context: Context, kind: Kind, automatic: Boolean): String {
        val s = Graph.settings(context).value
        val stamp = TimeUtil.formatDateTime(System.currentTimeMillis())
        if (automatic && !s.smsConsent) return "$stamp: skipped – SMS consent not given"
        val recipients = Graph.db(context).recipients().enabled()
        if (recipients.isEmpty()) return "$stamp: skipped – no enabled recipients"
        val today = LocalDate.now(TimeUtil.zone())
        val text = if (kind == Kind.DAILY)
            ReportBuilder.daily(context, ReportBuilder.dailyReportDate(LocalTime.now(TimeUtil.zone()), today))
        else ReportBuilder.monthly(context, today)
        val label = if (kind == Kind.DAILY) "Daily report" else "Monthly report"
        val nid = if (kind == Kind.DAILY) Notifications.ID_REPORT_DAILY else Notifications.ID_REPORT_MONTHLY

        if (s.smsDirect && SmsSender.canSendDirect(context)) {
            val n = SmsSender.sendDirect(context, recipients, text, label)
            Notifications.post(context, nid, Notifications.simple(context, Notifications.CH_REPORTS,
                "$label sent", "$label sent by SMS to $n recipient(s): " + recipients.joinToString { it.name.ifBlank { it.phone } }, "sms"))
            return "$stamp: sent to $n recipient(s)"
        }
        val compose = SmsSender.composeIntent(recipients.map { it.phone }, text)
        val pi = PendingIntent.getActivity(context, nid, compose, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reason = if (s.smsDirect) " (direct SMS unavailable – permission or SIM missing)" else ""
        Notifications.post(context, nid, NotificationCompat.Builder(context, Notifications.CH_REPORTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$label ready")
            .setContentText("Tap to review and send to ${recipients.size} recipient(s)$reason")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build())
        return "$stamp: ready for approval$reason"
    }
}
