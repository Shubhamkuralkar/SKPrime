package com.shubham.speakingclock.remote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.system.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Receives incoming SMS (RECEIVE_SMS) and acts only on messages that
 * 1) match an enabled command, 2) come from a number that is not blocked and is allowed (if that option is on),
 * 3) end with the correct security key. Ordinary messages are ignored and never stored.
 */
class SmsCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val s = Graph.settings(context).value
        if (!s.cmdEnabled) return
        val messages = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        // Long SMS arrive in parts: join them per sender.
        val bySender = messages.filterNotNull().groupBy { it.originatingAddress.orEmpty() }
            .mapValues { (_, parts) -> parts.joinToString("") { it.messageBody.orEmpty() } }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Stay inside the broadcast time budget; "where" may wait up to ~50 s for a GPS fix.
                withTimeoutOrNull(55_000) { bySender.forEach { (from, body) -> handle(context, from, body) } }
            } finally { pending.finish() }
        }
    }

    companion object {
        private const val MAX_FAILS = 5
        private const val BLOCK_MS = 30 * 60_000L

        suspend fun handle(context: Context, from: String, body: String) {
            val s = Graph.settings(context).value
            val parsed = Commands.parse(s, body)
            val (key, label) = when (parsed) {
                is Commands.Parsed.Command -> parsed.key to parsed.cmd.title
                is Commands.Parsed.Unsupported -> parsed.key to "${parsed.what} on/off"
                Commands.Parsed.NotACommand -> return
            }
            val rt = Graph.runtime(context)
            val digits = from.filter(Char::isDigit).takeLast(10).ifEmpty { from }

            if (s.isBlocked(from)) { log(context, from, label, "Ignored – number is on your blocked list"); return }
            if (s.cmdAllowedOnly && s.allowedNumbers().none { Commands.sameNumber(it, from) }) {
                log(context, from, label, "Ignored – number not in the allowed list"); return
            }
            val blockedUntil = rt.long(RuntimeState.CMD_BLOCK_PREFIX + digits)
            if (blockedUntil > System.currentTimeMillis()) { log(context, from, label, "Ignored – number blocked after wrong keys"); return }

            val keyStore = CommandKey(context)
            if (!keyStore.isSet() || !keyStore.matches(key)) {
                val fails = rt.int(RuntimeState.CMD_FAILS_PREFIX + digits) + 1
                if (fails >= MAX_FAILS) {
                    rt.edit {
                        putInt(RuntimeState.CMD_FAILS_PREFIX + digits, 0)
                        putLong(RuntimeState.CMD_BLOCK_PREFIX + digits, System.currentTimeMillis() + BLOCK_MS)
                    }
                    notify(context, "SMS commands: $from blocked", "$MAX_FAILS wrong security keys from $from. Commands from this number are ignored for 30 minutes.")
                } else rt.edit { putInt(RuntimeState.CMD_FAILS_PREFIX + digits, fails) }
                // No reply on a wrong key: the sender learns nothing about the phone.
                log(context, from, label, "Rejected – wrong security key ($fails/$MAX_FAILS)"); return
            }
            rt.edit { putInt(RuntimeState.CMD_FAILS_PREFIX + digits, 0) }

            val result = when (parsed) {
                is Commands.Parsed.Unsupported ->
                    "Not possible: Android does not allow apps to switch ${parsed.what} on or off (system-only permission)."
                is Commands.Parsed.Command ->
                    if (!Commands.conf(s, parsed.cmd).enabled) "${parsed.cmd.title}: this command is turned off in S-Prime."
                    else CommandExecutor.run(context, parsed.cmd, parsed.arg, from)
                Commands.Parsed.NotACommand -> return
            }
            Log.i("S-Prime", "SMS command from $from: $label -> $result")
            log(context, from, label, result)
            // Every executed command is shown on the phone (location replies in particular are never silent).
            notify(context, "SMS command: $label", "From $from – $result")
            // Questions ("status", "network", "where", …) always reply; other replies follow the toggle.
            val alwaysReply = (parsed as? Commands.Parsed.Command)?.cmd in setOf(Cmd.APP_LIST, Cmd.STATUS, Cmd.NETWORK, Cmd.WHERE,
                Cmd.HELP, Cmd.BATTERY, Cmd.CONTACT, Cmd.MISSED, Cmd.DATA_USAGE, Cmd.RECORD, Cmd.SET_KEY)
            if ((s.cmdReply || alwaysReply) && SmsSender.canSendDirect(context)) {
                SmsSender.sendDirect(context, listOf(Recipient(name = "", phone = from)), "S-Prime: $result", "Command reply")
            }
        }

        private fun notify(context: Context, title: String, text: String) =
            Notifications.post(context, Notifications.ID_REMOTE_EVENT + (System.currentTimeMillis() % 50).toInt(),
                Notifications.simple(context, Notifications.CH_REMOTE, title, text, "commands"))

        @Synchronized
        private fun log(context: Context, from: String, command: String, result: String) {
            val rt = Graph.runtime(context)
            val old = runCatching { JSONArray(rt.string(RuntimeState.CMD_LOG, "[]")) }.getOrDefault(JSONArray())
            val next = JSONArray().put(JSONObject().put("t", System.currentTimeMillis()).put("from", from)
                .put("cmd", command).put("result", result))
            for (i in 0 until minOf(old.length(), 49)) next.put(old.get(i))
            rt.edit { putString(RuntimeState.CMD_LOG, next.toString()) }
        }
    }
}
