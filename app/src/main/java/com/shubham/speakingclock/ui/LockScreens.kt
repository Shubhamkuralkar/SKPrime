package com.shubham.speakingclock.ui

import android.os.SystemClock
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.security.PinManager
import com.shubham.speakingclock.security.SecurityEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Process-wide lock state, so every activity instance agrees on whether the app is unlocked. */
object AppLock {
    var unlocked by mutableStateOf(false)
    @Volatile var backgroundAt = 0L          // elapsedRealtime when the app went to background
    @Volatile var lastInteraction = SystemClock.elapsedRealtime()
    /** Set when we deliberately open system settings/pickers, so returning doesn't re-lock instantly. */
    @Volatile var graceUntil = 0L

    fun allowExternalTrip() { graceUntil = SystemClock.elapsedRealtime() + 3 * 60_000L }
}

private val KEYS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")

@Composable
fun PinPad(
    title: String, subtitle: String?, error: String?, enabled: Boolean = true,
    footer: @Composable () -> Unit = {}, onSubmit: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Icon(Icons.Filled.Lock, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(18.dp)) {
            repeat(pin.length) {
                Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
            if (pin.isEmpty()) Text("Enter 1–${PinManager.MAX_LEN} digits", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center, modifier = Modifier.height(40.dp))
        KEYS.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(vertical = 7.dp)) {
                row.forEach { k ->
                    val isOk = k == "OK"
                    val action = {
                        when (k) {
                            "⌫" -> pin = pin.dropLast(1)
                            "OK" -> if (pin.isNotEmpty()) { onSubmit(pin); pin = "" }
                            else -> if (pin.length < PinManager.MAX_LEN) pin += k
                        }
                    }
                    if (isOk) Button(onClick = action, enabled = enabled && pin.isNotEmpty(), modifier = Modifier.size(76.dp),
                        shape = CircleShape) { Text("OK", fontSize = 18.sp) }
                    else FilledTonalButton(onClick = action, enabled = enabled, modifier = Modifier.size(76.dp), shape = CircleShape) {
                        Text(k, fontSize = 26.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        footer()
    }
}

/** First-run: PIN → confirm → recovery question/answer. Also reused for "reset after recovery". */
@Composable
fun PinSetupFlow(askRecovery: Boolean = true, onCancel: (() -> Unit)? = null, onDone: (pin: String, q: String, a: String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var confirmed by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        when {
            first == null -> PinPad("Create app PIN", "Protects this app and its settings (not the phone lock).", error) {
                first = it; error = null
            }
            confirmed == null -> PinPad("Confirm PIN", "Enter the same PIN again", error,
                footer = { TextButton(onClick = { first = null }) { Text("Start over") } }) {
                if (it == first) { if (askRecovery) confirmed = it else onDone(it, "", "") }
                else { error = "PINs did not match. Try again."; first = null }
            }
            else -> RecoveryQuestionForm("Set a recovery question", "Used if you forget the PIN. Choose an answer only you know.") { q, a ->
                onDone(confirmed!!, q, a)
            }
        }
        if (onCancel != null) IconButton(onClick = onCancel, modifier = Modifier.padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cancel")
        }
    }
}

@Composable
fun RecoveryQuestionForm(title: String, subtitle: String, onSave: (String, String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var a by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(32.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(q, { q = it }, label = { Text("Question (e.g. My first school?)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(a, { a = it }, label = { Text("Answer (not case-sensitive)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onSave(q, a) }, enabled = q.isNotBlank() && a.trim().length >= 3, modifier = Modifier.fillMaxWidth()) {
            Text("Save")
        }
    }
}

@Composable
fun UnlockScreen(onUnlocked: () -> Unit) {
    val ctx = LocalContext.current
    val pm = remember { Graph.pin(ctx) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lockMs by remember { mutableLongStateOf(pm.lockRemainingMs()) }
    var recovering by remember { mutableStateOf(false) }

    LaunchedEffect(lockMs > 0) {
        while (lockMs > 0) { delay(1000); lockMs = pm.lockRemainingMs() }
    }

    if (pm.state() == PinManager.State.UNREADABLE) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("PIN data cannot be read on this device (the secure key was lost). " +
                "To reset, clear this app's data in Android Settings › Apps › S-Prime › Storage.",
                style = MaterialTheme.typography.bodyLarge)
        }
        return
    }
    if (recovering) {
        RecoveryFlow(onCancel = { recovering = false }, onDone = { recovering = false; onUnlocked() })
        return
    }
    val view = LocalView.current
    PinPad("Enter PIN", "S-Prime is locked",
        error = if (lockMs > 0) "Too many attempts. Try again in ${(lockMs + 999) / 1000} s" else error,
        enabled = !busy && lockMs == 0L,
        footer = { TextButton(onClick = { recovering = true }) { Text("Forgot PIN?") } }) { pin ->
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { pm.verifyPin(pin) }
            busy = false
            if (r.failed > 0) {
                // Recorded (and, if enabled, photographed) on a process-wide scope so it completes even if this screen goes away.
                val rotation = view.display?.rotation ?: 0
                Graph.appScope.launch { SecurityEvents.onWrongPin(ctx.applicationContext, r.failed, rotation) }
            }
            when {
                r.ok -> onUnlocked()
                r.lockedForMs > 0 -> lockMs = r.lockedForMs
                r.attemptsLeft > 0 -> error = "Wrong PIN – attempt recorded. ${r.attemptsLeft} attempt(s) before a temporary lockout."
                else -> error = "Wrong PIN – attempt recorded."
            }
        }
    }
}

/** Forgot PIN: answer the recovery question, then set a new PIN. */
@Composable
fun RecoveryFlow(onCancel: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val pm = remember { Graph.pin(ctx) }
    val scope = rememberCoroutineScope()
    var verified by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    if (verified) {
        PinSetupFlow(askRecovery = false, onCancel = onCancel) { pin, _, _ ->
            scope.launch {
                withContext(Dispatchers.Default) { pm.changePin(pin) }
                onDone()
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text("Recover access", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(pm.recoveryQuestion().orEmpty().ifBlank { "No recovery question set." }, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(answer, { answer = it }, label = { Text("Answer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        Button(enabled = !busy && answer.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.Default) { pm.verifyAnswer(answer) }
                busy = false
                when {
                    r.ok -> verified = true
                    r.lockedForMs > 0 -> error = "Too many attempts. Try again in ${r.lockedForMs / 1000} s"
                    else -> error = "Incorrect answer."
                }
            }
        }) { Text("Verify") }
        Hint("Last resort: clearing the app's data in Android Settings removes the PIN together with all app data.")
    }
}

/** Change PIN from the Security screen: current PIN → new PIN → confirm. */
@Composable
fun ChangePinFlow(onClose: (changed: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val pm = remember { Graph.pin(ctx) }
    val scope = rememberCoroutineScope()
    var verified by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (!verified) {
            PinPad("Current PIN", "Enter your current PIN", error, enabled = !busy) { pin ->
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { pm.verifyPin(pin) }
                    busy = false
                    if (r.ok) verified = true
                    else error = if (r.lockedForMs > 0) "Locked for ${r.lockedForMs / 1000} s" else "Wrong PIN"
                }
            }
            IconButton(onClick = { onClose(false) }, modifier = Modifier.padding(8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cancel") }
        } else {
            PinSetupFlow(askRecovery = false, onCancel = { onClose(false) }) { pin, _, _ ->
                scope.launch {
                    withContext(Dispatchers.Default) { pm.changePin(pin) }
                    onClose(true)
                }
            }
        }
    }
}
