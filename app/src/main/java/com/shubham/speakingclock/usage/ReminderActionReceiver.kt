package com.shubham.speakingclock.usage

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_OK -> UsageMonitor.acknowledge(context)
            ACTION_SNOOZE -> UsageMonitor.snooze(context, intent.getIntExtra(EXTRA_MIN, 5))
        }
    }

    companion object {
        const val ACTION_OK = "com.shubham.speakingclock.REMINDER_OK"
        const val ACTION_SNOOZE = "com.shubham.speakingclock.REMINDER_SNOOZE"
        private const val EXTRA_MIN = "min"

        fun intent(context: Context, action: String, minutes: Int): PendingIntent =
            PendingIntent.getBroadcast(context, action.hashCode() + minutes,
                Intent(context, ReminderActionReceiver::class.java).setAction(action).putExtra(EXTRA_MIN, minutes),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
