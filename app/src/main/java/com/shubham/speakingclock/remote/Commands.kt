package com.shubham.speakingclock.remote

import com.shubham.speakingclock.data.AppSettings
import org.json.JSONObject

/** What a command needs beyond the SMS permissions. */
enum class Need(val label: String) {
    NONE(""),
    CAMERA("Camera permission"),
    CALL("Call phone permission"),
    HANGUP("Answer phone calls permission"),
    CONTACTS("Contacts permission"),
    CALL_LOG("Call log permission"),
    DND("Do Not Disturb access"),
    ADMIN("Device admin (lock screen)"),
    WRITE_SETTINGS("Modify system settings"),
    SECURE_SETTINGS("One-time PC (adb) grant"),
    LOCATION("Location \"Allow all the time\""),
    MIC("Microphone permission"),
    USAGE_ACCESS("Usage access"),
}

/** [OPTIONAL]: text may follow the phrase or not ("lost" and "lost Please call 98…" both match). */
enum class Arg { NONE, TEXT, NUMBER, OPTIONAL }

/** Every supported command. [words] are the default phrases (comma-separated alternatives). */
enum class Cmd(val id: String, val title: String, val words: String, val arg: Arg = Arg.NONE, val need: Need = Need.NONE, val example: String = "") {
    TORCH_ON("torch_on", "Torch on", "torch on, flashlight on, flash on"),
    TORCH_OFF("torch_off", "Torch off", "torch off, flashlight off, flash off"),
    RING("ring", "Ring loudly (find phone)", "ring, find phone, find"),
    STOP("stop", "Stop ringing / torch", "stop, stop ring"),
    VIBRATE("vibrate", "Vibrate (buzz now)", "buzz, buzz phone, vibrate now"),
    SAY("say", "Speak a message", "say, speak", Arg.TEXT, example = "say Dinner is ready"),
    VOLUME("volume", "Set volume (0–100)", "volume", Arg.NUMBER, example = "volume 80"),
    RINGER_NORMAL("ringer_normal", "Ringer normal", "ringer normal, normal, sound on, ringer on"),
    RINGER_LOUD("ringer_loud", "Loud (ringer on, full volume)", "loud, loud mode, full volume, max volume"),
    RINGER_VIBRATE("ringer_vibrate", "Ringer vibrate", "vibrate, ringer vibrate, vibrate mode"),
    RINGER_SILENT("ringer_silent", "Ringer silent", "silent, ringer silent, silent mode, sound off", need = Need.DND),
    DND_ON("dnd_on", "Do Not Disturb on", "dnd on, do not disturb on", need = Need.DND),
    DND_OFF("dnd_off", "Do Not Disturb off", "dnd off, do not disturb off", need = Need.DND),
    WHERE("where", "Reply with location", "where, location, locate", need = Need.LOCATION),
    TRACK("track", "Live tracking by SMS", "track, tracking, follow", Arg.TEXT, Need.LOCATION, "track 15  (or: track 15 2h, track off)"),
    STATUS("status", "Reply with phone status", "status, info"),
    NETWORK("network", "Reply with network / signal info", "network, signal, net"),
    DATA_USAGE("data_usage", "Reply with today's data usage", "data usage, data used, mobile data", need = Need.USAGE_ACCESS),
    RECORD("record", "Record short audio (plays in app)", "record, record audio, voice record", Arg.OPTIONAL, Need.MIC,
        "record 20  (seconds, 5–60; mic indicator shows)"),
    LOST("lost", "Lost mode (lock + ring + locate)", "lost, lost mode, lost phone", Arg.OPTIONAL,
        example = "lost  (or: lost Please call 9876543210)"),
    FOUND("found", "End lost mode", "found, unlost, not lost, i have it"),
    VIDEO_ALERT("video_alert", "Video alert (full screen)", "video alert, show video, video message, play video", Arg.OPTIONAL,
        example = "video alert mom  (the name of a saved video)"),
    PHOTO("photo", "Photo – front camera", "photo, selfie, photo front, front photo", need = Need.CAMERA),
    PHOTO_BACK("photo_back", "Photo – back camera", "photo back, back photo, rear photo", need = Need.CAMERA),
    FAKECALL("fakecall", "Trigger a fake call", "fake call, fakecall"),
    CALL("call", "Call a number", "call, dial, phone", Arg.TEXT, Need.CALL, "call 9876543210  (or: call me)"),
    HANGUP("hangup", "End the current call", "hangup, hang up, end call, cut call, disconnect", need = Need.HANGUP),
    ANSWER("answer", "Answer a ringing call", "answer, answer call, pick up, receive", need = Need.HANGUP),
    SPEAKER_ON("speaker_on", "Speakerphone on (during a call)", "speaker on, loudspeaker on"),
    SPEAKER_OFF("speaker_off", "Speakerphone off", "speaker off, loudspeaker off"),
    CONTACT("contact", "Reply with a contact's number", "contact, number of", Arg.TEXT, Need.CONTACTS, "contact Rahul"),
    MISSED("missed", "Reply with recent missed calls", "missed, missed calls, missed call", need = Need.CALL_LOG),
    BATTERY("battery", "Reply with battery level", "battery, charge"),
    ALARM("alarm", "Set an alarm (rings at that time)", "alarm, wake me", Arg.TEXT, example = "alarm 6:30 am  (or: alarm off)"),
    REMIND("remind", "Add a spoken task", "remind", Arg.TEXT, example = "remind Call mom at 6:30 pm"),
    LOCK("lock", "Lock the phone", "lock, lock phone", need = Need.ADMIN),
    APP_LOCK("app_lock", "Lock an app", "lock, lock app", Arg.TEXT, example = "lock youtube"),
    APP_UNLOCK("app_unlock", "Unlock an app", "unlock, unlock app", Arg.TEXT, example = "unlock youtube"),
    APP_LIST("app_list", "Reply with installed app names", "applist, app list, list apps"),
    BRIGHTNESS("brightness", "Screen brightness (0–100)", "brightness", Arg.NUMBER, Need.WRITE_SETTINGS, "brightness 40"),
    ROTATE_ON("rotate_on", "Auto-rotate on", "rotate on, rotation on", need = Need.WRITE_SETTINGS),
    ROTATE_OFF("rotate_off", "Auto-rotate off", "rotate off, rotation off", need = Need.WRITE_SETTINGS),
    GPS_ON("gps_on", "GPS / location on", "gps on, location on", need = Need.SECURE_SETTINGS),
    GPS_OFF("gps_off", "GPS / location off", "gps off, location off", need = Need.SECURE_SETTINGS),
    SET_KEY("set_key", "Change the security key", "newkey, new key, change key, set key", Arg.TEXT, example = "newkey Blue88k"),
    HELP("help", "Reply with command list", "help, commands");

