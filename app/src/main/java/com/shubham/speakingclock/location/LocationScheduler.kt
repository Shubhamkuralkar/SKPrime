package com.shubham.speakingclock.location

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.shubham.speakingclock.Graph
import java.util.concurrent.TimeUnit

object LocationScheduler {
    private const val WORK = "location_periodic"
    const val SERVICE_THRESHOLD_MIN = 15

    fun usesService(intervalMin: Int) = intervalMin < SERVICE_THRESHOLD_MIN

    /** Applies the current settings. Returns false if continuous tracking could not be started. */
    fun apply(context: Context): Boolean {
        val s = Graph.settings(context).value
        val wm = WorkManager.getInstance(context)
        if (!s.locationEnabled) {
            wm.cancelUniqueWork(WORK)
            LocationTrackingService.stop(context)
            return true
        }
        return if (usesService(s.locationIntervalMin)) {
            wm.cancelUniqueWork(WORK)
            LocationTrackingService.start(context)
        } else {
            LocationTrackingService.stop(context)
            val req = PeriodicWorkRequestBuilder<LocationWorker>(s.locationIntervalMin.toLong(), TimeUnit.MINUTES).build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
            true
        }
    }
}
