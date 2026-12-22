package com.shubham.speakingclock.remote

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.util.Log

/** Loops the phone's alarm sound at full alarm volume, and puts the volume back when stopped. */
class AlarmSound(private val context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var savedVolume = -1

    val playing get() = player != null

    fun start() {
        if (player != null) return
        savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        fullVolume()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        player = try {
            MediaPlayer().apply {
                // Alarm usage plays even when the ringer is on silent or vibrate.
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(context, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) { Log.w("S-Prime", "Ring failed", e); null }
    }

    fun fullVolume() {
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
    }

    fun stop() {
        player?.runCatching { stop(); release() }
        player = null
        if (savedVolume >= 0) runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
        savedVolume = -1
    }
}
