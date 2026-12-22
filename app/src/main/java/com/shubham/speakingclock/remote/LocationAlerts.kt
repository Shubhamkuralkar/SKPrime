package com.shubham.speakingclock.remote

import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.Context
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Location text for alert SMS: a fresh fix, else the last recorded one (dated), never a guess. */
object LocationSms {
    suspend fun text(c: Context, fromBackground: Boolean = true): String {
        val (loc, failure) = withTimeoutOrNull(40_000) { LocationRecorder.fixOnly(c, fromBackground) } ?: (null to "no fix within 40 s")
        if (loc != null) {
            val acc = if (loc.hasAccuracy()) String.format(Locale.US, " ±%.0f m", loc.accuracy) else ""
            return LocationRecord.link(loc.latitude, loc.longitude) + acc
        }
        val last = runCatching { Graph.db(c).locations().last() }.getOrNull()
        return "current location unavailable ($failure)" +
            (last?.let { "; last recorded ${it.date} ${it.time}: ${it.mapsLink}" } ?: "")
    }

    fun send(c: Context, number: String, text: String, label: String): Boolean =
        SmsSender.sendDirect(c, listOf(Recipient(name = "", phone = number)), text, label) > 0

    /** Sends one text to every number (used to broadcast alerts to all trusted numbers). */
    fun sendAll(c: Context, numbers: List<String>, text: String, label: String): Boolean {
        val recipients = numbers.filter { it.isNotBlank() }.map { Recipient(name = "", phone = it) }
        return recipients.isNotEmpty() && SmsSender.sendDirect(c, recipients, text, label) > 0
    }
}

/**
 * Texts the wrong-PIN alert number (or the trusted number) when the S-Prime PIN or the phone's
 * own lock screen is entered wrongly [com.shubham.speakingclock.data.AppSettings.wrongPinSmsAfter]
 * times. At most one SMS per 10 minutes, so repeated guessing does not flood the owner.
 */
object WrongPinAlert {
    const val SRC_APP = "S-Prime PIN"
    const val SRC_PHONE = "phone screen-lock"
    private const val THROTTLE_MS = 10 * 60_000L

    /** Where wrong-PIN alerts go: the dedicated number if set, otherwise all trusted numbers. */
    fun numbers(c: Context): List<String> = Graph.settings(c).value.let { s ->
        s.wrongPinSmsNumber.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: s.trustedNumbers()
    }

    /** Whether the phone lock screen reports wrong attempts (device admin with the watch-login policy). */
    fun watchesPhoneLock(c: Context): Boolean = runCatching {
        val dpm = c.getSystemService(DevicePolicyManager::class.java)
        val admin = CommandExecutor.adminComponent(c)
        dpm.isAdminActive(admin) && dpm.hasGrantedPolicy(admin, DeviceAdminInfo.USES_POLICY_WATCH_LOGIN)
    }.getOrDefault(false)

    suspend fun onWrong(c: Context, failedCount: Int, source: String) {
        val s = Graph.settings(c).value
        val numbers = numbers(c)
        if (!s.wrongPinSms || numbers.isEmpty() || failedCount < s.wrongPinSmsAfter || !SmsSender.canSendDirect(c)) return
        val rt = Graph.runtime(c)
        val now = System.currentTimeMillis()
        if (now - rt.long(RuntimeState.WRONG_PIN_SMS_AT) < THROTTLE_MS) return
        rt.edit { putLong(RuntimeState.WRONG_PIN_SMS_AT, now) }
        val text = "S-Prime alert: $failedCount wrong $source attempt(s) on ${s.userName}'s phone at " +
            "${TimeUtil.formatDateTime(now)}. Location: ${LocationSms.text(c)}"
        LocationSms.sendAll(c, numbers, text, "Wrong PIN alert")
    }
}

/**
 * Sends the trusted number one location SMS per discharge when the battery falls to the chosen
 * level, so the phone's last position is known if it switches off. Re-armed after charging.
 */
object LowBatteryAlert {
    suspend fun check(c: Context, b: DeviceStatus.Battery) {
        val s = Graph.settings(c).value
        if (!s.lowBatLocation) return
        val rt = Graph.runtime(c)
        val sent = rt.bool(RuntimeState.LOW_BAT_SENT)
        if (b.plugged || b.level > s.lowBatLocationLevel + 5) {
            if (sent) rt.edit { putBoolean(RuntimeState.LOW_BAT_SENT, false) }
            return
        }
        if (sent || b.level > s.lowBatLocationLevel) return
        val numbers = s.trustedNumbers()
        if (numbers.isEmpty() || !SmsSender.canSendDirect(c)) return
        rt.edit { putBoolean(RuntimeState.LOW_BAT_SENT, true) }
        val text = "S-Prime: battery at ${b.level}% on ${s.userName}'s phone " +
            "(${TimeUtil.formatDateTime(System.currentTimeMillis())}); it may switch off soon. Location: ${LocationSms.text(c)}"
        LocationSms.sendAll(c, numbers, text, "Low-battery location")
    }
}
