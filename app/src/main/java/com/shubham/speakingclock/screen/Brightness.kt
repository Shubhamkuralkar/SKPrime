package com.shubham.speakingclock.screen

import android.content.Context
import android.provider.Settings.System
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState

/** Screen brightness of the phone. Needs "Modify system settings". */
object Brightness {
    private const val MANUAL = System.SCREEN_BRIGHTNESS_MODE_MANUAL

    fun allowed(c: Context) = System.canWrite(c)

    private fun raw(pct: Int) = (pct * 255 / 100).coerceIn(1, 255)

    /** Fixed brightness; automatic brightness goes off, or Android would change it again at once. */
    fun set(c: Context, pct: Int) = write(c, MANUAL, raw(pct))

    private fun write(c: Context, mode: Int, value: Int) {
        System.putInt(c.contentResolver, System.SCREEN_BRIGHTNESS_MODE, mode)
        System.putInt(c.contentResolver, System.SCREEN_BRIGHTNESS, value)
    }

    /** The tap gesture: go to [pct], or, with [toggle] and if it is still there from the last time, back to what it was. */
    fun onGesture(c: Context, pct: Int, toggle: Boolean) {
        val rt = Graph.runtime(c)
        val mode = System.getInt(c.contentResolver, System.SCREEN_BRIGHTNESS_MODE, MANUAL)
        val value = System.getInt(c.contentResolver, System.SCREEN_BRIGHTNESS, 128)
        val already = mode == MANUAL && value == raw(pct)
        val old = rt.int(RuntimeState.BRIGHT_OLD_VALUE)
        if (already) {
            if (toggle && old > 0) write(c, rt.int(RuntimeState.BRIGHT_OLD_MODE), old)
            return
        }
        rt.edit { putInt(RuntimeState.BRIGHT_OLD_MODE, mode); putInt(RuntimeState.BRIGHT_OLD_VALUE, value.coerceAtLeast(1)) }
        set(c, pct)
    }
}
