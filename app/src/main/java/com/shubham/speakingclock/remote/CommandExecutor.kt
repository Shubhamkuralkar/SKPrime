package com.shubham.speakingclock.remote

import android.Manifest
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.app.usage.NetworkStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telephony.TelephonyManager
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.TaskItem
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.monitor.DeviceStatus
import com.shubham.speakingclock.speech.SpeechService
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.tasks.TaskScheduler
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/**
 * Performs one verified command and returns a short, truthful result (used for the SMS reply,
 * the notification and the history). Only official, documented APIs are used; anything Android
 * refuses is reported as not done.
 */
object CommandExecutor {

    /** Whether the extra permission a command needs is currently available. */
    fun needMet(c: Context, need: Need): Boolean = when (need) {
        Need.NONE -> true
        Need.DND -> c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Need.ADMIN -> c.getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent(c))
        Need.CAMERA -> com.shubham.speakingclock.security.FrontCamera.hasPermission(c)
        Need.CALL -> c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        Need.HANGUP -> Build.VERSION.SDK_INT >= 28 &&
            c.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        Need.CONTACTS -> c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        Need.CALL_LOG -> c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        Need.WRITE_SETTINGS -> Settings.System.canWrite(c)
        Need.SECURE_SETTINGS -> c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        Need.LOCATION -> Perms.anyLocation(c) && Perms.backgroundLocation(c)
        Need.MIC -> c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Need.USAGE_ACCESS -> Perms.usageAccess(c)
    }

    fun adminComponent(c: Context) = ComponentName(c, AdminReceiver::class.java)

    /** [from] is the sender's number (replies such as live tracking go there). */
    suspend fun run(c: Context, cmd: Cmd, arg: String, from: String = ""): String {
        if (!needMet(c, cmd.need)) return "${cmd.title}: not done – needs ${cmd.need.label} on the phone (S-Prime › SMS Commands)."
        val s = Graph.settings(c).value
        return try {
            when (cmd) {
                Cmd.TORCH_ON -> torch(c, true, s.cmdTorchMin)
                Cmd.TORCH_OFF -> torch(c, false, 0)
                Cmd.RING -> if (RemoteService.start(c, RemoteService.ACTION_RING, s.cmdRingSec))
                    "Ringing at full volume for ${s.cmdRingSec} s." else "Ring: Android did not allow it to start."
                Cmd.STOP -> { RemoteService.stop(c); "Stopped ringing and torch." }
                Cmd.VIBRATE -> vibrate(c)
                Cmd.SAY -> if (SpeechService.speak(c, arg)) "Speaking: \"$arg\"" else "Say: Android did not allow speech to start."
                Cmd.VOLUME -> volume(c, arg.toInt())
                Cmd.RINGER_NORMAL -> ringer(c, AudioManager.RINGER_MODE_NORMAL, "normal")
                Cmd.RINGER_LOUD -> loud(c)
                Cmd.RINGER_VIBRATE -> ringer(c, AudioManager.RINGER_MODE_VIBRATE, "vibrate")
                Cmd.RINGER_SILENT -> ringer(c, AudioManager.RINGER_MODE_SILENT, "silent")
                Cmd.DND_ON -> dnd(c, true)
                Cmd.DND_OFF -> dnd(c, false)
                Cmd.WHERE -> where(c)
                Cmd.TRACK -> track(c, arg, from)
                Cmd.STATUS -> status(c)
                Cmd.NETWORK -> network(c)
                Cmd.DATA_USAGE -> dataUsage(c)
                Cmd.RECORD -> record(c, arg)
                Cmd.LOST -> LostMode.start(c, arg, from)
                Cmd.FOUND -> if (LostMode.stop(c)) "Lost mode OFF (ringing stopped, location SMS stopped)." else "Lost mode was not on."
                Cmd.VIDEO_ALERT -> VideoAlert.start(c, arg)
                Cmd.PHOTO -> { Launcher.capturePhoto(c, back = false); "Taking a front photo (screen turns on, camera indicator shows). Open S-Prime to view it." }
                Cmd.PHOTO_BACK -> { Launcher.capturePhoto(c, back = true); "Taking a back photo (screen turns on, camera indicator shows). Open S-Prime to view it." }
                Cmd.FAKECALL -> { Launcher.scheduleFakeCall(c, arg.toIntOrNull() ?: Graph.settings(c).value.fakeCallDelaySec); "Fake call scheduled." }
                Cmd.CALL -> call(c, arg)
                Cmd.HANGUP -> hangUp(c)
                Cmd.ANSWER -> answer(c)
                Cmd.SPEAKER_ON -> speaker(c, true)
                Cmd.SPEAKER_OFF -> speaker(c, false)
                Cmd.CONTACT -> contact(c, arg)
                Cmd.MISSED -> missed(c)
                Cmd.BATTERY -> battery(c)
                Cmd.ALARM -> alarm(arg, c)
                Cmd.REMIND -> remind(c, arg)
                Cmd.LOCK -> { c.getSystemService(DevicePolicyManager::class.java).lockNow(); "Phone locked." }
                Cmd.APP_LOCK -> appLock(c, arg, true)
                Cmd.APP_UNLOCK -> appLock(c, arg, false)
                Cmd.APP_LIST -> appList(c)
                Cmd.BRIGHTNESS -> brightness(c, arg.toInt())
                Cmd.ROTATE_ON -> rotate(c, true)
                Cmd.ROTATE_OFF -> rotate(c, false)
                Cmd.GPS_ON -> gps(c, true)
                Cmd.GPS_OFF -> gps(c, false)
                Cmd.SET_KEY -> setKey(c, arg)
                Cmd.HELP -> help(c)
            }
        } catch (e: SecurityException) {
            "${cmd.title}: not done – Android refused (${e.message ?: "permission"})."
        } catch (e: Exception) {
            "${cmd.title}: failed (${e.javaClass.simpleName})."
        }
    }

    private fun torch(c: Context, on: Boolean, minutes: Int): String {
        val id = RemoteService.flashCameraId(c) ?: return "Torch: this phone has no flash."
        return try {
            c.getSystemService(CameraManager::class.java).setTorchMode(id, on)
            if (!on) { RemoteService.stop(c); return "Torch is OFF." }
            // The service keeps S-Prime running so Android doesn't switch the torch off, and turns it off later.
            if (RemoteService.start(c, RemoteService.ACTION_TORCH, minutes * 60, id)) "Torch is ON (turns off after $minutes min)."
            else "Torch is ON, but Android may switch it off soon (S-Prime could not stay active)."
        } catch (e: CameraAccessException) {
            "Torch: not possible right now – the camera is in use or unavailable."
        }
    }

    private fun vibrate(c: Context): String {
        val v = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)
        if (!v.hasVibrator()) return "Vibrate: this phone has no vibrator."
        val pattern = LongArray(20) { if (it % 2 == 0) 300L else 700L }   // ~10 s of pulses
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(pattern, -1),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        return "Vibrating for about 10 s."
    }

    private fun volume(c: Context, pct: Int): String {
        val am = c.getSystemService(AudioManager::class.java)
        val done = mutableListOf<String>()
        val refused = mutableListOf<String>()
        listOf(AudioManager.STREAM_RING to "ring", AudioManager.STREAM_NOTIFICATION to "notification",
            AudioManager.STREAM_MUSIC to "media", AudioManager.STREAM_ALARM to "alarm").forEach { (stream, name) ->
            try {
                am.setStreamVolume(stream, (am.getStreamMaxVolume(stream) * pct + 50) / 100, 0); done += name
            } catch (_: SecurityException) { refused += name }
        }
        return "Volume set to $pct% (${done.joinToString()})." +
            if (refused.isNotEmpty()) " Not changed: ${refused.joinToString()} (Do Not Disturb is on)." else ""
    }

    private fun ringerName(mode: Int) = when (mode) {
        AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal"
    }

    /** Sets the ringer mode and reports the mode Android actually applied (some phones map silent to DND). */
    private fun ringer(c: Context, mode: Int, name: String): String {
        val am = c.getSystemService(AudioManager::class.java)
        am.ringerMode = mode
        val now = am.ringerMode
        return if (now == mode) "Ringer set to $name." else "Ringer: asked for $name, but the phone is now ${ringerName(now)}."
    }

    /** "loud": ringer normal, Do Not Disturb off when allowed, ring + notification volume to maximum. */
    fun loud(c: Context): String {
        val am = c.getSystemService(AudioManager::class.java)
        val nm = c.getSystemService(NotificationManager::class.java)
        val notes = mutableListOf<String>()
        if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            if (nm.isNotificationPolicyAccessGranted) { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL); notes += "Do Not Disturb turned off" }
            else notes += "Do Not Disturb is on and S-Prime has no DND access, so the phone may stay quiet"
        }
        try { am.ringerMode = AudioManager.RINGER_MODE_NORMAL } catch (_: SecurityException) { notes += "ringer mode not changed (needs DND access)" }
        val set = mutableListOf<String>()
        listOf(AudioManager.STREAM_RING to "ring", AudioManager.STREAM_NOTIFICATION to "notification").forEach { (stream, label) ->
            try { am.setStreamVolume(stream, am.getStreamMaxVolume(stream), 0); set += label } catch (_: SecurityException) { notes += "$label volume not changed" }
        }
        val mode = ringerName(am.ringerMode)
        return "Loud: ringer $mode" + (if (set.isNotEmpty()) ", ${set.joinToString(" + ")} volume 100%" else "") + "." +
            if (notes.isNotEmpty()) " Note: ${notes.joinToString("; ")}." else ""
    }

    private fun dnd(c: Context, on: Boolean): String {
        c.getSystemService(NotificationManager::class.java).setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        return "Do Not Disturb is ${if (on) "ON" else "OFF"}."
    }

    private suspend fun where(c: Context): String {
        // Bounded so the SMS broadcast finishes in time; a real fix or an honest failure, never a guess.
        val (loc, failure) = withTimeoutOrNull(45_000) { LocationRecorder.fixOnly(c) } ?: (null to "no fix within 45 s")
        if (loc == null) return "Location not available: $failure."
        val acc = if (loc.hasAccuracy()) String.format(Locale.US, "±%.0f m", loc.accuracy) else "accuracy unknown"
        return "Location ${TimeUtil.formatDateTime(loc.time.takeIf { it > 0 } ?: System.currentTimeMillis())} ($acc): " +
            LocationRecord.link(loc.latitude, loc.longitude)
    }

    private val TRACK_ARG = Regex("^(?:on|start)?\\s*(\\d{1,3})?\\s*(?:m|min|mins|minutes?)?(?:\\s+(?:for\\s+)?(\\d{1,2})\\s*(?:h|hr|hrs|hours?))?$")

    /** "track 15 [2h]" texts the location to the sender every 15 min; "track off" stops. */
    private fun track(c: Context, arg: String, from: String): String {
        val a = arg.trim().lowercase()
        if (a in setOf("off", "stop", "end", "cancel")) return if (Tracking.stop(c)) "Live tracking stopped." else "Live tracking was not on."
        val m = TRACK_ARG.find(a) ?: return "Track: use \"track 15\" (minutes), \"track 15 2h\", or \"track off\"."
        val s = Graph.settings(c).value
        val interval = m.groupValues[1].toIntOrNull() ?: s.trackIntervalMin
        val hours = m.groupValues[2].toIntOrNull() ?: s.trackHours
        if (interval !in 5..120) return "Track: interval must be 5–120 minutes."
        if (hours !in 1..24) return "Track: duration must be 1–24 hours."
        val to = from.ifBlank { s.trackNumber.ifBlank { s.guardAlertNumber } }
        Tracking.start(c, interval, hours, to)?.let { return "Track: not started – $it." }
        return "Live tracking ON: location every $interval min for $hours h to $to (first one shortly). Send \"track off <key>\" to stop."
    }

    /** How the phone reaches the internet right now, e.g. "Wi-Fi (Home)", "mobile data", "offline". */
    private fun internetVia(c: Context): String {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return "offline"
        val via = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi" + (DeviceStatus.currentSsid(c)?.let { " ($it)" } ?: "")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "other"
        }
        return via + if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "" else " (no internet access)"
    }

    /** Carrier, generation and signal, e.g. "Jio 4G, signal good (-97 dBm)". Each part only if Android reveals it. */
    private fun mobile(c: Context): String {
        val tm = c.getSystemService(TelephonyManager::class.java) ?: return "no mobile radio"
        if (runCatching { tm.simState }.getOrNull() != TelephonyManager.SIM_STATE_READY) return "no SIM / SIM not ready"
        val carrier = runCatching { tm.networkOperatorName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "no network"
        // Needs phone permission (granted for the SIM-change alert); omitted otherwise.
        val gen = if (c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
            runCatching { generation(tm.dataNetworkType) }.getOrNull() else null
        val signal = if (Build.VERSION.SDK_INT >= 28) runCatching { tm.signalStrength }.getOrNull()?.let { ss ->
            val word = arrayOf("none", "poor", "moderate", "good", "great").getOrElse(ss.level) { "?" }
            val dbm = if (Build.VERSION.SDK_INT >= 29) ss.cellSignalStrengths.firstOrNull()?.dbm?.takeIf { it in -150..-20 } else null
            "signal $word" + (dbm?.let { " ($it dBm)" } ?: "")
        } else null
        val roaming = if (runCatching { tm.isNetworkRoaming }.getOrDefault(false)) "roaming" else null
        return listOfNotNull(carrier + (gen?.let { " $it" } ?: ""), signal, roaming).joinToString(", ")
    }

    @Suppress("DEPRECATION")
    private fun generation(type: Int): String? = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
        TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_IDEN, TelephonyManager.NETWORK_TYPE_GSM -> "2G"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "Wi-Fi calling"
        else -> null
    }

    private fun network(c: Context): String {
        val airplane = Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        val tm = c.getSystemService(TelephonyManager::class.java)
        val data = runCatching { tm?.isDataEnabled }.getOrNull()?.let { if (it) "on" else "off" } ?: "unknown"
        val wifiOn = runCatching { c.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrNull()
        val (wifiConnected, ssid) = DeviceStatus.wifi(c)
        val wifi = when {
            wifiConnected -> "connected" + (ssid?.let { " to $it" } ?: "")
            wifiOn == true -> "on, not connected"
            wifiOn == false -> "off"
            else -> "unknown"
        }
        return "S-Prime network ${TimeUtil.formatDateTime(System.currentTimeMillis())}: " +
            (if (airplane) "AIRPLANE MODE ON; " else "") +
            "mobile ${mobile(c)}; mobile data $data; Wi-Fi $wifi; internet via ${internetVia(c)}."
    }

    /** Today's device data totals (since local midnight). Needs Usage access. */
    @Suppress("DEPRECATION")
    private fun dataUsage(c: Context): String {
        val nsm = c.getSystemService(NetworkStatsManager::class.java) ?: return "Data usage: not available on this phone."
        val start = LocalDate.now(TimeUtil.zone()).atStartOfDay(TimeUtil.zone()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        fun total(type: Int): Long? = runCatching {
            nsm.querySummaryForDevice(type, null, start, now)?.let { it.rxBytes + it.txBytes }
        }.getOrNull()
        val mobile = total(ConnectivityManager.TYPE_MOBILE)
        val wifi = total(ConnectivityManager.TYPE_WIFI)
        if (mobile == null && wifi == null) return "Data usage: Android did not provide stats (grant Usage access to S-Prime)."
        return "Data today (since midnight): mobile ${bytesLabel(mobile)}, Wi-Fi ${bytesLabel(wifi)}."
    }

    private fun bytesLabel(b: Long?): String = when {
        b == null -> "n/a"
        b < 1024 -> "$b B"
        b < 1_048_576 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        b < 1_073_741_824 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
        else -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)
    }

    /** Records a short, visible audio clip (mic indicator on) saved only inside S-Prime. */
    private fun record(c: Context, arg: String): String {
        val sec = arg.trim().toIntOrNull()?.coerceIn(RecordService.MIN_SEC, RecordService.MAX_SEC) ?: 20
        return if (RecordService.start(c, sec))
            "Recording $sec s of audio now. The phone shows its microphone indicator while it records; the clip is saved only in " +
                "S-Prime (Safety › Voice recordings) and is never uploaded."
        else "Record: Android did not allow microphone recording in the background on this phone."
    }

    /** Changes the SMS security key. The sender is already proven to know the current key (every command requires it). */
    private fun setKey(c: Context, newKey: String): String {
        val k = newKey.trim()
        CommandKey.validate(k)?.let { return "New key rejected: $it." }
        return try {
            CommandKey(c).set(k)
            "Security key changed. Use the new key from now on. Note: the old and new keys stay visible in your SMS history."
        } catch (e: Exception) { "Key change failed (${e.javaClass.simpleName})." }
    }

    private suspend fun status(c: Context): String {
        val b = DeviceStatus.battery(c)
        val am = c.getSystemService(AudioManager::class.java)
        val ringVol = am.getStreamMaxVolume(AudioManager.STREAM_RING).takeIf { it > 0 }
            ?.let { (am.getStreamVolume(AudioManager.STREAM_RING) * 100 + it / 2) / it }
        val dnd = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val st = Cleaner.storage(c)
        val track = Tracking.state(c)?.let { "tracking ON (every ${it.intervalMin} min until ${TimeUtil.formatDateTime(it.until)}); " } ?: ""
        val lost = if (LostMode.isActive(c)) "LOST MODE ON; " else ""
        val alarm = Graph.runtime(c).long(com.shubham.speakingclock.data.RuntimeState.SMS_ALARM_AT)
            .takeIf { it > System.currentTimeMillis() }?.let { "alarm ${TimeUtil.formatDateTime(it)}; " } ?: ""
        val lastLoc = runCatching { Graph.db(c).locations().last() }.getOrNull()?.let { "last location ${it.date} ${it.time}" } ?: "no location recorded"
        return "S-Prime status ${TimeUtil.formatDateTime(System.currentTimeMillis())}: $lost$track" +
            "battery ${b?.level ?: "?"}%${if (b?.plugged == true) " charging" else ""}; " +
            "mobile ${mobile(c)}; internet ${internetVia(c)}; " +
            "GPS ${if (Perms.locationServicesOn(c)) "on" else "off"}; $lastLoc; " +
            "ringer ${ringerName(am.ringerMode)}${ringVol?.let { " $it%" } ?: ""}${if (dnd) ", DND on" else ""}; $alarm" +
            "free storage ${Cleaner.gb(st.freeBytes)}."
    }

    private val REMIND_AT = Regex("^(.+?)\\s+at\\s+(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?(?:\\s+(tomorrow|today))?$", RegexOption.IGNORE_CASE)

    private val ALARM_AT = Regex("^(?:at\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?(?:\\s+(tomorrow|today))?$", RegexOption.IGNORE_CASE)

    /** Epoch ms for "6:30 pm [tomorrow|today]"; without a day word a past time means tomorrow. Null if invalid. */
    private fun dueMillis(h: String, m: String, ampm: String, day: String): Long? {
        var hour = h.toInt()
        val minute = m.ifEmpty { "0" }.toInt()
        if (ampm.equals("pm", true) && hour < 12) hour += 12
        if (ampm.equals("am", true) && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        val today = LocalDate.now(TimeUtil.zone())
        val date = if (day.equals("tomorrow", true)) today.plusDays(1) else today
        val due = date.atTime(LocalTime.of(hour, minute)).atZone(TimeUtil.zone()).toInstant().toEpochMilli()
        return if (day.isEmpty() && due <= System.currentTimeMillis())
            date.plusDays(1).atTime(LocalTime.of(hour, minute)).atZone(TimeUtil.zone()).toInstant().toEpochMilli()
        else due
    }

    private suspend fun remind(c: Context, arg: String): String {
        val m = REMIND_AT.find(arg.trim()) ?: return "Remind: use \"remind <task> at 6:30 pm\" (optionally \"tomorrow\")."
        val due = dueMillis(m.groupValues[2], m.groupValues[3], m.groupValues[4], m.groupValues[5]) ?: return "Remind: invalid time."
        val title = m.groupValues[1].trim()
        Graph.db(c).tasks().insert(TaskItem(title = title, note = "Added by SMS", dueMillis = due))
        TaskScheduler.reschedule(c)
        return "Reminder set: \"$title\" at ${TimeUtil.formatDateTime(due)}."
    }

    private fun alarm(arg: String, c: Context): String {
        val a = arg.trim().lowercase()
        if (a in setOf("off", "cancel", "stop", "clear")) {
            val was = SmsAlarm.cancel(c)
            return if (was > 0) "Alarm for ${TimeUtil.formatDateTime(was)} cancelled." else "No alarm was set."
        }
        val m = ALARM_AT.find(a) ?: return "Alarm: use \"alarm 6:30 am\" (optionally \"tomorrow\"), or \"alarm off\"."
        val at = dueMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) ?: return "Alarm: invalid time."
        if (at - System.currentTimeMillis() > 48 * 3_600_000L) return "Alarm: time must be within the next 2 days."
        SmsAlarm.set(c, at)
        return "Alarm set for ${TimeUtil.formatDateTime(at)}. It rings up to ${SmsAlarm.RING_SEC / 60} min; " +
            "tap Stop or send \"stop <key>\". Replaces any earlier SMS alarm."
    }

    private fun brightness(c: Context, pct: Int): String {
        val cr = c.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct * 255 / 100).coerceIn(1, 255))
        return "Brightness set to $pct% (auto-brightness off)."
    }

    private fun rotate(c: Context, on: Boolean): String {
        Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
        return "Auto-rotate ${if (on) "ON" else "OFF"}."
    }

    @Suppress("DEPRECATION")
    private fun gps(c: Context, on: Boolean): String {
        Settings.Secure.putInt(c.contentResolver, Settings.Secure.LOCATION_MODE,
            if (on) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY else Settings.Secure.LOCATION_MODE_OFF)
        Thread.sleep(500)
        val now = Perms.locationServicesOn(c)
        return if (now == on) "Location (GPS) is ${if (on) "ON" else "OFF"}." else "GPS: Android did not apply the change."
    }

    private fun appLock(c: Context, name: String, lock: Boolean): String {
        val pkg = com.shubham.speakingclock.applock.AppGuard.resolvePackage(c, name)
            ?: return "No installed app matches \"$name\"."
        val label = com.shubham.speakingclock.applock.AppGuard.labelFor(c, pkg)
        com.shubham.speakingclock.applock.AppGuard.setLocked(c, pkg, lock)
        if (!lock) return "$label is now unlocked."
        val needsSetup = !com.shubham.speakingclock.applock.AppGuard.isAccessibilityEnabled(c)
        return "$label is now locked behind the S-Prime PIN." +
            if (needsSetup) " Turn on \"S-Prime App Lock\" in the phone's Accessibility settings to enforce it." else ""
    }

    /** Places a normal, visible outgoing call. "call me" (or empty) dials the trusted number. */
    private fun call(c: Context, arg: String): String {
        val target = arg.trim()
        val raw = if (target.isEmpty() || target.lowercase() in setOf("me", "owner", "home", "back"))
            Graph.settings(c).value.guardAlertNumber else target
        val number = com.shubham.speakingclock.sms.SmsSender.normalize(raw)
        if (number.count { it.isDigit() } < 3)
            return "Call: no valid number — send \"call <number> <key>\", or set a trusted number for \"call me <key>\"."
        val uri = android.net.Uri.fromParts("tel", number, null)
        return try {
            c.getSystemService(android.telecom.TelecomManager::class.java).placeCall(uri, android.os.Bundle())
            "Calling $number… (a normal call; the phone's call screen will show)."
        } catch (e: SecurityException) {
            "Call: not done — grant S-Prime the Call phone permission (SMS Commands › Extra permissions)."
        } catch (e: Exception) {
            try {
                c.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Calling $number…"
            } catch (e2: Exception) { "Call failed (${e2.javaClass.simpleName})." }
        }
    }

    /**
     * Ends the ongoing (or ringing) call. TelecomManager.endCall() is deprecated since Android 10
     * and some phones ignore it, so a false result is reported honestly.
     */
    @Suppress("DEPRECATION")
    private fun hangUp(c: Context): String {
        if (Build.VERSION.SDK_INT < 28) return "Hang up: needs Android 9 or newer."
        val tm = c.getSystemService(android.telecom.TelecomManager::class.java)
        val inCall = runCatching { tm.isInCall }.getOrDefault(true)   // unknown without phone-state permission: just try
        if (!inCall) return "Hang up: no call in progress."
        return if (tm.endCall()) "Call ended." else "Hang up: Android did not allow ending the call on this phone."
    }

    /** Answers a ringing call. AudioManager's mode tells ringing / in-call apart without phone-state permission. */
    @Suppress("DEPRECATION")
    private suspend fun answer(c: Context): String {
        val am = c.getSystemService(AudioManager::class.java)
        if (am.mode != AudioManager.MODE_RINGTONE) return "Answer: no call is ringing."
        c.getSystemService(android.telecom.TelecomManager::class.java).acceptRingingCall()
        kotlinx.coroutines.delay(1500)
        return if (am.mode == AudioManager.MODE_IN_CALL) "Call answered (normal call screen is showing)."
            else "Answer: Android did not answer the call on this phone."
    }

    /**
     * Routes the current call to the loudspeaker (or back). Android 12+ keeps call audio routing with
     * the dialer, so the result is checked and reported rather than assumed.
     */
    @Suppress("DEPRECATION")
    private suspend fun speaker(c: Context, on: Boolean): String {
        val am = c.getSystemService(AudioManager::class.java)
        if (am.mode != AudioManager.MODE_IN_CALL) return "Speaker: no call in progress."
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) {
                val spk = am.availableCommunicationDevices.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?: return "Speaker: this phone reported no loudspeaker."
                am.setCommunicationDevice(spk)
            } else am.clearCommunicationDevice()
        } else am.isSpeakerphoneOn = on
        kotlinx.coroutines.delay(500)
        val now = if (Build.VERSION.SDK_INT >= 31) am.communicationDevice?.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            else am.isSpeakerphoneOn
        return if (now == on) "Speaker ${if (on) "ON" else "OFF"}." else "Speaker: Android did not switch the call audio on this phone."
    }

    /** Replies with up to 5 numbers whose contact name contains [name]. */
    private fun contact(c: Context, name: String): String {
        val q = name.trim()
        if (q.length < 2) return "Contact: send \"contact <name> <key>\" (at least 2 letters)."
        val found = linkedMapOf<String, String>()   // number digits -> "Name: number"
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), "${Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$q%"), "${Phone.DISPLAY_NAME} ASC")?.use { cur ->
            while (cur.moveToNext() && found.size < 5) {
                val n = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                found.putIfAbsent(num.filter(Char::isDigit).takeLast(10), "$n: $num")
            }
        }
        return if (found.isEmpty()) "No contact matches \"$q\"." else "Contacts: " + found.values.joinToString("; ")
    }

    /** Replies with the 10 most recent missed calls. */
    private fun missed(c: Context): String {
        val rows = mutableListOf<String>()
        c.contentResolver.query(Calls.CONTENT_URI, arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.DATE), "${Calls.TYPE} = ?",
            arrayOf(Calls.MISSED_TYPE.toString()), "${Calls.DATE} DESC")?.use { cur ->
            while (cur.moveToNext() && rows.size < 10) {
                val who = cur.getString(1)?.takeIf { it.isNotBlank() } ?: cur.getString(0)?.takeIf { it.isNotBlank() } ?: "Unknown"
                rows += "$who (${TimeUtil.formatDateTime(cur.getLong(2))})"
            }
        }
        return if (rows.isEmpty()) "No missed calls." else "Missed calls: " + rows.joinToString("; ")
    }

    private fun battery(c: Context): String {
        val b = DeviceStatus.battery(c) ?: return "Battery: not available."
        val state = when { b.full -> "full"; b.plugged -> "charging"; else -> "not charging" }
        return "Battery ${b.level}% ($state)" + (b.tempC?.let { String.format(Locale.US, ", %.1f°C", it) } ?: "") + "."
    }

    private fun appList(c: Context): String {
        val names = com.shubham.speakingclock.applock.AppGuard.installedApps(c).map { it.second }.distinct()
        if (names.isEmpty()) return "No launchable apps found."
        // Keep the reply within a few SMS segments; the full list is always on the App Lock screen.
        val sb = StringBuilder("Apps (${names.size}) — reply e.g. \"lock <name> <key>\": ")
        var shown = 0
        for (n in names) {
            if (sb.length + n.length + 2 > 1400) break
            if (shown > 0) sb.append(", ")
            sb.append(n); shown++
        }
        if (shown < names.size) sb.append(" … (+${names.size - shown} more; see S-Prime › App Lock)")
        return sb.toString()
    }

    private fun help(c: Context): String {
        val s = Graph.settings(c).value
        val list = Cmd.entries.filter { Commands.conf(s, it).enabled && needMet(c, it.need) }
            .joinToString(", ") { Commands.phrases(s, it).first() + if (it.arg != Arg.NONE) " …" else "" }
        return "S-Prime commands (add your key at the end): $list"
    }
}