    companion object { fun byId(id: String) = entries.firstOrNull { it.id == id } }
}

/**
 * Commands Android does not let a normal app perform. Recognised only so the sender gets an
 * honest "not possible" reply instead of silence.
 */
private val UNSUPPORTED = mapOf(
    "mobile data" to "mobile data", "data" to "mobile data", "internet" to "mobile data",
    "wifi" to "Wi-Fi", "wi-fi" to "Wi-Fi", "hotspot" to "hotspot", "bluetooth" to "Bluetooth",
    "airplane mode" to "airplane mode", "flight mode" to "airplane mode", "nfc" to "NFC",
)

object Commands {
    data class Conf(val enabled: Boolean, val words: String)

    sealed interface Parsed {
        /** Matched [cmd]; [arg] holds the text/number after the phrase (original letter case). */
        data class Command(val cmd: Cmd, val arg: String, val key: String) : Parsed
        data class Unsupported(val what: String, val key: String) : Parsed
        /** Not a command message: ignored without logging (it may be a normal personal SMS). */
        data object NotACommand : Parsed
    }

    fun conf(s: AppSettings, c: Cmd): Conf {
        val o = runCatching { JSONObject(s.cmdConfigJson).optJSONObject(c.id) }.getOrNull()
        return Conf(o?.optBoolean("on", true) ?: true, o?.optString("words")?.takeIf { it.isNotBlank() } ?: c.words)
    }

    fun withConf(s: AppSettings, c: Cmd, conf: Conf): String {
        val root = runCatching { JSONObject(s.cmdConfigJson) }.getOrDefault(JSONObject())
        root.put(c.id, JSONObject().put("on", conf.enabled).put("words", conf.words.trim()))
        return root.toString()
    }

    fun phrases(s: AppSettings, c: Cmd): List<String> =
        conf(s, c).words.split(',').map { norm(it) }.filter { it.isNotEmpty() }

    private fun norm(t: String) = t.trim().replace(Regex("\\s+"), " ").trim('.', '!', ',', ' ').lowercase()

    /**
     * Format: "<command words> [argument] <key>" — the key is always the last word.
     * "turn on X" / "switch off X" are accepted as "X on" / "X off".
     */
    fun parse(s: AppSettings, message: String): Parsed {
        val clean = message.trim().replace(Regex("\\s+"), " ")
        val cut = clean.lastIndexOf(' ')
        if (cut <= 0) return Parsed.NotACommand
        val key = clean.substring(cut + 1)
        val body = clean.substring(0, cut).trim('.', '!', ',', ' ')
        val lower = body.lowercase()
        val flipped = Regex("^(?:turn|switch|set) (on|off) (.+)$").find(lower)?.let { m -> "${m.groupValues[2]} ${m.groupValues[1]}" }

        // Longest matching phrase wins, so "stop ring" beats "stop" and "ringer silent" beats "ring".
        var best: Pair<Cmd, String>? = null
        for (c in Cmd.entries) for (p in phrases(s, c)) {
            val hit = when (c.arg) {
                Arg.NONE -> lower == p || flipped == p
                Arg.OPTIONAL -> lower == p || flipped == p || lower.startsWith("$p ")
                else -> lower.startsWith("$p ") && lower.length > p.length + 1
            }
            if (hit && (best == null || p.length > best.second.length)) best = c to p
        }
        best?.let { (c, p) ->
            val arg = if (c.arg == Arg.NONE || !lower.startsWith("$p ")) "" else body.substring(p.length).trim()
            if (c.arg == Arg.NUMBER && arg.toIntOrNull()?.takeIf { it in 0..100 } == null) return Parsed.NotACommand
            return Parsed.Command(c, arg, key)
        }
        val target = flipped ?: lower
        UNSUPPORTED.entries.firstOrNull { (w, _) -> target == "$w on" || target == "$w off" }?.let { return Parsed.Unsupported(it.value, key) }
        return Parsed.NotACommand
    }

    /** Compares phone numbers by their last 10 digits (ignores +country code, spaces, dashes). */
    fun sameNumber(a: String, b: String): Boolean {
        val x = a.filter(Char::isDigit).takeLast(10)
        val y = b.filter(Char::isDigit).takeLast(10)
        return x.length >= 6 && x == y
    }
}
