package com.shubham.speakingclock.monitor

/**
 * Pure decision logic for battery announcements, so duplicates are impossible by construction:
 * every event has a "done" flag that is only reset by a real state change (charger connected,
 * temperature back to normal), and the flags are persisted across service restarts.
 */
object BatteryRules {
    const val HOT_C = 45f
    private const val COOL_C = 42f

    enum class Kind { LOW, CHARGING, P50, P80, FULL, HOT }

    data class Flags(
        val known: Boolean = false,
        val plugged: Boolean = false,
        val lowDone: Boolean = false,
        /** Level at the last low-battery warning (for "repeat on every further drop"). */
        val lowLevel: Int = 101,
        val done50: Boolean = false,
        val done80: Boolean = false,
        val fullDone: Boolean = false,
        val tempDone: Boolean = false,
    )

    fun evaluate(prev: Flags, cur: DeviceStatus.Battery, threshold: Int, oncePerCycle: Boolean): Pair<Flags, List<Kind>> {
        val events = mutableListOf<Kind>()
        var f = prev
        when {
            // First reading ever (or after a reset): take it as the baseline, announce no transitions.
            !f.known -> f = Flags(known = true, plugged = cur.plugged,
                done50 = cur.level >= 50, done80 = cur.level >= 80, fullDone = cur.full)
            // Charger connected: a new charge cycle starts and the low-battery warning is re-armed.
            cur.plugged && !f.plugged -> {
                events += Kind.CHARGING
                f = f.copy(plugged = true, lowDone = false, lowLevel = 101,
                    done50 = cur.level >= 50, done80 = cur.level >= 80, fullDone = cur.full)
            }
            !cur.plugged && f.plugged -> f = f.copy(plugged = false)
        }

        if (cur.plugged) {
            if (!f.done50 && cur.level >= 50) { events += Kind.P50; f = f.copy(done50 = true) }
            if (!f.done80 && cur.level >= 80) { events += Kind.P80; f = f.copy(done80 = true) }
            if (!f.fullDone && cur.full) { events += Kind.FULL; f = f.copy(fullDone = true) }
        } else if (cur.level < threshold) {
            if (!f.lowDone) {
                events += Kind.LOW; f = f.copy(lowDone = true, lowLevel = cur.level)
            } else if (!oncePerCycle && cur.level < f.lowLevel) {
                events += Kind.LOW; f = f.copy(lowLevel = cur.level)
            }
        }

        val t = cur.tempC
        if (t != null) {
            if (!f.tempDone && t >= HOT_C) { events += Kind.HOT; f = f.copy(tempDone = true) }
            else if (f.tempDone && t <= COOL_C) f = f.copy(tempDone = false)
        }
        return f to events
    }
}
