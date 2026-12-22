package com.shubham.speakingclock.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.remote.LostMode

/**
 * Full-screen "this phone is lost" message shown over the lock screen. The finder can tap Call to
 * dial the owner. The owner stops lost mode by entering the app PIN (a thief cannot just close it).
 */
class LostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        if (!LostMode.isActive(this)) { finish(); return }
        active = this
        setContent { AppTheme { LostContent(onStop = { LostMode.stop(this); finish() }) } }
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
        @Volatile private var active: LostActivity? = null
        fun dismiss(context: Context) { active?.runOnUiThread { active?.finish() } }
    }
}

@Composable
private fun LostContent(onStop: () -> Unit) {
    val ctx = LocalContext.current
    val s by Graph.settings(ctx).flow.collectAsState()
    var askPin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler { askPin = false }   // Back must not dismiss the lost screen (onBackPressed is no longer called on Android 16)
    if (askPin) {
        PinPad("Owner PIN", "Enter your S-Prime PIN to stop lost mode", error) { pin ->
            if (Graph.pin(ctx).verifyPin(pin).ok) onStop() else error = "Wrong PIN"
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("LOST PHONE", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error)
        Text(LostMode.message(ctx, s), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center)
        val number = s.guardAlertNumber
        if (number.isNotBlank()) Button(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }, modifier = Modifier.padding(top = 24.dp)) {
            Icon(Icons.Filled.Call, null); Text("  Call the owner", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = { askPin = true }, modifier = Modifier.padding(top = 32.dp)) { Text("Owner: stop lost mode") }
    }
}
