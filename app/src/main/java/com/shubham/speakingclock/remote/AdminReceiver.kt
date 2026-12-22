package com.shubham.speakingclock.remote

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.util.Log
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Device admin with the "lock screen" and "watch login" policies (the latter only reports wrong
 * screen-lock attempts for the optional SMS alert). While it is active Android refuses to
 * uninstall S-Prime; the admin must first be turned off in Settings › Security › Device admin
 * apps (which requires getting past the phone's own screen lock). Android does not let any app
 * require its own password for that step, so S-Prime warns and sends an alert SMS instead.
 */
class AdminReceiver : DeviceAdminReceiver() {

    /** Wrong phone screen-lock PIN/pattern (needs the watch-login policy, granted when protection is turned on). */
    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        val count = runCatching { context.getSystemService(DevicePolicyManager::class.java).currentFailedPasswordAttempts }.getOrDefault(1)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { withTimeoutOrNull(50_000) { WrongPinAlert.onWrong(context, count, WrongPinAlert.SRC_PHONE) } }
            finally { pending.finish() }
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Turning this off lets S-Prime be uninstalled and disables the SMS \"lock\" command." +
            if (Graph.settings(context).value.guardAlert) " An alert SMS will be sent to the owner's trusted number." else ""

    override fun onDisabled(context: Context, intent: Intent) {
        val s = Graph.settings(context).value
        Notifications.post(context, Notifications.ID_STATUS_BASE + 97,
            Notifications.simple(context, Notifications.CH_SECURITY, "Uninstall protection turned off",
                "S-Prime can now be uninstalled. Turn protection on again in S-Prime › Security.", "security"))
        val numbers = s.trustedNumbers()
        if (!s.guardAlert || numbers.isEmpty() || !SmsSender.canSendDirect(context)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Last location S-Prime actually recorded (no new fix is faked or guessed).
                val last = Graph.db(context).locations().last()
                val text = "S-Prime alert: uninstall protection was turned off on ${s.userName}'s phone at " +
                    "${TimeUtil.formatDateTime(System.currentTimeMillis())}. If this was not ${s.userName}, the phone may be stolen." +
                    (last?.let { " Last recorded location (${it.date} ${it.time}): ${it.mapsLink}" } ?: "")
                SmsSender.sendDirect(context, numbers.map { Recipient(name = "Trusted number", phone = it) }, text, "Protection alert")
                Log.i("S-Prime", "Protection-off alert sent to ${numbers.size} number(s)")
            } finally { pending.finish() }
        }
    }
}
