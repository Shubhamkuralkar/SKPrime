package com.shubham.speakingclock.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** All user-configurable settings. Times of day are stored as minutes from midnight. */
data class AppSettings(
    val userName: String = "Friend",          // first name, used in greetings/reminders as {name}
    val userSurname: String = "",
    val dobMillis: Long = 0L,                  // 0 = not set

    // Per-app lock (accessibility)
    val appLockEnabled: Boolean = false,
    val lockedPackages: String = "",          // comma-separated package names
    val appLockGraceSec: Int = 0,             // 0 = re-lock as soon as you leave the app

    // Birthday greeting
    val birthdayEnabled: Boolean = true,
    val birthdayVoice: Boolean = true,
    val birthdayTimeMin: Int = 9 * 60,
    val birthdayMessage: String = "Happy birthday, {name}! Wishing you a wonderful day.",

    // Speaking clock
    val clockEnabled: Boolean = true,
    val clockIntervalMin: Int = 60,
    val clockStartMin: Int = 6 * 60,
    val clockEndMin: Int = 23 * 60,
    val fullHoursOnly: Boolean = false,
    val greetingsEnabled: Boolean = true,
    val timeEnabled: Boolean = true,
    val greetMorning: String = "Good morning, {name}.",
    val greetAfternoon: String = "Good afternoon, {name}.",
    val greetEvening: String = "Good evening, {name}.",
    val greetNight: String = "Good night, {name}.",
    val voiceGender: String = GENDER_ANY,
    val voiceName: String = "",
    val languageTag: String = "",
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,

    // Mobile usage
    val usageEnabled: Boolean = false,
    val usageThresholdMin: Int = 60,
    val usageMessage: String = "{name}, you have been using your mobile for more than {duration}. Please take a break.",
    val usageVoice: Boolean = true,
    val usageRepeatMin: Int = 5,
    val usageStartMin: Int = 0,
    val usageEndMin: Int = 24 * 60,
    val alertSoundUri: String = "",

    // Location
    val locationEnabled: Boolean = false,
    val locationIntervalMin: Int = 60,
    val retentionDays: Int = 30,

    // SMS reports
    val smsConsent: Boolean = false,
    val smsDirect: Boolean = false,
    val dailyEnabled: Boolean = false,
    val dailyTimeMin: Int = 21 * 60,
    val monthlyEnabled: Boolean = false,
    val monthlyDay: Int = 1,
    val monthlyTimeMin: Int = 21 * 60,
    val dailyHeader: String = "Daily Location Report – {name}",
    val monthlyHeader: String = "Monthly Location Report – {name}",
    val reportNote: String = "",

    // Security
    val lockAfterSec: Int = 0,
    val idleLockMin: Int = 5,
    val pinMaxAttempts: Int = 5,               // wrong PINs before a temporary lockout; 0 = no limit (never locks out)
    val selfProtect: Boolean = false,          // PIN gate on S-Prime's own pages in system Settings / the uninstaller

    // Wi-Fi reminder
    val wifiEnabled: Boolean = false,
    val wifiOnConnect: Boolean = true,
    val wifiOnDisconnect: Boolean = true,
    val wifiSayName: Boolean = false,
    val wifiVoice: Boolean = true,
    val wifiStartMin: Int = 6 * 60,
    val wifiEndMin: Int = 23 * 60,
    val wifiConnectMsg: String = "{name}, Wi-Fi connected.",
    val wifiDisconnectMsg: String = "{name}, Wi-Fi disconnected.",

    // Battery announcements
    val batteryEnabled: Boolean = false,
    val batteryThreshold: Int = 10,
    val batteryVoice: Boolean = true,
    val batteryLowMsg: String = "{name}, your battery is below {threshold}%. Please connect your charger.",
    val batteryOncePerCycle: Boolean = true,
    val batteryCharging: Boolean = false,
    val battery50: Boolean = false,
    val battery80: Boolean = false,
    val batteryFull: Boolean = false,
    val batteryTemp: Boolean = false,
    val batteryStartMin: Int = 6 * 60,
    val batteryEndMin: Int = 23 * 60,

    // Security capture (wrong PIN)
    val captureEnabled: Boolean = false,
    val captureThreshold: Int = 3,
    val captureNotify: Boolean = true,
    val captureAutoDelete: Boolean = false,

    // Branding
    val showLogo: Boolean = true,

    // Task reminders
    val taskVoice: Boolean = true,
    val taskMessage: String = "{name}, reminder: {task}.",

    // SMS remote commands (security key itself is stored hashed in CommandKey, not here)
    val cmdEnabled: Boolean = false,
    val cmdReply: Boolean = true,
    val cmdAllowedOnly: Boolean = false,
    val cmdAllowedNumbers: String = "",
    val blockedNumbers: String = "",            // comma-separated; SMS commands from these are always ignored
    val cmdTorchMin: Int = 5,
    val cmdRingSec: Int = 60,
    /** Per-command overrides: {"torch_on": {"on": true, "words": "torch on, flashlight on"}, ...}. */
    val cmdConfigJson: String = "{}",

    // Uninstall protection (device admin) alert + trusted number(s) (shared by SIM/lost/low-battery/wrong-PIN alerts)
    val guardAlert: Boolean = true,
    val guardAlertNumber: String = "",           // primary trusted number (used where one number is needed)
    val guardExtraNumbers: String = "",          // any number more, comma-separated; alerts broadcast to all

    // SIM-change alert
    val simAlertEnabled: Boolean = false,

    // Repeated missed calls from one number switch a silenced phone to full volume
    val missedLoudEnabled: Boolean = false,
    val missedLoudCount: Int = 3,
    val missedLoudWindowMin: Int = 15,

    // Lost mode
    val lostMessage: String = "This phone is LOST. If found, please call {number}. A reward is offered.",
    val lostLocationMin: Int = 15,

    // Live tracking by SMS (manual start; "track" command uses the sender instead of [trackNumber])
    val trackIntervalMin: Int = 15,
    val trackHours: Int = 4,
    val trackNumber: String = "",

    // Wrong PIN (S-Prime PIN or phone lock screen) alert by SMS
    val wrongPinSms: Boolean = false,
    val wrongPinSmsNumber: String = "",
    val wrongPinSmsAfter: Int = 3,

    // Last location by SMS (to the trusted number) when the battery is nearly empty
    val lowBatLocation: Boolean = false,
    val lowBatLocationLevel: Int = 5,

    // Fake incoming call
    val fakeCallerName: String = "Mom",
    val fakeCallerNumber: String = "+91 98765 43210",
    val fakeCallDelaySec: Int = 5,
    val fakeCallLine: String = "",

    // Speak the caller's name while the phone rings
    val callerEnabled: Boolean = false,
    val callerMessage: String = "{caller} is calling",
    val callerRepeat: Int = 2,
    val callerUnknown: String = CALLER_UNKNOWN_SAY,   // numbers that are not in the contacts
    val callerWhenSilent: Boolean = false,
    val callerLowerRing: Boolean = true,

    // Anti-theft alarm (armed by hand; rings until the S-Prime PIN is entered)
    val theftCharger: Boolean = true,
    val theftMotion: Boolean = true,
    val theftSensitivity: Int = 2,             // 1 low, 2 medium, 3 high
    val theftArmSec: Int = 10,                 // time to put the phone down after turning it on
    val theftGraceSec: Int = 5,                // time to enter the PIN before it rings
    val theftSms: Boolean = false,

    // SOS shortcut
    val sosEnabled: Boolean = false,
    val sosMessage: String = "SOS! {name} needs help.",
    val sosCall: Boolean = true,
    val sosCountdownSec: Int = 5,

    // Safe places
    val safeEnabled: Boolean = false,
    val safePlacesJson: String = "[]",
    val safeCheckMin: Int = 15,
    val safeOnLeave: Boolean = true,
    val safeOnArrive: Boolean = true,
    val safeTellIfOff: Boolean = true,         // one SMS when location is off / not permitted, so silence is never mistaken for "safe"

    // Quick taps on the screen -> full brightness
    val tapBright: Boolean = false,
    val tapBrightCount: Int = 5,
    val tapBrightSec: Int = 2,
    val tapBrightLevel: Int = 100,
    val tapBrightLockScreen: Boolean = true,
    val tapBrightToggle: Boolean = false,      // the same taps again bring the old brightness back
) {
    /** All trusted numbers (primary first), trimmed, de-duplicated by last 10 digits. No limit; alerts broadcast to all. */
    fun trustedNumbers(): List<String> = parseNumbers(guardAlertNumber + "," + guardExtraNumbers)

    /** Stores [list] as the trusted numbers: the first becomes the primary. */
    fun withTrusted(list: List<String>): AppSettings = copy(
        guardAlertNumber = list.firstOrNull().orEmpty(),
        guardExtraNumbers = list.drop(1).joinToString(", "),
    )

    fun allowedNumbers(): List<String> = parseNumbers(cmdAllowedNumbers)
    fun blockedList(): List<String> = parseNumbers(blockedNumbers)
    fun isBlocked(number: String): Boolean = blockedList().any { sameNumber(it, number) }

    // A number is never both trusted/allowed and blocked: adding it to one side removes it from the other.
    fun addTrusted(added: List<String>): AppSettings = withTrusted(parseNumbers((trustedNumbers() + added).joinToString(",")))
        .copy(blockedNumbers = without(blockedList(), added))
    fun removeTrusted(n: String): AppSettings = withTrusted(trustedNumbers().filterNot { sameNumber(it, n) })
    fun makePrimary(n: String): AppSettings = withTrusted(trustedNumbers().sortedBy { !sameNumber(it, n) })

    fun addAllowed(added: List<String>): AppSettings = copy(
        cmdAllowedNumbers = parseNumbers((allowedNumbers() + added).joinToString(",")).joinToString(", "),
        blockedNumbers = without(blockedList(), added))
    fun removeAllowed(n: String): AppSettings = copy(cmdAllowedNumbers = without(allowedNumbers(), listOf(n)))

    fun addBlocked(added: List<String>): AppSettings = withTrusted(trustedNumbers().filterNot { t -> added.any { sameNumber(it, t) } })
        .copy(
            blockedNumbers = parseNumbers((blockedList() + added).joinToString(",")).joinToString(", "),
            cmdAllowedNumbers = without(allowedNumbers(), added))
    fun removeBlocked(n: String): AppSettings = copy(blockedNumbers = without(blockedList(), listOf(n)))

    private fun without(list: List<String>, remove: List<String>): String =
        list.filterNot { n -> remove.any { sameNumber(it, n) } }.joinToString(", ")

    fun toJson(): JSONObject = JSONObject().apply {
        put("userName", userName); put("userSurname", userSurname); put("dobMillis", dobMillis)
        put("appLockEnabled", appLockEnabled); put("lockedPackages", lockedPackages); put("appLockGraceSec", appLockGraceSec)
        put("birthdayEnabled", birthdayEnabled); put("birthdayVoice", birthdayVoice)
        put("birthdayTimeMin", birthdayTimeMin); put("birthdayMessage", birthdayMessage)
        put("clockEnabled", clockEnabled); put("clockIntervalMin", clockIntervalMin)
        put("clockStartMin", clockStartMin); put("clockEndMin", clockEndMin)
        put("fullHoursOnly", fullHoursOnly); put("greetingsEnabled", greetingsEnabled)
        put("timeEnabled", timeEnabled)
        put("greetMorning", greetMorning); put("greetAfternoon", greetAfternoon)
        put("greetEvening", greetEvening); put("greetNight", greetNight)
        put("voiceGender", voiceGender); put("voiceName", voiceName); put("languageTag", languageTag)
        put("speechRate", speechRate.toDouble()); put("speechPitch", speechPitch.toDouble())
        put("usageEnabled", usageEnabled); put("usageThresholdMin", usageThresholdMin)
        put("usageMessage", usageMessage); put("usageVoice", usageVoice)
        put("usageRepeatMin", usageRepeatMin); put("usageStartMin", usageStartMin)
        put("usageEndMin", usageEndMin); put("alertSoundUri", alertSoundUri)
        put("locationEnabled", locationEnabled); put("locationIntervalMin", locationIntervalMin)
        put("retentionDays", retentionDays)
        put("smsConsent", smsConsent); put("smsDirect", smsDirect)
        put("dailyEnabled", dailyEnabled); put("dailyTimeMin", dailyTimeMin)
        put("monthlyEnabled", monthlyEnabled); put("monthlyDay", monthlyDay)
        put("monthlyTimeMin", monthlyTimeMin); put("dailyHeader", dailyHeader)
        put("monthlyHeader", monthlyHeader); put("reportNote", reportNote)
        put("lockAfterSec", lockAfterSec); put("idleLockMin", idleLockMin); put("pinMaxAttempts", pinMaxAttempts)
        put("selfProtect", selfProtect)
        put("wifiEnabled", wifiEnabled); put("wifiOnConnect", wifiOnConnect)
        put("wifiOnDisconnect", wifiOnDisconnect); put("wifiSayName", wifiSayName)
        put("wifiVoice", wifiVoice); put("wifiStartMin", wifiStartMin); put("wifiEndMin", wifiEndMin)
        put("wifiConnectMsg", wifiConnectMsg); put("wifiDisconnectMsg", wifiDisconnectMsg)
        put("batteryEnabled", batteryEnabled); put("batteryThreshold", batteryThreshold)
        put("batteryVoice", batteryVoice); put("batteryLowMsg", batteryLowMsg)
        put("batteryOncePerCycle", batteryOncePerCycle); put("batteryCharging", batteryCharging)
        put("battery50", battery50); put("battery80", battery80); put("batteryFull", batteryFull)
        put("batteryTemp", batteryTemp); put("batteryStartMin", batteryStartMin); put("batteryEndMin", batteryEndMin)
        put("captureEnabled", captureEnabled); put("captureThreshold", captureThreshold)
        put("captureNotify", captureNotify); put("captureAutoDelete", captureAutoDelete)
        put("showLogo", showLogo)
        put("taskVoice", taskVoice); put("taskMessage", taskMessage)
        put("cmdEnabled", cmdEnabled); put("cmdReply", cmdReply); put("cmdAllowedOnly", cmdAllowedOnly)
        put("cmdAllowedNumbers", cmdAllowedNumbers); put("blockedNumbers", blockedNumbers); put("cmdTorchMin", cmdTorchMin); put("cmdRingSec", cmdRingSec)
        put("cmdConfigJson", cmdConfigJson)
        put("guardAlert", guardAlert); put("guardAlertNumber", guardAlertNumber); put("guardExtraNumbers", guardExtraNumbers)
        put("simAlertEnabled", simAlertEnabled)
        put("missedLoudEnabled", missedLoudEnabled); put("missedLoudCount", missedLoudCount); put("missedLoudWindowMin", missedLoudWindowMin)
        put("lostMessage", lostMessage); put("lostLocationMin", lostLocationMin)
        put("trackIntervalMin", trackIntervalMin); put("trackHours", trackHours); put("trackNumber", trackNumber)
        put("wrongPinSms", wrongPinSms); put("wrongPinSmsNumber", wrongPinSmsNumber); put("wrongPinSmsAfter", wrongPinSmsAfter)
        put("lowBatLocation", lowBatLocation); put("lowBatLocationLevel", lowBatLocationLevel)
        put("fakeCallerName", fakeCallerName); put("fakeCallerNumber", fakeCallerNumber)
        put("fakeCallDelaySec", fakeCallDelaySec); put("fakeCallLine", fakeCallLine)
        put("callerEnabled", callerEnabled); put("callerMessage", callerMessage); put("callerRepeat", callerRepeat)
        put("callerUnknown", callerUnknown); put("callerWhenSilent", callerWhenSilent); put("callerLowerRing", callerLowerRing)
        put("theftCharger", theftCharger); put("theftMotion", theftMotion); put("theftSensitivity", theftSensitivity)
        put("theftArmSec", theftArmSec); put("theftGraceSec", theftGraceSec); put("theftSms", theftSms)
        put("sosEnabled", sosEnabled); put("sosMessage", sosMessage); put("sosCall", sosCall); put("sosCountdownSec", sosCountdownSec)
        put("safeEnabled", safeEnabled); put("safePlacesJson", safePlacesJson); put("safeCheckMin", safeCheckMin)
        put("safeOnLeave", safeOnLeave); put("safeOnArrive", safeOnArrive); put("safeTellIfOff", safeTellIfOff)
        put("tapBright", tapBright); put("tapBrightCount", tapBrightCount); put("tapBrightSec", tapBrightSec)
        put("tapBrightLevel", tapBrightLevel); put("tapBrightLockScreen", tapBrightLockScreen); put("tapBrightToggle", tapBrightToggle)
    }

    companion object {
        const val GENDER_ANY = "any"
        const val GENDER_MALE = "male"
        const val GENDER_FEMALE = "female"
        const val CALLER_UNKNOWN_SKIP = "skip"       // stay quiet
        const val CALLER_UNKNOWN_SAY = "say"         // "Unknown number"
        const val CALLER_UNKNOWN_DIGITS = "digits"   // read the number out
        val CAPTURE_THRESHOLDS = listOf(3, 5, 10)

        /** Last 10 digits: numbers with and without the country code compare equal. */
        fun numberKey(n: String): String = n.filter(Char::isDigit).takeLast(10)

        fun sameNumber(a: String, b: String): Boolean = numberKey(a).let { it.isNotEmpty() && it == numberKey(b) }

        /** Splits a comma/semicolon/newline list into cleaned numbers, de-duplicated by [numberKey]. */
        fun parseNumbers(raw: String): List<String> =
            raw.split(',', ';', '\n')
                .map { n -> n.filter { it.isDigit() || it == '+' } }
                .filter { it.any(Char::isDigit) }
                .distinctBy(::numberKey)

        fun fromJson(j: JSONObject): AppSettings {
            val d = AppSettings()
            return AppSettings(
                userName = j.optString("userName", d.userName),
                userSurname = j.optString("userSurname", d.userSurname),
                dobMillis = j.optLong("dobMillis", d.dobMillis),
                appLockEnabled = j.optBoolean("appLockEnabled", d.appLockEnabled),
                lockedPackages = j.optString("lockedPackages", d.lockedPackages),
                appLockGraceSec = j.optInt("appLockGraceSec", d.appLockGraceSec).coerceIn(0, 3600),
                birthdayEnabled = j.optBoolean("birthdayEnabled", d.birthdayEnabled),
                birthdayVoice = j.optBoolean("birthdayVoice", d.birthdayVoice),
                birthdayTimeMin = j.optInt("birthdayTimeMin", d.birthdayTimeMin).coerceIn(0, 24 * 60 - 1),
                birthdayMessage = j.optString("birthdayMessage", d.birthdayMessage),
                clockEnabled = j.optBoolean("clockEnabled", d.clockEnabled),
                clockIntervalMin = j.optInt("clockIntervalMin", d.clockIntervalMin).coerceIn(1, 24 * 60),
                clockStartMin = j.optInt("clockStartMin", d.clockStartMin).coerceIn(0, 24 * 60 - 1),
                clockEndMin = j.optInt("clockEndMin", d.clockEndMin).coerceIn(0, 24 * 60 - 1),
                fullHoursOnly = j.optBoolean("fullHoursOnly", d.fullHoursOnly),
                greetingsEnabled = j.optBoolean("greetingsEnabled", d.greetingsEnabled),
                timeEnabled = j.optBoolean("timeEnabled", d.timeEnabled),
                greetMorning = j.optString("greetMorning", d.greetMorning),
                greetAfternoon = j.optString("greetAfternoon", d.greetAfternoon),
                greetEvening = j.optString("greetEvening", d.greetEvening),
                greetNight = j.optString("greetNight", d.greetNight),
                voiceGender = j.optString("voiceGender", d.voiceGender),
                voiceName = j.optString("voiceName", d.voiceName),
                languageTag = j.optString("languageTag", d.languageTag),
                speechRate = j.optDouble("speechRate", d.speechRate.toDouble()).toFloat().coerceIn(0.3f, 3f),
                speechPitch = j.optDouble("speechPitch", d.speechPitch.toDouble()).toFloat().coerceIn(0.3f, 3f),
                usageEnabled = j.optBoolean("usageEnabled", d.usageEnabled),
                usageThresholdMin = j.optInt("usageThresholdMin", d.usageThresholdMin).coerceIn(1, 24 * 60),
                usageMessage = j.optString("usageMessage", d.usageMessage),
                usageVoice = j.optBoolean("usageVoice", d.usageVoice),
                usageRepeatMin = j.optInt("usageRepeatMin", d.usageRepeatMin).coerceIn(1, 120),
                usageStartMin = j.optInt("usageStartMin", d.usageStartMin).coerceIn(0, 24 * 60),
                usageEndMin = j.optInt("usageEndMin", d.usageEndMin).coerceIn(0, 24 * 60),
                alertSoundUri = j.optString("alertSoundUri", d.alertSoundUri),
                locationEnabled = j.optBoolean("locationEnabled", d.locationEnabled),
                locationIntervalMin = j.optInt("locationIntervalMin", d.locationIntervalMin).coerceIn(1, 24 * 60),
                retentionDays = j.optInt("retentionDays", d.retentionDays).coerceAtLeast(0),
                smsConsent = j.optBoolean("smsConsent", d.smsConsent),
                smsDirect = j.optBoolean("smsDirect", d.smsDirect),
                dailyEnabled = j.optBoolean("dailyEnabled", d.dailyEnabled),
                dailyTimeMin = j.optInt("dailyTimeMin", d.dailyTimeMin).coerceIn(0, 24 * 60 - 1),
                monthlyEnabled = j.optBoolean("monthlyEnabled", d.monthlyEnabled),
                monthlyDay = j.optInt("monthlyDay", d.monthlyDay).coerceIn(1, 31),
                monthlyTimeMin = j.optInt("monthlyTimeMin", d.monthlyTimeMin).coerceIn(0, 24 * 60 - 1),
                dailyHeader = j.optString("dailyHeader", d.dailyHeader),
                monthlyHeader = j.optString("monthlyHeader", d.monthlyHeader),
                reportNote = j.optString("reportNote", d.reportNote),
                lockAfterSec = j.optInt("lockAfterSec", d.lockAfterSec).coerceAtLeast(0),
                idleLockMin = j.optInt("idleLockMin", d.idleLockMin).coerceAtLeast(0),
                pinMaxAttempts = j.optInt("pinMaxAttempts", d.pinMaxAttempts).let { if (it <= 0) 0 else it.coerceIn(3, 50) },
                selfProtect = j.optBoolean("selfProtect", d.selfProtect),
                wifiEnabled = j.optBoolean("wifiEnabled", d.wifiEnabled),
                wifiOnConnect = j.optBoolean("wifiOnConnect", d.wifiOnConnect),
                wifiOnDisconnect = j.optBoolean("wifiOnDisconnect", d.wifiOnDisconnect),
                wifiSayName = j.optBoolean("wifiSayName", d.wifiSayName),
                wifiVoice = j.optBoolean("wifiVoice", d.wifiVoice),
                wifiStartMin = j.optInt("wifiStartMin", d.wifiStartMin).coerceIn(0, 24 * 60 - 1),
                wifiEndMin = j.optInt("wifiEndMin", d.wifiEndMin).coerceIn(0, 24 * 60 - 1),
                wifiConnectMsg = j.optString("wifiConnectMsg", d.wifiConnectMsg),
                wifiDisconnectMsg = j.optString("wifiDisconnectMsg", d.wifiDisconnectMsg),
                batteryEnabled = j.optBoolean("batteryEnabled", d.batteryEnabled),
                batteryThreshold = j.optInt("batteryThreshold", d.batteryThreshold).coerceIn(5, 50),
                batteryVoice = j.optBoolean("batteryVoice", d.batteryVoice),
                batteryLowMsg = j.optString("batteryLowMsg", d.batteryLowMsg),
                batteryOncePerCycle = j.optBoolean("batteryOncePerCycle", d.batteryOncePerCycle),
                batteryCharging = j.optBoolean("batteryCharging", d.batteryCharging),
                battery50 = j.optBoolean("battery50", d.battery50),
                battery80 = j.optBoolean("battery80", d.battery80),
                batteryFull = j.optBoolean("batteryFull", d.batteryFull),
                batteryTemp = j.optBoolean("batteryTemp", d.batteryTemp),
                batteryStartMin = j.optInt("batteryStartMin", d.batteryStartMin).coerceIn(0, 24 * 60 - 1),
                batteryEndMin = j.optInt("batteryEndMin", d.batteryEndMin).coerceIn(0, 24 * 60 - 1),
                captureEnabled = j.optBoolean("captureEnabled", d.captureEnabled),
                captureThreshold = j.optInt("captureThreshold", d.captureThreshold).let { if (it in CAPTURE_THRESHOLDS) it else d.captureThreshold },
                captureNotify = j.optBoolean("captureNotify", d.captureNotify),
                captureAutoDelete = j.optBoolean("captureAutoDelete", d.captureAutoDelete),
                showLogo = j.optBoolean("showLogo", d.showLogo),
                taskVoice = j.optBoolean("taskVoice", d.taskVoice),
                taskMessage = j.optString("taskMessage", d.taskMessage),
                cmdEnabled = j.optBoolean("cmdEnabled", d.cmdEnabled),
                cmdReply = j.optBoolean("cmdReply", d.cmdReply),
                cmdAllowedOnly = j.optBoolean("cmdAllowedOnly", d.cmdAllowedOnly),
                cmdAllowedNumbers = j.optString("cmdAllowedNumbers", d.cmdAllowedNumbers),
                blockedNumbers = j.optString("blockedNumbers", d.blockedNumbers),
                cmdTorchMin = j.optInt("cmdTorchMin", d.cmdTorchMin).coerceIn(1, 60),
                cmdRingSec = j.optInt("cmdRingSec", d.cmdRingSec).coerceIn(10, 300),
                cmdConfigJson = j.optString("cmdConfigJson", d.cmdConfigJson),
                guardAlert = j.optBoolean("guardAlert", d.guardAlert),
                guardAlertNumber = j.optString("guardAlertNumber", d.guardAlertNumber),
                guardExtraNumbers = j.optString("guardExtraNumbers", d.guardExtraNumbers),
                simAlertEnabled = j.optBoolean("simAlertEnabled", d.simAlertEnabled),
                missedLoudEnabled = j.optBoolean("missedLoudEnabled", d.missedLoudEnabled),
                missedLoudCount = j.optInt("missedLoudCount", d.missedLoudCount).coerceIn(1, 10),
                missedLoudWindowMin = j.optInt("missedLoudWindowMin", d.missedLoudWindowMin).coerceIn(1, 24 * 60),
                lostMessage = j.optString("lostMessage", d.lostMessage),
                lostLocationMin = j.optInt("lostLocationMin", d.lostLocationMin).coerceIn(5, 120),
                trackIntervalMin = j.optInt("trackIntervalMin", d.trackIntervalMin).coerceIn(5, 120),
                trackHours = j.optInt("trackHours", d.trackHours).coerceIn(1, 24),
                trackNumber = j.optString("trackNumber", d.trackNumber),
                wrongPinSms = j.optBoolean("wrongPinSms", d.wrongPinSms),
                wrongPinSmsNumber = j.optString("wrongPinSmsNumber", d.wrongPinSmsNumber),
                wrongPinSmsAfter = j.optInt("wrongPinSmsAfter", d.wrongPinSmsAfter).coerceIn(1, 10),
                lowBatLocation = j.optBoolean("lowBatLocation", d.lowBatLocation),
                lowBatLocationLevel = j.optInt("lowBatLocationLevel", d.lowBatLocationLevel).coerceIn(2, 20),
                fakeCallerName = j.optString("fakeCallerName", d.fakeCallerName),
                fakeCallerNumber = j.optString("fakeCallerNumber", d.fakeCallerNumber),
                fakeCallDelaySec = j.optInt("fakeCallDelaySec", d.fakeCallDelaySec).coerceIn(0, 3600),
                fakeCallLine = j.optString("fakeCallLine", d.fakeCallLine),
                callerEnabled = j.optBoolean("callerEnabled", d.callerEnabled),
                callerMessage = j.optString("callerMessage", d.callerMessage),
                callerRepeat = j.optInt("callerRepeat", d.callerRepeat).coerceIn(1, 5),
                callerUnknown = j.optString("callerUnknown", d.callerUnknown),
                callerWhenSilent = j.optBoolean("callerWhenSilent", d.callerWhenSilent),
                callerLowerRing = j.optBoolean("callerLowerRing", d.callerLowerRing),
                theftCharger = j.optBoolean("theftCharger", d.theftCharger),
                theftMotion = j.optBoolean("theftMotion", d.theftMotion),
                theftSensitivity = j.optInt("theftSensitivity", d.theftSensitivity).coerceIn(1, 3),
                theftArmSec = j.optInt("theftArmSec", d.theftArmSec).coerceIn(3, 120),
                theftGraceSec = j.optInt("theftGraceSec", d.theftGraceSec).coerceIn(0, 60),
                theftSms = j.optBoolean("theftSms", d.theftSms),
                sosEnabled = j.optBoolean("sosEnabled", d.sosEnabled),
                sosMessage = j.optString("sosMessage", d.sosMessage),
                sosCall = j.optBoolean("sosCall", d.sosCall),
                sosCountdownSec = j.optInt("sosCountdownSec", d.sosCountdownSec).coerceIn(0, 30),
                safeEnabled = j.optBoolean("safeEnabled", d.safeEnabled),
                safePlacesJson = j.optString("safePlacesJson", d.safePlacesJson),
                safeCheckMin = j.optInt("safeCheckMin", d.safeCheckMin).coerceIn(5, 120),
                safeOnLeave = j.optBoolean("safeOnLeave", d.safeOnLeave),
                safeOnArrive = j.optBoolean("safeOnArrive", d.safeOnArrive),
                safeTellIfOff = j.optBoolean("safeTellIfOff", d.safeTellIfOff),
                tapBright = j.optBoolean("tapBright", d.tapBright),
                tapBrightCount = j.optInt("tapBrightCount", d.tapBrightCount).coerceIn(3, 10),
                tapBrightSec = j.optInt("tapBrightSec", d.tapBrightSec).coerceIn(1, 5),
                tapBrightLevel = j.optInt("tapBrightLevel", d.tapBrightLevel).coerceIn(10, 100),
                tapBrightLockScreen = j.optBoolean("tapBrightLockScreen", d.tapBrightLockScreen),
                tapBrightToggle = j.optBoolean("tapBrightToggle", d.tapBrightToggle),
            )
        }
    }
}

