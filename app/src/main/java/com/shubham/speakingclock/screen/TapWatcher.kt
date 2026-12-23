package com.shubham.speakingclock.screen

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.graphics.PixelFormat
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityWindowInfo
import com.shubham.speakingclock.data.AppSettings

/**
 * Notices quick taps anywhere, also on the lock screen: an invisible 1-pixel accessibility window is told that the
 * screen was touched, but Android does not tell it where or in which app. The touch itself goes to the app as usual.
 */
class TapWatcher(private val service: AccessibilityService) {
    private data class Config(val on: Boolean, val count: Int, val seconds: Int, val level: Int, val lockScreen: Boolean, val toggle: Boolean)

    private var config: Config? = null
    private var counter = TapCounter(5, 2000)
    private var view: View? = null

    fun apply(s: AppSettings) {
        val new = Config(s.tapBright, s.tapBrightCount, s.tapBrightSec, s.tapBrightLevel, s.tapBrightLockScreen, s.tapBrightToggle)
        if (new == config) return
        config = new
        counter = TapCounter(new.count, new.seconds * 1000L)
        if (new.on) show() else hide()
    }

    private fun show() {
        if (view != null) return
        val v = object : View(service) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE || event.actionMasked == MotionEvent.ACTION_DOWN) onTap()
                return false
            }
        }
        val p = LayoutParams(1, 1, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; title = "S-Prime taps" }
        try {
            service.getSystemService(WindowManager::class.java).addView(v, p)
            view = v
            listWindows(true)
        } catch (e: Exception) { Log.w(TAG, "Tap watcher could not start", e); config = null }
    }

    fun hide() {
        val v = view ?: return
        view = null
        runCatching { service.getSystemService(WindowManager::class.java).removeViewImmediate(v) }
        listWindows(false)
    }

    /** Lets the service see the list of windows, only to know whether the keyboard is open. */
    private fun listWindows(on: Boolean) {
        val info = service.serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.flags = if (on) info.flags or flag else info.flags and flag.inv()
        service.serviceInfo = info
    }

    private fun onTap() {
        val c = config ?: return
        if (!counter.tap(SystemClock.elapsedRealtime())) return
        if (!c.lockScreen && service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        // Fast typing looks exactly like the gesture.
        if (service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return
        if (!Brightness.allowed(service)) { Log.w(TAG, "Tap brightness: not allowed to modify system settings"); return }
        runCatching { Brightness.onGesture(service, c.level, c.toggle) }
            .onSuccess { Log.i(TAG, "Tap brightness: done") }.onFailure { Log.w(TAG, "Tap brightness failed", it) }
    }

    private companion object { const val TAG = "S-Prime" }
}
