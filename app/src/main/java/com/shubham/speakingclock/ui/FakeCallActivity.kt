package com.shubham.speakingclock.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.speech.SpeechService
import kotlinx.coroutines.delay

/** A convincing but clearly self-triggered fake incoming call, to help leave an awkward situation. */
class FakeCallActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val s = Graph.settings(this).value
        startRinging()
        setContent {
            AppTheme {
                FakeCallScreen(s.fakeCallerName, s.fakeCallerNumber,
                    onAccept = { stopRinging(); speakLine() },
                    onEnd = { stopRinging(); finish() })
            }
        }
    }

    private fun startRinging() {
        runCatching {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                isLooping = true
                play()
            }
        }
        vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 1000, 1000), 0)) }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }; ringtone = null
        runCatching { vibrator?.cancel() }
    }

    private fun speakLine() {
        val line = Graph.settings(this).value.fakeCallLine
        if (line.isNotBlank()) SpeechService.speak(this, line)
    }

    override fun onDestroy() { stopRinging(); super.onDestroy() }

    companion object {
        fun start(context: Context) {
            runCatching { context.startActivity(Intent(context, FakeCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

@Composable
private fun FakeCallScreen(name: String, number: String, onAccept: () -> Unit, onEnd: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    BackHandler {}   // like a real call; onBackPressed is no longer called on Android 16
    LaunchedEffect(accepted) { if (accepted) while (true) { delay(1000); seconds++ } }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF0E1B2A)) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(80.dp))
            Text(name.ifBlank { "Unknown" }, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(number, fontSize = 16.sp, color = Color(0xFFB8C4D4))
            Spacer(Modifier.height(12.dp))
            Text(if (accepted) formatElapsed(seconds) else "Incoming call…", fontSize = 18.sp, color = Color(0xFF9FD8A0))
            Spacer(Modifier.weight(1f))
            if (!accepted) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CallButton(Icons.Filled.Close, Color(0xFFE53935), "Decline") { onEnd() }
                CallButton(Icons.Filled.Call, Color(0xFF43A047), "Accept") { accepted = true; onAccept() }
            } else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CallButton(Icons.Filled.Close, Color(0xFFE53935), "End") { onEnd() }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun CallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = color, shape = CircleShape, modifier = Modifier.size(72.dp),
            onClick = onClick) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(32.dp)) }
        }
        Text(label, color = Color.White, modifier = Modifier.padding(top = 8.dp))
    }
}

private fun formatElapsed(s: Int) = "%02d:%02d".format(s / 60, s % 60)
