package com.shubham.speakingclock.ui

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.remote.AntiTheft
import com.shubham.speakingclock.remote.AntiTheft.Phase
import com.shubham.speakingclock.security.SecurityEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** PIN screen of the anti-theft alarm, over the lock screen. Only the S-Prime PIN turns the alarm off. */
class AntiTheftActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!AntiTheft.isArmed(this)) { finish(); return }
        active = this
        setContent { AppTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AntiTheftContent(::finish) } } }
    }

    override fun onStart() { super.onStart(); showing = true }
    override fun onStop() { showing = false; super.onStop() }
    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }

    companion object {
        @Volatile private var active: AntiTheftActivity? = null
        @Volatile var showing = false; private set
        fun dismiss() { active?.let { it.runOnUiThread { it.finish() } } }
    }
}

@Composable
private fun AntiTheftContent(close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by AntiTheft.status.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(250) } }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val tripped = status.phase == Phase.GRACE || status.phase == Phase.RINGING
    BackHandler { if (!tripped) close() }   // once it has gone off, only the PIN closes this screen
    val seconds = ((status.until - now + 999) / 1000).coerceAtLeast(0)
    val reason = AntiTheft.reason(ctx).replaceFirstChar(Char::uppercase)
    PinPad(if (tripped) "Anti-theft alarm" else "Anti-theft alarm is on",
        when (status.phase) {
            Phase.GRACE -> "$reason. Rings in $seconds s – enter the S-Prime PIN."
            Phase.RINGING -> "$reason. Enter the S-Prime PIN to stop the alarm."
            else -> "Enter your S-Prime PIN to turn it off"
        }, error, enabled = !busy) { pin ->
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { Graph.pin(ctx).verifyPin(pin) }
            busy = false
            if (r.failed > 0) {
                val app = ctx.applicationContext
                Graph.appScope.launch { SecurityEvents.onWrongPin(app, r.failed, 0) }
            }
            when {
                r.ok -> { AntiTheft.stop(ctx); close() }
                r.lockedForMs > 0 -> error = "Too many attempts. Try again in ${(r.lockedForMs + 999) / 1000} s"
                else -> error = "Wrong PIN"
            }
        }
    }
}
