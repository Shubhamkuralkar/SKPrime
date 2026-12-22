package com.shubham.speakingclock

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppRoot
import com.shubham.speakingclock.ui.AppTheme
import com.shubham.speakingclock.ui.AppViewModel

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Hide app content from the Recents thumbnail.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        val start = intent?.getStringExtra(EXTRA_SCREEN)
        setContent { AppTheme { AppRoot(vm, start) } }
    }

    override fun onStart() {
        super.onStart()
        val now = SystemClock.elapsedRealtime()
        val lockAfterMs = Graph.settings(this).value.lockAfterSec * 1000L
        val away = now - AppLock.backgroundAt
        if (AppLock.unlocked && AppLock.backgroundAt > 0 && now > AppLock.graceUntil && away >= lockAfterMs) {
            AppLock.unlocked = false
        }
        AppLock.backgroundAt = 0
        AppLock.graceUntil = 0
        AppLock.lastInteraction = now
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.backgroundAt = SystemClock.elapsedRealtime()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        AppLock.lastInteraction = SystemClock.elapsedRealtime()
    }

    override fun onDestroy() {
        // Closing the app (back / swipe from recents) always locks it.
        if (isFinishing) AppLock.unlocked = false
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SCREEN = "screen"
    }
}
