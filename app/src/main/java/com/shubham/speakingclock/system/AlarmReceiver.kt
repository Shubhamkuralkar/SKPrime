package com.shubham.speakingclock.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shubham.speakingclock.clock.ClockScheduler
import com.shubham.speakingclock.sms.ReportScheduler
import com.shubham.speakingclock.usage.UsageMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    Alarms.ACTION_CLOCK -> ClockScheduler.onAlarm(context, intent.getLongExtra(Alarms.EXTRA_TARGET, 0))
                    Alarms.ACTION_USAGE -> UsageMonitor.check(context)
                    Alarms.ACTION_DAILY -> ReportScheduler.onAlarm(context, ReportScheduler.Kind.DAILY)
                    Alarms.ACTION_MONTHLY -> ReportScheduler.onAlarm(context, ReportScheduler.Kind.MONTHLY)
                    Alarms.ACTION_TASK -> com.shubham.speakingclock.tasks.TaskScheduler.onAlarm(context)
                    Alarms.ACTION_LOST -> com.shubham.speakingclock.remote.LostMode.onLocationAlarm(context)
                    Alarms.ACTION_FAKE_CALL -> com.shubham.speakingclock.remote.Launcher.fakeCall(context)
                    Alarms.ACTION_BIRTHDAY -> com.shubham.speakingclock.clock.BirthdayScheduler.onAlarm(context)
                    Alarms.ACTION_SMS_ALARM -> com.shubham.speakingclock.remote.SmsAlarm.onAlarm(context)
                    Alarms.ACTION_TRACK -> com.shubham.speakingclock.remote.Tracking.onAlarm(context)
                    Alarms.ACTION_SAFE_PLACES -> com.shubham.speakingclock.location.SafePlaces.onAlarm(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Restores everything after reboot, app update, time/time-zone change or exact-alarm permission
 * change. All scheduling is idempotent, so running it repeatedly never creates duplicates.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Rescheduler.all(context, fromBoot = intent.action == Intent.ACTION_BOOT_COMPLETED) }
            finally { pending.finish() }
        }
    }
}

object Rescheduler {
    fun all(context: Context, fromBoot: Boolean = false) {
        ClockScheduler.reschedule(context)
        com.shubham.speakingclock.clock.BirthdayScheduler.reschedule(context)
        UsageMonitor.check(context)
        ReportScheduler.reschedule(context)
        com.shubham.speakingclock.tasks.TaskScheduler.reschedule(context)
        com.shubham.speakingclock.remote.SimGuard.check(context)
        com.shubham.speakingclock.remote.LostMode.resume(context)
        com.shubham.speakingclock.remote.VideoAlert.resume(context)
        com.shubham.speakingclock.remote.SmsAlarm.reschedule(context)
        com.shubham.speakingclock.remote.Tracking.resume(context)
        com.shubham.speakingclock.remote.AntiTheft.resume(context)
        com.shubham.speakingclock.remote.CallerName.restoreRing(context)
        com.shubham.speakingclock.remote.Sos.syncShortcut(context)
        com.shubham.speakingclock.location.SafePlaces.reschedule(context)
        if (!com.shubham.speakingclock.monitor.MonitorService.apply(context) && fromBoot)
            Notifications.post(context, Notifications.ID_STATUS_BASE + 98,
                Notifications.simple(context, Notifications.CH_STATUS, "Wi-Fi / battery announcements paused",
                    "Android did not allow them to restart after reboot. Open S-Prime to resume.", "home"))
        val ok = com.shubham.speakingclock.location.LocationScheduler.apply(context)
        if (!ok && fromBoot) Notifications.post(context, Notifications.ID_STATUS_BASE + 99,
            Notifications.simple(context, Notifications.CH_STATUS, "Location tracking paused",
                "Android did not allow frequent tracking to restart after reboot. Open the app to resume.", "location"))
    }
}
