package com.shubham.speakingclock.location

import android.content.Context
import android.location.Location
import android.util.Log
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.remote.LocationSms
import com.shubham.speakingclock.system.Alarms
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Texts the trusted numbers when the phone leaves or reaches a safe place. The location is checked every few minutes
 * by an alarm (no permanent service); positions are compared on the phone and are not added to the location history.
 */
object SafePlaces {
    private const val CONFIRM_MS = 90_000L       // second look after a first reading outside
    private const val MAX_RETRIES = 3            // second looks without a usable fix before waiting for the normal check
    private const val OFF_CHECKS = 2             // impossible checks in a row before the parents are told

    private val lock = Mutex()
    @Volatile private var lastFixNanos = 0L
    @Volatile private var retries = 0

    // --- The list (kept in the settings, so it is part of a backup) ---

    fun list(s: AppSettings): List<SafePlace> = runCatching {
        val a = JSONArray(s.safePlacesJson)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SafePlace(o.getLong("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), o.getInt("radius"))
        }
    }.getOrDefault(emptyList())

    private fun withList(s: AppSettings, l: List<SafePlace>) = s.copy(safePlacesJson = JSONArray(l.map {
        JSONObject().put("id", it.id).put("name", it.name).put("lat", it.lat).put("lon", it.lon).put("radius", it.radiusM)
    }).toString())

    /** Adds [p], or replaces the place with the same id. */
    fun save(s: AppSettings, p: SafePlace): AppSettings =
        list(s).let { l -> withList(s, if (l.any { it.id == p.id }) l.map { if (it.id == p.id) p else it } else l + p) }

    fun remove(s: AppSettings, id: Long): AppSettings = withList(s, list(s).filterNot { it.id == id })

    // --- States ---

    private fun states(c: Context): JSONObject =
        runCatching { JSONObject(Graph.runtime(c).string(RuntimeState.SAFE_STATES)) }.getOrDefault(JSONObject())

    fun state(c: Context, p: SafePlace): SafeZone.State =
        runCatching { SafeZone.State.valueOf(states(c).getString(p.id.toString())) }.getOrDefault(SafeZone.State.UNKNOWN)

    /** A changed place starts afresh: its next reading only notes where the phone is. */
    fun forget(c: Context, id: Long) {
        val st = states(c).apply { remove(id.toString()) }
        Graph.runtime(c).edit { putString(RuntimeState.SAFE_STATES, st.toString()) }
    }

    // --- Checking ---

    private fun active(s: AppSettings) = s.safeEnabled && list(s).isNotEmpty()

    /** Keeps the planned check if there is one; otherwise checks in a few seconds. */
    fun reschedule(c: Context) {
        val s = Graph.settings(c).value
        val rt = Graph.runtime(c)
        if (!active(s)) {
            if (rt.long(RuntimeState.SAFE_NEXT_AT) == 0L) return
            Alarms.cancel(c, Alarms.ACTION_SAFE_PLACES)
            rt.edit { putLong(RuntimeState.SAFE_NEXT_AT, 0); putString(RuntimeState.SAFE_STATES, ""); putInt(RuntimeState.SAFE_OFF_COUNT, 0) }
            return
        }
        val now = System.currentTimeMillis()
        val planned = rt.long(RuntimeState.SAFE_NEXT_AT)
        plan(c, if (planned in now..now + s.safeCheckMin * 60_000L) planned else now + 3_000)
    }

    private fun plan(c: Context, at: Long) {
        Graph.runtime(c).edit { putLong(RuntimeState.SAFE_NEXT_AT, at) }
        Alarms.set(c, Alarms.ACTION_SAFE_PLACES, at)
    }

    suspend fun onAlarm(c: Context) {
        val s = Graph.settings(c).value
        if (!active(s)) return
        plan(c, System.currentTimeMillis() + s.safeCheckMin * 60_000L)   // the next one first, whatever happens now
        if (check(c)) plan(c, System.currentTimeMillis() + CONFIRM_MS)
    }

    /** Looks where the phone is and sends what is due. True if a place seems to have been left and needs a second look. */
    private suspend fun check(c: Context): Boolean = lock.withLock {
        val s = Graph.settings(c).value
        val rt = Graph.runtime(c)
        val time = TimeUtil.formatTime(System.currentTimeMillis())

        val problem = LocationRecorder.precheck(c, fromBackground = true)
        if (problem != null) {
            rt.edit { putString(RuntimeState.SAFE_STATUS, "$time · not checked: $problem") }
            tellOff(c, s, problem)
            return false
        }
        rt.edit { putInt(RuntimeState.SAFE_OFF_COUNT, 0) }

        val loc = withTimeoutOrNull(40_000) { LocationRecorder.fixOnly(c).first }
        if (loc == null) {
            rt.edit { putString(RuntimeState.SAFE_STATUS, "$time · no location fix, trying again later") }
            return retry(c, s)
        }
        // Android may hand out the same or an older fix; that is not a second opinion.
        if (loc.elapsedRealtimeNanos <= lastFixNanos) return retry(c, s)
        lastFixNanos = loc.elapsedRealtimeNanos
        retries = 0
        val states = states(c)
        val lines = mutableListOf<String>()
        var confirm = false
        for (p in list(s)) {
            val dist = FloatArray(1).also { Location.distanceBetween(loc.latitude, loc.longitude, p.lat, p.lon, it) }[0]
            val before = state(c, p)
            val (after, event) = SafeZone.next(before, dist, if (loc.hasAccuracy()) loc.accuracy else 100f, p.radiusM)
            // Not sent (no SMS permission, no number): keep the old state, so the next check tries again.
            val done = event == null || notify(c, s, p, event, dist, loc)
            if (done) states.put(p.id.toString(), after.name)
            confirm = confirm || (after == SafeZone.State.LEAVING)
            lines += "${p.name} ${SafeZone.distanceLabel(dist.toInt())} away"
        }
        rt.edit {
            putString(RuntimeState.SAFE_STATES, states.toString())
            putString(RuntimeState.SAFE_STATUS, "$time · ${lines.joinToString(", ")}")
        }
        return confirm
    }

    /** No new position: look again soon, a few times, if a place may have been left. */
    private fun retry(c: Context, s: AppSettings): Boolean =
        list(s).any { state(c, it) == SafeZone.State.LEAVING } && ++retries <= MAX_RETRIES

    /** False if the SMS could not be handed over. */
    private fun notify(c: Context, s: AppSettings, p: SafePlace, e: SafeZone.Event, distM: Float, loc: Location): Boolean {
        val left = e == SafeZone.Event.LEFT
        if (left && !s.safeOnLeave || !left && !s.safeOnArrive) return true
        val what = if (left) "left ${p.name} (${SafeZone.distanceLabel(distM.toInt())} away)" else "reached ${p.name}"
        val sent = LocationSms.sendAll(c, s.trustedNumbers(), "S-Prime: ${s.userName} has $what at " +
            "${TimeUtil.formatDateTime(System.currentTimeMillis())}. Location: ${LocationRecord.link(loc.latitude, loc.longitude)}", "Safe place")
        Log.i("S-Prime", "Safe place ${e.name}, SMS handed over=$sent")
        Notifications.post(c, Notifications.ID_SAFE_PLACE + (p.id % 50).toInt(), Notifications.simple(c, Notifications.CH_ALERTS_QUIET,
            if (left) "Left ${p.name}" else "Reached ${p.name}",
            if (sent) "Your trusted numbers were told by SMS." else "SMS not sent – check the trusted numbers and the SMS permission.", "safety"))
        return sent
    }

    /** One SMS when location stays off, so that no message is not mistaken for "still there". */
    private fun tellOff(c: Context, s: AppSettings, problem: String) {
        val rt = Graph.runtime(c)
        val count = rt.int(RuntimeState.SAFE_OFF_COUNT) + 1
        if (count > OFF_CHECKS) return
        if (count == OFF_CHECKS && s.safeTellIfOff && !LocationSms.sendAll(c, s.trustedNumbers(),
                "S-Prime: safe places cannot be checked on ${s.userName}'s phone. $problem.", "Safe place")) return
        rt.edit { putInt(RuntimeState.SAFE_OFF_COUNT, count) }
    }
}
