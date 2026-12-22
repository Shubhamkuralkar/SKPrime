package com.shubham.speakingclock.location

import java.util.Locale

/** A place where the phone's owner is expected to be: a circle of [radiusM] metres around a point. */
data class SafePlace(val id: Long, val name: String, val lat: Double, val lon: Double, val radiusM: Int)

/**
 * Decides when a safe place was left or reached. Phone locations jump, so leaving needs two readings in a row that
 * are outside even after allowing for their inaccuracy; a reading too vague to tell changes nothing.
 */
object SafeZone {
    enum class State { UNKNOWN, INSIDE, LEAVING, OUTSIDE }
    enum class Event { LEFT, REACHED }

    private const val MARGIN_M = 50f

    fun next(state: State, distanceM: Float, accuracyM: Float, radiusM: Int): Pair<State, Event?> = when {
        distanceM > radiusM + maxOf(accuracyM, MARGIN_M) -> when (state) {
            State.INSIDE -> State.LEAVING to null
            State.LEAVING -> State.OUTSIDE to Event.LEFT
            State.UNKNOWN, State.OUTSIDE -> State.OUTSIDE to null
        }
        distanceM <= radiusM && accuracyM <= radiusM ->
            State.INSIDE to if (state == State.OUTSIDE) Event.REACHED else null
        else -> state to null
    }

    private val PIN = Regex("!3d(-?\\d{1,2}(?:\\.\\d+)?)!4d(-?\\d{1,3}(?:\\.\\d+)?)")
    private val PAIR = Regex("(-?\\d{1,2}\\.\\d+)\\s*(?:,|%2C|\\s)\\s*(-?\\d{1,3}\\.\\d+)")

    /** Reads "18.5204, 73.8567" or a full Google Maps link. Short maps.app.goo.gl links hold no coordinates. */
    fun parsePoint(text: String): Pair<Double, Double>? {
        val m = PIN.find(text) ?: PAIR.find(text) ?: return null
        val lat = m.groupValues[1].toDouble()
        val lon = m.groupValues[2].toDouble()
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
    }

    fun distanceLabel(m: Int): String = when {
        m < 1000 -> "$m m"
        m % 1000 == 0 -> "${m / 1000} km"
        else -> String.format(Locale.US, "%.1f km", m / 1000f)
    }
}
