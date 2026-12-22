package com.shubham.speakingclock.remote

import kotlin.math.sqrt

/**
 * Decides from accelerometer readings (m/s²) whether a resting phone was picked up or carried off. The first
 * readings give the resting position; later ones are smoothed, so one knock on the table or a vibration does not
 * count – only a tilt or movement that lasts several readings.
 */
class MotionDetector(sensitivity: Int) {
    private val limit = when (sensitivity) { 1 -> 3.5f; 3 -> 0.9f; else -> 1.8f }
    private val rest = FloatArray(3)
    private val smooth = FloatArray(3)
    private var samples = 0
    private var over = 0

    /** Feeds one reading; true once the phone has clearly moved. */
    fun moved(x: Float, y: Float, z: Float): Boolean {
        val v = floatArrayOf(x, y, z)
        if (samples < REST_SAMPLES) {
            for (i in 0..2) rest[i] += v[i] / REST_SAMPLES
            if (++samples == REST_SAMPLES) rest.copyInto(smooth)
            return false
        }
        var sum = 0f
        for (i in 0..2) {
            smooth[i] += (v[i] - smooth[i]) * 0.4f
            val d = smooth[i] - rest[i]
            sum += d * d
        }
        over = if (sqrt(sum) > limit) over + 1 else 0
        return over >= OVER_SAMPLES
    }

    private companion object {
        const val REST_SAMPLES = 5
        const val OVER_SAMPLES = 3
    }
}
