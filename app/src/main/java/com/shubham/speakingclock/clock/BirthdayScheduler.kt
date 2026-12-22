package com.shubham.speakingclock.clock

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.speech.SpeechService
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import java.time.LocalDate
import java.time.Period
import java.time.ZonedDateTime

/**
 * Daily birthday check. One alarm fires at the chosen time each day; if the date matches the user's
 * date of birth it speaks and notifies a greeting — once per year (guarded by the last-greeted year).
 */
object BirthdayScheduler {

    fun reschedule(context: Context) {
        val s = Graph.settings(context).value
        if (!s.birthdayEnabled || s.dobMillis <= 0L) { Alarms.cancel(context, Alarms.ACTION_BIRTHDAY); return }
        Alarms.set(context, Alarms.ACTION_BIRTHDAY, nextCheck(s.birthdayTimeMin))
    }

    fun onAlarm(context: Context) {
        val s = Graph.settings(context).value
        val rt = Graph.runtime(context)
        if (s.birthdayEnabled && s.dobMillis > 0L && isBirthdayToday(s.dobMillis)) {
            val year = LocalDate.now(TimeUtil.zone()).year
            if (rt.int(RuntimeState.BIRTHDAY_LAST_YEAR, 0) != year) {
                rt.edit { putInt(RuntimeState.BIRTHDAY_LAST_YEAR, year) }
                greet(context, s)
            }
        }
        reschedule(context)
    }

    fun text(s: AppSettings): String {
        val age = ageOn(s.dobMillis, LocalDate.now(TimeUtil.zone()))
        return s.birthdayMessage.replace("{name}", s.userName)
            .replace("{age}", age?.toString() ?: "").replace("  ", " ").trim()
    }

    private fun greet(context: Context, s: AppSettings) {
        val text = text(s)
        Notifications.post(context, Notifications.ID_BIRTHDAY,
            Notifications.simple(context, Notifications.CH_TASKS, "🎂 Happy Birthday!", text, "home"))
        if (s.birthdayVoice) SpeechService.speak(context, text)
    }

    private fun nextCheck(minuteOfDay: Int): Long {
        val now = ZonedDateTime.now(TimeUtil.zone())
        var at = now.toLocalDate().atStartOfDay(TimeUtil.zone()).plusMinutes(minuteOfDay.toLong())
        if (!at.isAfter(now)) at = at.plusDays(1)
        return at.toInstant().toEpochMilli()
    }

    private fun isBirthdayToday(dobMillis: Long): Boolean {
        val dob = TimeUtil.zdt(dobMillis).toLocalDate()
        val today = LocalDate.now(TimeUtil.zone())
        if (dob.monthValue == today.monthValue && dob.dayOfMonth == today.dayOfMonth) return true
        // Feb 29 birthday in a non-leap year → greet on Mar 1.
        return dob.monthValue == 2 && dob.dayOfMonth == 29 && today.monthValue == 3 && today.dayOfMonth == 1 && !today.isLeapYear
    }

    fun ageOn(dobMillis: Long, date: LocalDate): Int? {
        if (dobMillis <= 0L) return null
        val dob = TimeUtil.zdt(dobMillis).toLocalDate()
        if (dob.isAfter(date)) return null
        return Period.between(dob, date).years
    }
}
