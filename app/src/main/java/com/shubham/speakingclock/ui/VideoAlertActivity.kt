package com.shubham.speakingclock.ui

import android.content.Context
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.net.Uri
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.remote.VideoAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays the active video alert full-screen over the lock screen. It loops until the correct S-Prime PIN
 * is entered, then dismisses. Back is disabled; Home cannot be (Android reserves it), but the ongoing
 * notification stays until the PIN is entered. A new alert switches the video in place.
 */
class VideoAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        if (VideoAlert.active(this) == null) { finish(); return }
        active = this
        setContent { AppTheme { VideoAlertContent(onStop = { VideoAlert.stop(this); finish() }) } }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }

    companion object {
        @Volatile private var active: VideoAlertActivity? = null
        fun dismiss(context: Context) { active?.runOnUiThread { active?.finish() } }
    }
}

@Composable
private fun VideoAlertContent(onStop: () -> Unit) {
    val ctx = LocalContext.current
    val version by Graph.runtime(ctx).version.collectAsState()
    val video = remember(version) { VideoAlert.active(ctx) }
    var askPin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler {}   // Back must not dismiss the alert (onBackPressed is no longer called on Android 16)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (video != null) key(video.file.path) { AndroidView(factory = { c ->
            VideoView(c).apply {
                setVideoURI(Uri.fromFile(video.file))
                setOnPreparedListener { mp: MediaPlayer -> mp.isLooping = true; start() }
                // If the file cannot be played, don't trap the user on a black screen.
                setOnErrorListener { _, _, _ -> onStop(); true }
            }
        }, modifier = Modifier.fillMaxSize(), onRelease = { it.stopPlayback() }) }

        if (askPin) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))) {
                PinPad("Enter PIN", "Enter your S-Prime PIN to dismiss this message", error) { pin ->
                    Graph.appScope.launch {
                        val ok = withContext(Dispatchers.Default) { Graph.pin(ctx.applicationContext).verifyPin(pin) }
                        withContext(Dispatchers.Main) {
                            when {
                                ok.ok -> onStop()
                                ok.lockedForMs > 0 -> error = "Locked for ${ok.lockedForMs / 1000} s"
                                else -> error = "Wrong PIN"
                            }
                        }
                    }
                }
            }
        } else {
            TextButton(onClick = { askPin = true }, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) {
                Text("Dismiss (enter PIN)", color = Color.White)
            }
        }
    }
}
