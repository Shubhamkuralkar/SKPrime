package com.shubham.speakingclock.remote

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.shubham.speakingclock.R
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.ui.CaptureActivity
import com.shubham.speakingclock.ui.FakeCallActivity

/**
 * Launches the over-lock-screen activities from the background (SMS commands, alarms). Android lets
 * a background app open a screen only through a full-screen-intent notification, so that is used;
 * it also leaves a tappable notification if the system shows the heads-up instead of the full screen.
 */
object Launcher {

    fun capturePhoto(context: Context, back: Boolean) {
        val intent = Intent(context, CaptureActivity::class.java)
            .putExtra(CaptureActivity.EXTRA_BACK, back).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fullScreen(context, intent, Notifications.ID_REMOTE_EVENT + 41, "Taking a photo", "S-Prime is taking a photo (camera indicator will show)")
        runCatching { context.startActivity(intent) }
    }

    fun fakeCall(context: Context) {
        val intent = Intent(context, FakeCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fullScreen(context, intent, Notifications.ID_REMOTE_EVENT + 42, "Incoming call", "Tap to answer")
        runCatching { context.startActivity(intent) }
    }

    /** Schedules a fake call now or after [delaySec]. */
    fun scheduleFakeCall(context: Context, delaySec: Int) {
        if (delaySec <= 0) fakeCall(context)
        else Alarms.set(context, Alarms.ACTION_FAKE_CALL, System.currentTimeMillis() + delaySec * 1000L)
    }

    private fun fullScreen(context: Context, activity: Intent, id: Int, title: String, text: String) {
        val pi = PendingIntent.getActivity(context, id, activity,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, Notifications.CH_REMOTE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        Notifications.post(context, id, n)
    }
}
