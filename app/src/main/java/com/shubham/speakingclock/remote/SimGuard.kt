package com.shubham.speakingclock.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil

/**
 * Detects a SIM change by fingerprinting the active SIM(s) and comparing with the authorised one.
 * Android reserves the SIM serial (ICCID) for system apps, so the fingerprint uses what a normal
 * app may read: carrier name, operator (MCC/MNC), subscription id and the last digits of the number
 * when available. A same-carrier swap may therefore go unnoticed; the UI says so.
 */
object SimGuard {

    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    /** Signature of the SIM(s) currently in the phone, or "" when unreadable, "no-sim" when empty. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")   // SubscriptionInfo.getNumber() — best-effort; often empty, used only for the last 4 digits
    fun fingerprint(c: Context): String {
        if (!hasPermission(c) || !c.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return ""
        val sm = c.getSystemService(SubscriptionManager::class.java) ?: return ""
        val subs = try { sm.activeSubscriptionInfoList } catch (_: SecurityException) { null }
        if (subs == null) {
            // Fall back to the single-SIM operator when the subscription list is unavailable.
            val tm = c.getSystemService(TelephonyManager::class.java)
            val op = tm?.simOperator.orEmpty()
            return if (op.isBlank()) "" else "op:$op:${tm?.simOperatorName.orEmpty()}"
        }
        if (subs.isEmpty()) return "no-sim"
        return subs.sortedBy { it.simSlotIndex }.joinToString("; ") { s ->
            val num = runCatching { s.number }.getOrNull()?.takeLast(4).orEmpty()
            "slot${s.simSlotIndex}:${s.carrierName}:${s.subscriptionId}:$num"
        }
    }

    /** Human description of the current SIM(s) for the alert and the UI. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun describe(c: Context): String {
        if (!hasPermission(c)) return "needs phone permission"
        val sm = c.getSystemService(SubscriptionManager::class.java)
        val subs = try { sm?.activeSubscriptionInfoList } catch (_: SecurityException) { null }
        if (subs.isNullOrEmpty()) return "no SIM"
        return subs.joinToString("; ") { s ->
            val num = runCatching { s.number }.getOrNull()?.takeLast(4)?.let { " •••$it" }.orEmpty()
            "${s.carrierName}$num"
        }
    }

    /** Stores the current SIM as the authorised one (called when the user enables the alert). */
    fun authoriseCurrent(c: Context) =
        Graph.runtime(c).edit { putString(RuntimeState.SIM_FINGERPRINT, fingerprint(c)) }

    /**
     * Compares the current SIM with the authorised one. On a real change: notifies and (if a trusted
     * number and Send SMS are set) texts it with the new SIM and last recorded location. Updates the
     * stored fingerprint so each change alerts once. Runs on boot and app resume.
     */
    fun check(c: Context) {
        val s = Graph.settings(c).value
        if (!s.simAlertEnabled || !hasPermission(c)) return
        val rt = Graph.runtime(c)
        val current = fingerprint(c)
        if (current.isBlank() || current == "no-sim") return      // SIM not ready yet after boot
        val authorised = rt.string(RuntimeState.SIM_FINGERPRINT)
        if (authorised.isBlank()) { rt.edit { putString(RuntimeState.SIM_FINGERPRINT, current) }; return }
        if (current == authorised) return

        rt.edit { putString(RuntimeState.SIM_FINGERPRINT, current) }   // alert once per change
        Notifications.post(c, Notifications.ID_STATUS_BASE + 96,
            Notifications.simple(c, Notifications.CH_SECURITY, "SIM card changed",
                "A different SIM is now in this phone (${describe(c)}). If this wasn't you, the phone may be stolen.", "safety"))
        val numbers = s.trustedNumbers()
        if (!s.guardAlert || numbers.isEmpty() || !SmsSender.canSendDirect(c)) return
        val last = runCatching { kotlinx.coroutines.runBlocking { Graph.db(c).locations().last() } }.getOrNull()
        val text = "S-Prime alert: the SIM in ${s.userName}'s phone was changed at " +
            "${TimeUtil.formatDateTime(System.currentTimeMillis())}. New SIM: ${describe(c)}." +
            (last?.let { " Last recorded location (${it.date} ${it.time}): ${it.mapsLink}" } ?: "")
        SmsSender.sendDirect(c, numbers.map { Recipient(name = "Trusted number", phone = it) }, text, "SIM alert")
    }
}