/** Persists [AppSettings] as one JSON blob in SharedPreferences and exposes it as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow.asStateFlow()
    val value: AppSettings get() = _flow.value

    private fun load(): AppSettings = prefs.getString(KEY, null)
        ?.let { runCatching { AppSettings.fromJson(JSONObject(it)) }.getOrNull() }
        ?: AppSettings()

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        _flow.update(transform)
        prefs.edit().putString(KEY, _flow.value.toJson().toString()).commit()
        return _flow.value
    }

    private companion object { const val KEY = "settings_json" }
}

/**
 * Small runtime state (not part of backups): scheduler bookkeeping, last statuses.
 * Kept separate from settings so a restore never imports stale runtime state.
 */
class RuntimeState(context: Context) {
    val prefs = context.getSharedPreferences("runtime", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    /** Bumped on every write so the UI can observe changes. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun long(key: String, def: Long = 0L) = prefs.getLong(key, def)
    fun int(key: String, def: Int = 0) = prefs.getInt(key, def)
    fun bool(key: String, def: Boolean = false) = prefs.getBoolean(key, def)
    fun string(key: String, def: String = "") = prefs.getString(key, def) ?: def

    fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).commit()
        _version.update { it + 1 }
    }

    companion object {
        const val NEXT_ANNOUNCE_AT = "next_announce_at"
        const val CLOCK_EXACT_OK = "clock_exact_ok"

        const val USAGE_BASELINE = "usage_baseline"
        const val USAGE_NEXT_LIMIT_MIN = "usage_next_limit_min"
        const val USAGE_REMINDER_ACTIVE = "usage_reminder_active"
        const val USAGE_NEXT_CHECK_AT = "usage_next_check_at"
        const val USAGE_LAST_FIRED_AT = "usage_last_fired_at"
        const val USAGE_ALERT_CHANNEL_VER = "usage_alert_channel_ver"

        const val LOC_LAST_ATTEMPT_AT = "loc_last_attempt_at"
        const val LOC_LAST_STATUS = "loc_last_status"

        const val DAILY_LAST_AT = "daily_last_at"
        const val DAILY_LAST_STATUS = "daily_last_status"
        const val MONTHLY_LAST_AT = "monthly_last_at"
        const val MONTHLY_LAST_STATUS = "monthly_last_status"
        const val SMS_LAST_RESULT = "sms_last_result"

        const val PERM_WARNED_PREFIX = "perm_warned_"

        const val WIFI_STATE = "wifi_state"              // "" (unknown), "on:<ssid>", "off"
        const val WIFI_LAST_EVENT = "wifi_last_event"
        const val WIFI_LAST_EVENT_AT = "wifi_last_event_at"

        const val BAT_KNOWN = "bat_known"
        const val BAT_PLUGGED = "bat_plugged"
        const val BAT_LOW_DONE = "bat_low_done"
        const val BAT_LOW_LEVEL = "bat_low_level"
        const val BAT_50_DONE = "bat_50_done"
        const val BAT_80_DONE = "bat_80_done"
        const val BAT_FULL_DONE = "bat_full_done"
        const val BAT_TEMP_DONE = "bat_temp_done"
        const val BAT_LAST_EVENT = "bat_last_event"
        const val BAT_LAST_EVENT_AT = "bat_last_event_at"

        const val CLEAN_LAST_AT = "clean_last_at"
        const val CLEAN_LAST_FREED = "clean_last_freed"

        /** Time of the last successful unlock; failed attempts after it are shown once after unlocking. */
        const val SEC_SEEN_UNTIL = "sec_seen_until"

        const val CMD_LOG = "cmd_log"                     // JSON array, newest first, max 50
        const val CMD_FAILS_PREFIX = "cmd_fails_"         // + sender digits
        const val CMD_BLOCK_PREFIX = "cmd_block_until_"   // + sender digits

        const val SIM_FINGERPRINT = "sim_fingerprint"     // authorised SIM(s) signature
        const val LOST_ACTIVE = "lost_active"             // lost mode currently on
        const val LOST_MSG = "lost_msg"                   // message sent with "lost <message>", "" = the saved one
        const val LOST_TO = "lost_to"                     // number receiving the lost-mode location SMS
        const val LOST_SENT = "lost_sent"                 // location SMS sent in this lost session
        const val SMS_ALARM_AT = "sms_alarm_at"           // epoch ms of the alarm set by SMS, 0 = none
        const val TRACK_UNTIL = "track_until"             // epoch ms when live tracking ends, 0 = off
        const val TRACK_INTERVAL = "track_interval_min"
        const val TRACK_TO = "track_to"                   // number receiving the tracking SMS
        const val TRACK_SENT = "track_sent"               // location SMS sent in this session
        const val WRONG_PIN_SMS_AT = "wrong_pin_sms_at"   // last wrong-PIN alert SMS (throttle)
        const val LOW_BAT_SENT = "low_bat_loc_sent"       // low-battery location sent this discharge

        const val CALL_RING_AT = "call_ring_at"           // when the current incoming call began ringing, 0 = none
        const val MISSED_LOUD_AT = "missed_loud_at"       // last time missed calls made the phone loud
        const val CALLER_RING_VOLUME = "caller_ring_volume"   // ring volume to put back after speaking a caller's name, -1 = none
        const val THEFT_ARMED = "theft_armed"
        const val THEFT_REASON = "theft_reason"           // why the anti-theft alarm went off, "" = it has not
        const val SAFE_STATES = "safe_states"             // JSON: place id -> SafeZone.State name
        const val SAFE_NEXT_AT = "safe_next_at"
        const val SAFE_STATUS = "safe_status"
        const val SAFE_OFF_COUNT = "safe_off_count"       // checks in a row that were impossible (location off / not permitted)
        const val BRIGHT_OLD_MODE = "bright_old_mode"
        const val BRIGHT_OLD_VALUE = "bright_old_value"
        const val VIDEO_ALERT_NAME = "video_alert_name"       // name of the video alert now showing, "" = none

        const val BIRTHDAY_LAST_YEAR = "birthday_last_year"   // year the birthday was last greeted
        const val PROFILE_DONE = "profile_done"               // first-run profile captured
    }
}
