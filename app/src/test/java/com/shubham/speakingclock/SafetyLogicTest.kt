package com.shubham.speakingclock

import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.location.SafeZone
import com.shubham.speakingclock.location.SafeZone.Event
import com.shubham.speakingclock.location.SafeZone.State
import com.shubham.speakingclock.remote.CallerName
import com.shubham.speakingclock.remote.MotionDetector
import com.shubham.speakingclock.screen.TapCounter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyLogicTest {
    /** Runs readings of (distance, accuracy) for a 1 km place and returns the events. */
    private fun walk(start: State, vararg readings: Pair<Int, Int>): Pair<State, List<Event>> {
        var state = start
        val events = mutableListOf<Event>()
        readings.forEach { (d, a) -> SafeZone.next(state, d.toFloat(), a.toFloat(), 1000).let { (s, e) -> state = s; e?.let(events::add) } }
        return state to events
    }

    @Test fun fiveQuickTapsCountOnce() {
        val t = TapCounter(5, 2000)
        assertEquals(listOf(false, false, false, false, true, false), listOf(0L, 200, 400, 600, 800, 1000).map(t::tap))
    }

    @Test fun slowTapsDoNotCount() {
        val t = TapCounter(5, 2000)
        assertFalse((0L..20).any { t.tap(it * 600) })
    }

    @Test fun leavingNeedsTwoReadings() {
        assertEquals(State.LEAVING to emptyList<Event>(), walk(State.INSIDE, 1500 to 20))
        assertEquals(State.OUTSIDE to listOf(Event.LEFT), walk(State.INSIDE, 1500 to 20, 1800 to 20, 3000 to 20))
    }

    @Test fun oneJumpIsNotLeaving() = assertEquals(State.INSIDE to emptyList<Event>(), walk(State.INSIDE, 4000 to 20, 100 to 20))

    @Test fun insideOneKilometreIsSafe() = assertEquals(State.INSIDE to emptyList<Event>(), walk(State.INSIDE, 999 to 10, 1000 to 10, 1040 to 10))

    @Test fun vagueReadingsChangeNothing() {
        assertEquals(State.INSIDE to emptyList<Event>(), walk(State.INSIDE, 2500 to 2000, 2500 to 2000))
        assertEquals(State.OUTSIDE to emptyList<Event>(), walk(State.OUTSIDE, 500 to 3000))
    }

    @Test fun arrivingIsReportedOnce() = assertEquals(State.INSIDE to listOf(Event.REACHED), walk(State.OUTSIDE, 5000 to 20, 300 to 20, 10 to 20))

    @Test fun firstReadingIsSilent() {
        assertEquals(State.OUTSIDE to emptyList<Event>(), walk(State.UNKNOWN, 5000 to 20))
        assertEquals(State.INSIDE to emptyList<Event>(), walk(State.UNKNOWN, 5 to 20))
    }

    @Test fun parsesCoordinates() {
        assertEquals(18.52043 to 73.856744, SafeZone.parsePoint("18.520430, 73.856744"))
        assertEquals(18.52 to 73.85, SafeZone.parsePoint("https://maps.google.com/?q=18.52,73.85"))
        assertEquals(18.5 to 73.8, SafeZone.parsePoint("https://www.google.com/maps/place/X/@18.4,73.7,17z/data=!3d18.5!4d73.8"))
        assertEquals(-33.86 to 151.2, SafeZone.parsePoint("-33.86 151.20"))
        assertNull(SafeZone.parsePoint("https://maps.app.goo.gl/AbC123"))
        assertNull(SafeZone.parsePoint("98.5, 73.8"))
    }

    @Test fun callerText() {
        val s = AppSettings()
        assertEquals("Mom is calling", CallerName.text(s, "+919876543210", "Mom"))
        assertEquals("Unknown number is calling", CallerName.text(s, "+919876543210", null))
        val digits = s.copy(callerUnknown = AppSettings.CALLER_UNKNOWN_DIGITS)
        assertEquals("9 8 7 6 5 4 3 2 1 0 is calling", CallerName.text(digits, "+919876543210", null))
        assertEquals("Unknown number is calling", CallerName.text(digits, "", null))
        assertNull(CallerName.text(s.copy(callerUnknown = AppSettings.CALLER_UNKNOWN_SKIP), "9876543210", null))
    }

    private fun trips(sensitivity: Int, vararg v: FloatArray) = MotionDetector(sensitivity).let { d ->
        repeat(10) { d.moved(0f, 0f, 9.81f) }
        v.any { d.moved(it[0], it[1], it[2]) }
    }

    @Test fun pickingUpThePhoneTrips() {
        val tilted = Array(8) { floatArrayOf(0f, 5f, 8.4f) }
        (1..3).forEach { assertTrue("sensitivity $it", trips(it, *tilted)) }
    }

    @Test fun knocksAndVibrationDoNotTrip() {
        assertFalse(trips(2, floatArrayOf(0f, 0f, 15f), *Array(10) { floatArrayOf(0f, 0f, 9.81f) }))
        assertFalse(trips(3, *Array(40) { floatArrayOf(if (it % 2 == 0) 0.8f else -0.8f, 0f, 9.81f) }))
    }
}
