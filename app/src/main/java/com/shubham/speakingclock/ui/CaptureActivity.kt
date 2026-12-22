package com.shubham.speakingclock.ui

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.CapturedPhoto
import com.shubham.speakingclock.security.FrontCamera
import com.shubham.speakingclock.security.SecurityEvents
import com.shubham.speakingclock.system.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Invisible activity that takes one photo for the SMS "photo" command, then finishes. It must be
 * an activity because Android only allows camera use from the foreground — so it turns the screen
 * on and Android shows its camera indicator. Nothing is hidden. The photo is encrypted in private
 * storage and viewable only inside the unlocked app.
 */
class CaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)

        val back = intent?.getBooleanExtra(EXTRA_BACK, false) ?: false
        val facing = if (back) FrontCamera.BACK else FrontCamera.FRONT
        val label = "SMS photo (${if (back) "back" else "front"})"
        val rotation = if (Build.VERSION.SDK_INT >= 30) display?.rotation ?: 0 else @Suppress("DEPRECATION") windowManager.defaultDisplay.rotation

        CoroutineScope(Dispatchers.Main).launch {
            val dao = Graph.db(this@CaptureActivity).capturedPhotos()
            val now = System.currentTimeMillis()
            val row = when (val r = FrontCamera.capture(applicationContext, rotation, facing)) {
                is FrontCamera.Result.Ok -> CapturedPhoto(timeMillis = now, source = label,
                    file = SecurityEvents.saveJpeg(applicationContext, r.jpeg, "sms_$now"), note = "Captured (${r.jpeg.size / 1024} KB)")
                is FrontCamera.Result.Failed -> CapturedPhoto(timeMillis = now, source = label, file = null, note = "No photo – ${r.reason}")
            }
            dao.insert(row)
            Notifications.post(applicationContext, Notifications.ID_REMOTE_EVENT + 40,
                Notifications.simple(applicationContext, Notifications.CH_REMOTE, label,
                    (row.file?.let { "Photo captured. " } ?: "${row.note}. ") + "Open S-Prime to view.", "safety"))
            finish()
        }
    }

    companion object { const val EXTRA_BACK = "back" }
}
