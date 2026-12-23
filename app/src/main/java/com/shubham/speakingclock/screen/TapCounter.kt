package com.shubham.speakingclock.screen

/** Recognises [count] taps within [windowMs]. After a hit it starts from zero, so more taps do not fire it again at once. */
class TapCounter(private val count: Int, private val windowMs: Long) {
    private val taps = ArrayDeque<Long>()

    /** [now]: elapsedRealtime of the tap. True when this tap completes the gesture. */
    fun tap(now: Long): Boolean {
        taps.addLast(now)
        while (now - taps.first() > windowMs) taps.removeFirst()
        if (taps.size < count) return false
        taps.clear()
        return true
    }
}
