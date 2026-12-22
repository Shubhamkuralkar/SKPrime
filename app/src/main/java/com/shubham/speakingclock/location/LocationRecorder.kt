package com.shubham.speakingclock.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Perms
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Obtains one real location fix with the platform LocationManager (no Google Play Services needed).
 * Never fabricates a location: on failure it records the reason and saves nothing.
 */
object LocationRecorder {
    private const val DUPLICATE_WINDOW_MS = 2 * 60_000L
    private const val DUPLICATE_DISTANCE_M = 25f
    private const val QUICK_FIX_MS = 35_000L
    private const val GOOD_ACCURACY_M = 100f

    sealed interface Result {
        data class Saved(val record: LocationRecord) : Result
        data class Failed(val reason: String) : Result
    }

    suspend fun recordOnce(context: Context, fromBackground: Boolean): Result {
        val failure = precheck(context, fromBackground)
        val result = if (failure != null) Result.Failed(failure) else {
            val loc = obtainFix(context)
            if (loc == null) Result.Failed("No location fix (weak GPS signal / no network)")
            else Result.Saved(save(context, loc))
        }
        Graph.runtime(context).edit {
            putLong(RuntimeState.LOC_LAST_ATTEMPT_AT, System.currentTimeMillis())
            putString(RuntimeState.LOC_LAST_STATUS, when (result) {
                is Result.Saved -> "OK – ±${result.record.accuracyM.toInt()} m via ${result.record.provider}"
                is Result.Failed -> "Failed – ${result.reason}"
            })
        }
        return result
    }

    /**
     * A real fix that is NOT added to the history (SMS replies, SOS, safe places), within about 35 s.
     * Returns (fix, failure reason).
     */
    suspend fun fixOnly(context: Context, fromBackground: Boolean = true): Pair<Location?, String?> {
        precheck(context, fromBackground)?.let { return null to it }
        val loc = quickFix(context)
        return loc to if (loc == null) "No location fix (weak GPS signal / no network)" else null
    }

    fun precheck(context: Context, fromBackground: Boolean): String? = when {
        !Perms.anyLocation(context) -> "Location permission not granted"
        fromBackground && !Perms.backgroundLocation(context) -> "Background location (\"Allow all the time\") not granted"
        !Perms.locationServicesOn(context) -> "Location services (GPS) are turned off"
        else -> null
    }

    suspend fun save(context: Context, loc: Location): LocationRecord {
        val t = loc.time.takeIf { it > 0 } ?: System.currentTimeMillis()
        val rec = LocationRecord(
            timeMillis = t,
            date = TimeUtil.formatDate(t),
            time = TimeUtil.formatTime(t),
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else -1f,
            provider = loc.provider ?: "unknown",
            mapsLink = LocationRecord.link(loc.latitude, loc.longitude),
        )
        val db = Graph.db(context)
        // Two requests landing together (e.g. "Record now" + a scheduled sample) yield the same fix;
        // keep a single row for it.
        db.locations().last()?.let { prev ->
            val dist = FloatArray(1)
            Location.distanceBetween(prev.latitude, prev.longitude, rec.latitude, rec.longitude, dist)
            if (kotlin.math.abs(prev.timeMillis - rec.timeMillis) < DUPLICATE_WINDOW_MS && dist[0] < DUPLICATE_DISTANCE_M) return prev
        }
        val id = db.locations().insert(rec)
        prune(context)
        return rec.copy(id = id)
    }

    suspend fun prune(context: Context) {
        val days = Graph.settings(context).value.retentionDays
        if (days > 0) Graph.db(context).locations()
            .deleteOlderThan(System.currentTimeMillis() - days * 24L * 3600_000L)
    }

    fun providers(lm: LocationManager, fine: Boolean): List<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) list += LocationManager.FUSED_PROVIDER
        if (fine) list += LocationManager.GPS_PROVIDER
        list += LocationManager.NETWORK_PROVIDER
        return list.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun obtainFix(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java)
        val provs = providers(lm, Perms.fineLocation(context))
        for (p in provs) {
            val timeout = if (p == LocationManager.NETWORK_PROVIDER) 20_000L else 45_000L
            val loc = try { withTimeoutOrNull(timeout) { current(lm, p) } } catch (_: SecurityException) { null }
            if (loc != null) return loc
        }
        return recentFix(lm, provs)
    }

    /** Asks all providers at once: the first good fix wins, otherwise the most accurate one that came in time. */
    private suspend fun quickFix(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java)
        val provs = providers(lm, Perms.fineLocation(context))
        var best: Location? = null
        withTimeoutOrNull(QUICK_FIX_MS) {
            channelFlow {
                provs.forEach { p ->
                    launch { (try { current(lm, p) } catch (_: SecurityException) { null })?.let { send(it) } }
                }
            }.onEach { if (accuracy(it) < (best?.let(::accuracy) ?: Float.POSITIVE_INFINITY)) best = it }
                .firstOrNull { accuracy(it) <= GOOD_ACCURACY_M }
        }
        return best ?: recentFix(lm, provs)
    }

    private fun accuracy(l: Location) = if (l.hasAccuracy()) l.accuracy else Float.MAX_VALUE

    /** A genuine fix obtained by the system within the last 5 minutes is still a real reading. */
    @SuppressLint("MissingPermission")
    private fun recentFix(lm: LocationManager, provs: List<String>): Location? =
        provs.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { ageMs(it) in 0..5 * 60_000L }
            .minByOrNull(::accuracy)

    private fun ageMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

    @SuppressLint("MissingPermission")
    private suspend fun current(lm: LocationManager, provider: String): Location? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= 30) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                lm.getCurrentLocation(provider, signal, directExecutor()) { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) { if (cont.isActive) cont.resume(location) }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) { if (cont.isActive) cont.resume(null) }
                }
                cont.invokeOnCancellation { lm.removeUpdates(listener) }
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        }
    }

    private fun directExecutor() = java.util.concurrent.Executor { it.run() }

    fun accuracyLabel(r: LocationRecord) = if (r.accuracyM < 0) "accuracy unknown"
        else String.format(Locale.US, "±%.0f m", r.accuracyM)
}
