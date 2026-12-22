package com.shubham.speakingclock.remote

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.ui.SosActivity
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * SOS: texts all trusted numbers at once, calls the first one, then texts the exact location as soon as it is known
 * (finding it can take most of a minute, so the first SMS never waits for it).
 */
object Sos {
    data class Progress(val running: Boolean, val lines: List<String>)

    val progress = MutableStateFlow(Progress(false, emptyList()))

    suspend fun send(c: Context) {
        val s = Graph.settings(c).value
        val numbers = s.trustedNumbers()
        val lines = mutableListOf<String>()
        fun say(line: String) { lines += line; progress.value = Progress(true, lines.toList()); Log.i("S-Prime", "SOS: $line") }

        val message = s.sosMessage.replace("{name}", s.userName).trim().ifBlank { "SOS! ${s.userName} needs help." }
        val now = TimeUtil.formatDateTime(System.currentTimeMillis())
        val canSms = numbers.isNotEmpty() && SmsSender.canSendDirect(c)
        when {
            numbers.isEmpty() -> say("No SMS and no call: no trusted number is saved in S-Prime.")
            !canSms -> say("SMS not sent: S-Prime has no permission to send SMS.")
            else -> {
                val last = runCatching { Graph.db(c).locations().last() }.getOrNull()
                    ?.let { " Last known place (${it.date} ${it.time}): ${it.mapsLink}" }.orEmpty()
                say(if (LocationSms.sendAll(c, numbers, "$message $now.$last Current location follows.", "SOS"))
                    "SMS sent to ${numbers.size} trusted number${if (numbers.size > 1) "s" else ""}." else "SMS could not be sent.")
            }
        }
        if (s.sosCall && numbers.isNotEmpty()) say(call(c, numbers.first()))
        if (canSms) {
            val where = LocationSms.text(c, fromBackground = false)
            LocationSms.sendAll(c, numbers, "SOS ${s.userName}, location: $where", "SOS location")
            say(if ("unavailable" in where) "Location not found; the last known one was sent." else "Location sent by SMS.")
        }
        progress.value = Progress(false, lines.toList())
        Notifications.post(c, Notifications.ID_SOS, Notifications.simple(c, Notifications.CH_SECURITY, "SOS $now", lines.joinToString(" "), "safety"))
    }

    private fun call(c: Context, number: String): String {
        if (c.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
            return "Not calling: S-Prime has no permission to make calls."
        return try {
            c.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", SmsSender.normalize(number), null), Bundle())
            "Calling $number."
        } catch (e: Exception) { Log.w("S-Prime", "SOS call failed", e); "The call could not be started." }
    }

    // --- Shortcut: on the home screen (pinned by the user) and on a long press of the S-Prime icon ---

    private const val SHORTCUT = "sos"

    private fun shortcut(c: Context) = ShortcutInfo.Builder(c, SHORTCUT)
        .setShortLabel("SOS")
        .setLongLabel("Send SOS")
        .setIcon(Icon.createWithResource(c, R.mipmap.ic_sos))
        .setIntent(Intent(c, SosActivity::class.java).setAction(Intent.ACTION_VIEW))
        .setDisabledMessage("SOS is turned off in S-Prime")
        .build()

    fun isPinned(c: Context): Boolean =
        runCatching { c.getSystemService(ShortcutManager::class.java).pinnedShortcuts.any { it.id == SHORTCUT } }.getOrDefault(false)

    /** Asks the launcher to put the shortcut on the home screen (Android shows its own "Add" dialog). */
    fun requestPin(c: Context): Boolean =
        runCatching { c.getSystemService(ShortcutManager::class.java).requestPinShortcut(shortcut(c), null) }.getOrDefault(false)

    /** Makes the shortcut match the setting. A pinned icon cannot be removed by an app, so it is greyed out when off. */
    fun syncShortcut(c: Context) {
        val on = Graph.settings(c).value.sosEnabled
        runCatching {
            val sm = c.getSystemService(ShortcutManager::class.java)
            val listed = sm.dynamicShortcuts.any { it.id == SHORTCUT }
            if (on && !listed) { sm.enableShortcuts(listOf(SHORTCUT)); sm.addDynamicShortcuts(listOf(shortcut(c))) }
            if (!on && (listed || sm.pinnedShortcuts.any { it.id == SHORTCUT && it.isEnabled }))
                sm.disableShortcuts(listOf(SHORTCUT), "SOS is turned off in S-Prime")
        }.onFailure { Log.w("S-Prime", "SOS shortcut not updated", it) }
    }
}

/** Keeps S-Prime running, with access to the location, while the call screen covers it. */
class SosService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifications.simple(this, Notifications.CH_REMOTE, "Sending SOS", "Texting your trusted numbers and finding your location", "safety")
        val special = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val type = if (Build.VERSION.SDK_INT >= 29 && Perms.anyLocation(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else special
        // An SOS goes out even if Android refuses the foreground service.
        runCatching { ServiceCompat.startForeground(this, Notifications.ID_SOS, n, type) }
            .recoverCatching { ServiceCompat.startForeground(this, Notifications.ID_SOS, n, special) }
        if (!Sos.progress.value.running) Sos.progress.value = Sos.Progress(true, emptyList()) else return START_NOT_STICKY
        scope.launch {
            try { Sos.send(applicationContext) } finally {
                Sos.progress.value = Sos.progress.value.copy(running = false)
                stopForeground(STOP_FOREGROUND_DETACH)   // the result stays as a normal notification
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, SosService::class.java))
    }
}
