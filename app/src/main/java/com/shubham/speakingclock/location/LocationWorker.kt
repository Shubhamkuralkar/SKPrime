package com.shubham.speakingclock.location

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.shubham.speakingclock.system.Notifications

/** Periodic, deferrable location sample (intervals of 15 minutes or more). */
class LocationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        when (val r = LocationRecorder.recordOnce(applicationContext, fromBackground = true)) {
            is LocationRecorder.Result.Saved -> Notifications.clearPermissionWarning(applicationContext, "location")
            is LocationRecorder.Result.Failed ->
                if (r.reason.contains("permission", true) || r.reason.contains("not granted", true))
                    Notifications.warnPermission(applicationContext, "location", "Location history paused",
                        r.reason + ". Open the app to fix it.", "location")
        }
        // Failures are recorded and retried at the next period; retrying sooner would waste battery.
        return Result.success()
    }
}
