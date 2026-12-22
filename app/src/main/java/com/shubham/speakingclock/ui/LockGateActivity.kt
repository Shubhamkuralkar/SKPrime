package com.shubham.speakingclock.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.applock.AppGuard
import com.shubham.speakingclock.applock.SelfProtectGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PIN gate shown over a locked app. Correct PIN → the app is allowed through (until you leave it);
 * Back/Cancel → go to the home screen instead of revealing the app.
 */
class LockGateActivity : ComponentActivity() {
    private var pkg = ""
    private var selfProtect = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selfProtect = intent?.getBooleanExtra(EXTRA_SELF_PROTECT, false) == true
        pkg = intent?.getStringExtra(EXTRA_PACKAGE).orEmpty()
        if (!selfProtect && (pkg.isEmpty() || !AppGuard.isAppLocked(this, pkg))) { finish(); return }

        val title = if (selfProtect) "S-Prime is protected" else "Unlock ${AppGuard.labelFor(this, pkg)}"
        val subtitle = if (selfProtect) "Enter your S-Prime PIN to change S-Prime's settings" else "This app is locked by S-Prime"
        setContent {
            AppTheme {
                BackHandler { goHome() }   // onBackPressed is no longer called on Android 16
                var error by remember { mutableStateOf<String?>(null) }
                var busy by remember { mutableStateOf(false) }
                PinPad(title, subtitle, error, enabled = !busy, footer = {}) { pin ->
                    busy = true
                    lifecycleScope.launch {
                        val ok = withContext(Dispatchers.Default) { Graph.pin(applicationContext).verifyPin(pin) }
                        busy = false
                        if (ok.ok) {
                            if (selfProtect) SelfProtectGuard.markVerified() else AppGuard.markUnlocked(pkg)
                            finish()
                        } else error = if (ok.lockedForMs > 0) "Locked for ${ok.lockedForMs / 1000} s" else "Wrong PIN"
                    }
                }
            }
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_SELF_PROTECT = "self_protect"
    }
}
