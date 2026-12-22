package com.shubham.speakingclock.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.shubham.speakingclock.data.AppSettings
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Gender hint derived from what the TTS engine exposes. Many engines expose nothing. */
enum class VoiceGender { MALE, FEMALE, UNKNOWN }

data class VoiceInfo(val name: String, val locale: Locale, val gender: VoiceGender, val needsNetwork: Boolean, val quality: Int)

object VoiceCatalog {
    /**
     * Best-effort gender detection: engine feature flags first, then explicit words in the voice name,
     * then Samsung's "SMTf"/"SMTm" naming. Returns UNKNOWN rather than guessing.
     */
    fun genderOf(v: Voice): VoiceGender {
        val feats = v.features.orEmpty().joinToString(" ").lowercase()
        val name = v.name.lowercase()
        fun has(s: String, w: String) = Regex("(^|[^a-z])$w([^a-z]|$)").containsMatchIn(s)
        return when {
            has(feats, "female") || has(name, "female") -> VoiceGender.FEMALE
            has(feats, "male") || has(name, "male") -> VoiceGender.MALE
            Regex("smtf\\d").containsMatchIn(name) -> VoiceGender.FEMALE
            Regex("smtm\\d").containsMatchIn(name) -> VoiceGender.MALE
            else -> VoiceGender.UNKNOWN
        }
    }

    fun info(v: Voice) = VoiceInfo(v.name, v.locale, genderOf(v), v.isNetworkConnectionRequired, v.quality)

    fun locale(s: AppSettings): Locale =
        if (s.languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.languageTag)

    /** Pick the voice to use: explicit choice > gender preference > engine default. */
    fun choose(tts: TextToSpeech, s: AppSettings): Voice? {
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        if (s.voiceName.isNotBlank()) voices.firstOrNull { it.name == s.voiceName }?.let { return it }
        if (s.voiceGender == AppSettings.GENDER_ANY) return null
        val want = if (s.voiceGender == AppSettings.GENDER_MALE) VoiceGender.MALE else VoiceGender.FEMALE
        val loc = locale(s)
        return voices.asSequence()
            .filter { it.locale.language == loc.language && genderOf(it) == want }
            .sortedWith(compareBy<Voice>({ it.isNetworkConnectionRequired }, { if (it.locale.country == loc.country) 0 else 1 }, { -it.quality }))
            .firstOrNull()
    }
}

/**
 * One-shot Text-to-Speech helper. Creates the engine, speaks, waits for completion and shuts down,
 * so no engine stays bound between announcements.
 */
class Speaker(private val context: Context) {

    suspend fun speak(text: String, s: AppSettings, timeoutMs: Long = 25_000): Boolean {
        var tts: TextToSpeech? = null
        val am = context.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs).build()
        return try {
            withTimeoutOrNull(timeoutMs) {
                val engine = init() ?: return@withTimeoutOrNull false
                tts = engine
                configure(engine, s)
                engine.setAudioAttributes(attrs)
                am.requestAudioFocus(focus)
                say(engine, text)
            } ?: false
        } finally {
            am.abandonAudioFocusRequest(focus)
            tts?.stop()
            tts?.shutdown()
        }
    }

    private suspend fun init(): TextToSpeech? = suspendCancellableCoroutine { cont ->
        // onInit(SUCCESS) is always delivered asynchronously, after `engine` is assigned.
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(context.applicationContext) { status ->
            if (cont.isActive) cont.resume(if (status == TextToSpeech.SUCCESS) engine else null)
        }
        cont.invokeOnCancellation { engine.shutdown() }
    }

    private fun configure(tts: TextToSpeech, s: AppSettings) {
        val voice = VoiceCatalog.choose(tts, s)
        if (voice != null) tts.voice = voice
        else {
            val r = tts.setLanguage(VoiceCatalog.locale(s))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault())
        }
        tts.setSpeechRate(s.speechRate)
        tts.setPitch(s.speechPitch)
    }

    private suspend fun say(tts: TextToSpeech, text: String): Boolean = suspendCancellableCoroutine { cont ->
        val id = "utt-" + System.nanoTime()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(false) }
            override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id && cont.isActive) cont.resume(false) }
        })
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
    }
}
