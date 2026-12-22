package com.shubham.speakingclock.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.remote.Sos
import com.shubham.speakingclock.remote.SosService
import kotlinx.coroutines.delay

/** Opened by the SOS shortcut: a short countdown that can be cancelled, then the result of each step. No PIN needed. */
class SosActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val s = Graph.settings(this).value
        if (!s.sosEnabled) { finish(); return }
        setContent { AppTheme { SosContent(s.sosCountdownSec, send = { SosService.start(this) }, close = ::finish) } }
    }
}

@Composable
private fun SosContent(countdown: Int, send: () -> Unit, close: () -> Unit) {
    val progress by Sos.progress.collectAsState()
    var left by rememberSaveable { mutableIntStateOf(countdown) }
    var sent by rememberSaveable { mutableStateOf(Sos.progress.value.running) }   // opened again while one is being sent
    LaunchedEffect(sent) {
        if (sent) return@LaunchedEffect
        while (left > 0) { delay(1000); left-- }
        sent = true
        send()
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFFB71C1C), contentColor = Color.White) {
        Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            Text("SOS", fontSize = 64.sp, fontWeight = FontWeight.Bold)
            if (!sent) {
                Text("Sending in $left", fontSize = 28.sp)
                Button(onClick = { left = 0; sent = true; send() }, Modifier.fillMaxWidth().height(72.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFB71C1C))) {
                    Text("SEND NOW", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = close, Modifier.fillMaxWidth().height(72.dp)) { Text("CANCEL", fontSize = 22.sp, color = Color.White) }
            } else {
                progress.lines.forEach { Text(it, fontSize = 18.sp, textAlign = TextAlign.Center) }
                if (progress.running) Text("Working… you can leave this screen.", textAlign = TextAlign.Center)
                OutlinedButton(onClick = close) { Text("Close", color = Color.White) }
            }
        }
    }
}
