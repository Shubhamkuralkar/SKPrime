package com.shubham.speakingclock.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager

/**
 * Computes active phone usage from UsageStatsManager events.
 *
 * Active = at least one activity in the foreground AND the screen interactive. Foreground periods of
 * all apps are merged into a single timeline (a union), so split-screen or overlapping events are
 * never counted twice. Screen-off time is never counted.
 */
object UsageCalculator {
    private const val LOOKBACK_MS = 6 * 60 * 60_000L

    /** Active foreground milliseconds within [from, to). */
    fun activeMillis(context: Context, from: Long, to: Long): Long {
        if (to <= from) return 0
        val usm = context.getSystemService(UsageStatsManager::class.java)
        // Look back so that an app already in the foreground at `from` is detected.
        val events = usm.queryEvents(from - LOOKBACK_MS, to) ?: return 0
        val foreground = HashSet<String>()
        var screenOn = true
        var lastT = from - LOOKBACK_MS
        var total = 0L
        val e = UsageEvents.Event()

        fun accumulate(until: Long) {
            if (foreground.isNotEmpty() && screenOn) {
                val a = maxOf(lastT, from)
                val b = minOf(until, to)
                if (b > a) total += b - a
            }
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val t = e.timeStamp
            accumulate(t)
            lastT = maxOf(lastT, t)
            val key = e.packageName + "/" + (e.className ?: "")
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> foreground.add(key)
                UsageEvents.Event.ACTIVITY_PAUSED -> foreground.remove(key)
                ACTIVITY_STOPPED -> foreground.remove(key)
                SCREEN_INTERACTIVE -> screenOn = true
                SCREEN_NON_INTERACTIVE, DEVICE_SHUTDOWN, DEVICE_STARTUP -> {
                    screenOn = e.eventType != SCREEN_NON_INTERACTIVE && e.eventType != DEVICE_SHUTDOWN
                    foreground.clear()
                }
            }
        }
        // Trailing open session only counts if the screen is really on right now.
        val interactiveNow = context.getSystemService(PowerManager::class.java).isInteractive
        if (to >= System.currentTimeMillis() - 1_000 && !interactiveNow) return total
        accumulate(to)
        return total
    }

    // Constants that are only defined on newer API levels; values are stable framework constants.
    private const val ACTIVITY_STOPPED = 23
    private const val SCREEN_INTERACTIVE = 15
    private const val SCREEN_NON_INTERACTIVE = 16
    private const val DEVICE_SHUTDOWN = 26
    private const val DEVICE_STARTUP = 27
}
