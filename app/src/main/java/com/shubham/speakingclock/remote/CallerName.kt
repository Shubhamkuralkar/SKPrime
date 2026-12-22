package com.shubham.speakingclock.remote

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.telephony.TelephonyManager
import android.util.Log
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.speech.Speaker
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Speaks "Mom is calling" while the phone rings, with the voice chosen for the speaking clock. Speech stops as
 * soon as the call is answered, declined or stops ringing. The ringtone is turned down meanwhile (optional) and
 * put back afterwards; the old volume is saved first, so it is restored even if Android kills S-Prime mid-call.
 */
object CallerName {
    val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS)

    /** Android allows a receiver about a minute; ringing rarely lasts longer than this anyway. */
    private const val MAX_MS = 25_000L

    @Volatile private var announcedCall = 0L

    fun hasPermissions(c: Context) = PERMISSIONS.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** What to say for a call from [number] (blank = hidden) whose contact name is [contact]; null = stay quiet. */
    fun text(s: AppSettings, number: String, contact: String?): String? {
        val digits = number.filter(Char::isDigit)
        val who = when {
            !contact.isNullOrBlank() -> contact
            s.callerUnknown == AppSettings.CALLER_UNKNOWN_SKIP -> return null
            s.callerUnknown == AppSettings.CALLER_UNKNOWN_DIGITS && digits.isNotEmpty() -> digits.takeLast(10).toList().joinToString(" ")
            else -> "Unknown number"
        }
        return s.callerMessage.ifBlank { "{caller}" }.replace("{caller}", who).replace("{name}", s.userName).trim()
    }

    /** [ringAt] identifies the call: Android repeats the ringing broadcast, but each call is announced once. */
    suspend fun announce(c: Context, number: String, ringAt: Long) {
        if (announcedCall == ringAt || !hasPermissions(c)) return
        announcedCall = ringAt
        val s = Graph.settings(c).value
        val am = c.getSystemService(AudioManager::class.java)
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION) return   // call waiting
        if (!s.callerWhenSilent && MissedCallLoud.isQuiet(c)) return
        val text = text(s, number, contactName(c, number)) ?: return
        if (!ringing(c)) return

        if (s.callerLowerRing) lowerRing(c, am)
        try {
            withTimeoutOrNull(MAX_MS) {
                coroutineScope {
                    val speech = launch {
                        val speaker = Speaker(c)
                        repeat(s.callerRepeat) { i ->
                            if (i > 0) delay(1500)
                            Log.i("S-Prime", "Caller name spoken ok=${speaker.speak(text, s)}")
                        }
                    }
                    while (speech.isActive && ringing(c)) delay(200)
                    speech.cancel()
                }
            }
        } finally { restoreRing(c) }
    }

    @Suppress("DEPRECATION")
    private fun ringing(c: Context) =
        runCatching { c.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_RINGING }.getOrDefault(false)

    private fun contactName(c: Context, number: String): String? {
        if (number.isBlank()) return null
        return runCatching {
            c.contentResolver.query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    /** Never to zero: that would switch the phone to vibrate. */
    private fun lowerRing(c: Context, am: AudioManager) {
        val now = am.getStreamVolume(AudioManager.STREAM_RING)
        val low = (am.getStreamMaxVolume(AudioManager.STREAM_RING) / 5).coerceAtLeast(1)
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL || now <= low) return
        Graph.runtime(c).edit { putInt(RuntimeState.CALLER_RING_VOLUME, now) }
        runCatching { am.setStreamVolume(AudioManager.STREAM_RING, low, 0) }
    }

    /** Puts the ring volume back. Also run when S-Prime opens or the phone restarts, in case it was interrupted. */
    fun restoreRing(c: Context) {
        val rt = Graph.runtime(c)
        val saved = rt.int(RuntimeState.CALLER_RING_VOLUME, -1)
        if (saved < 0) return
        val am = c.getSystemService(AudioManager::class.java)
        // Silenced by the user in the meantime: leave it silent.
        if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) runCatching { am.setStreamVolume(AudioManager.STREAM_RING, saved, 0) }
        rt.edit { putInt(RuntimeState.CALLER_RING_VOLUME, -1) }
    }
}
