package com.shubham.speakingclock.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.util.TimeUtil

object SmsSender {

    fun canSendDirect(context: Context) = Perms.hasTelephony(context) && Perms.sms(context)

    /** Opens the user's SMS app with recipients and text pre-filled — the user reviews and taps send. */
    fun composeIntent(numbers: List<String>, text: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + numbers.joinToString(";") { Uri.encode(it) }))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Sends directly via SmsManager (requires SEND_SMS and telephony). Delivery results are
     * reported asynchronously to [SmsResultReceiver]. Returns the number of recipients attempted.
     */
    fun sendDirect(context: Context, recipients: List<Recipient>, text: String, label: String): Int {
        if (!canSendDirect(context)) return 0
        val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
        val parts = sms.divideMessage(text)
        var attempted = 0
        recipients.forEachIndexed { idx, r ->
            val sent = PendingIntent.getBroadcast(context, (label.hashCode() * 31 + idx),
                Intent(context, SmsResultReceiver::class.java)
                    .putExtra("to", r.name.ifBlank { r.phone }).putExtra("label", label),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val sentIntents = ArrayList<PendingIntent?>(parts.size).apply {
                repeat(parts.size) { add(if (it == parts.size - 1) sent else null) }
            }
            try {
                sms.sendMultipartTextMessage(r.phone, null, parts, sentIntents, null)
                attempted++
            } catch (e: Exception) {
                record(context, "$label to ${r.name.ifBlank { r.phone }}: failed (${e.javaClass.simpleName})")
            }
        }
        return attempted
    }

    fun record(context: Context, text: String) = Graph.runtime(context).edit {
        putString(RuntimeState.SMS_LAST_RESULT, "${TimeUtil.formatDateTime(System.currentTimeMillis())}: $text")
    }

    fun normalize(phone: String): String = phone.filter { it.isDigit() || it == '+' }
    fun isValid(phone: String): Boolean {
        val n = normalize(phone)
        val digits = n.count { it.isDigit() }
        return digits in 3..15 && n.lastIndexOf('+') <= 0
    }
}

class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val to = intent.getStringExtra("to") ?: "?"
        val label = intent.getStringExtra("label") ?: "SMS"
        val result = when (resultCode) {
            Activity.RESULT_OK -> "sent"
            SmsManager.RESULT_ERROR_NO_SERVICE -> "failed (no service)"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "failed (radio off / airplane mode)"
            SmsManager.RESULT_ERROR_NULL_PDU -> "failed (null PDU)"
            else -> "failed (error $resultCode)"
        }
        SmsSender.record(context, "$label to $to: $result")
    }
}
