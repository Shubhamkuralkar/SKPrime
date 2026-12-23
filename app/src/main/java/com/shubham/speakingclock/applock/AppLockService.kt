package com.shubham.speakingclock.applock

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.screen.TapWatcher
import com.shubham.speakingclock.ui.LockGateActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Watches which app comes to the foreground and, for apps the user has locked, launches the PIN gate
 * over them. Accessibility is the only way an app can do per-app locking on Android. S-Prime reads
 * only the foreground package name here (window content retrieval is off); it inspects nothing inside apps.
 * It also hosts [TapWatcher] (quick taps for full brightness), which needs a window above the lock screen.
 */
class AppLockService : AccessibilityService() {
    private var lastGated = ""
    private var lastGateAt = 0L
    private val taps by lazy { TapWatcher(this) }
    private var tapJob: Job? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { AppGuard.clearAll(); SelfProtectGuard.reset() }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        tapJob?.cancel()
        tapJob = CoroutineScope(Dispatchers.Main).launch { Graph.settings(this@AppLockService).flow.collect(taps::apply) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return                 // our own lock gate / app

        // Self-protection: gate S-Prime's own page inside system Settings / the uninstaller.
        if (SelfProtectGuard.enabled(this) && SelfProtectGuard.isSensitivePackage(pkg)) {
            if (SelfProtectGuard.shouldGuard(rootInActiveWindow, packageName)) gateSelfProtect(pkg)
            return
        }

        // Content-changed is only used for the self-protection scan above; app lock keys off the window change.
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        AppGuard.onForeground(this, pkg)
        if (!AppGuard.isAppLocked(this, pkg)) { if (pkg != lastGated) lastGated = ""; return }

        // Debounce: don't relaunch the gate repeatedly for the same app within a short window.
        val now = SystemClock.elapsedRealtime()
        if (pkg == lastGated && now - lastGateAt < 1500) return
        lastGated = pkg; lastGateAt = now
        runCatching {
            startActivity(Intent(this, LockGateActivity::class.java)
                .putExtra(LockGateActivity.EXTRA_PACKAGE, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    private fun gateSelfProtect(pkg: String) {
        val now = SystemClock.elapsedRealtime()
        if (pkg == lastGated && now - lastGateAt < 1500) return
        lastGated = pkg; lastGateAt = now
        runCatching {
            startActivity(Intent(this, LockGateActivity::class.java)
                .putExtra(LockGateActivity.EXTRA_SELF_PROTECT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        runCatching { unregisterReceiver(screenReceiver) }
        tapJob?.cancel()
        taps.hide()
        AppGuard.clearAll()
        SelfProtectGuard.reset()
        return super.onUnbind(intent)
    }
}
