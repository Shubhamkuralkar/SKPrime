package com.shubham.speakingclock.tasks

import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.TaskItem
import com.shubham.speakingclock.speech.SpeechService
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.runBlocking

/**
 * Task reminders use one exact alarm for the earliest pending task (fixed request code, so it is
 * replaced, never duplicated). Each task is marked "announced" when its reminder is given, so it
 * is spoken at most once — also across reboots and app updates.
 */
object TaskScheduler {
    private const val LATE_MS = 3 * 60_000L

    fun text(s: AppSettings, title: String): String =
        s.taskMessage.replace("{name}", s.userName).replace("{task}", title.trim()).trim()

    /** Called from background threads only (alarm receiver, rescheduler, ViewModel IO). */
    fun reschedule(context: Context) = runBlocking {
        val next = Graph.db(context).tasks().nextPending()
        if (next == null) Alarms.cancel(context, Alarms.ACTION_TASK)
        // A reminder missed while the phone was off fires right away (as a "missed" notification).
        else Alarms.set(context, Alarms.ACTION_TASK, maxOf(next.dueMillis, System.currentTimeMillis() + 1_000))
    }

    fun onAlarm(context: Context) {
        runBlocking {
            val dao = Graph.db(context).tasks()
            val now = System.currentTimeMillis()
            val s = Graph.settings(context).value
            for (t in dao.dueBy(now + 30_000)) {
                dao.markAnnounced(t.id)
                remind(context, s, t, late = now - t.dueMillis > LATE_MS)
            }
        }
        reschedule(context)
    }

    private fun remind(context: Context, s: AppSettings, t: TaskItem, late: Boolean) {
        val spoken = text(s, t.title)
        val body = buildString {
            append(if (late) "Missed reminder (due ${TimeUtil.formatDateTime(t.dueMillis)}): " else "")
            append(t.title)
            if (t.note.isNotBlank()) append("\n").append(t.note)
        }
        Notifications.post(context, Notifications.ID_TASK_BASE + (t.id % 1000).toInt(),
            Notifications.simple(context, Notifications.CH_TASKS, if (late) "Missed task reminder" else "Task reminder", body, "tasks"))
        // Speak only when on time; a reminder hours late (phone was off) is shown, not spoken.
        if (!late && s.taskVoice) SpeechService.speak(context, spoken)
    }
}
