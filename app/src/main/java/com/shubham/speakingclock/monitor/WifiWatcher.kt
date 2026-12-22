package com.shubham.speakingclock.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Event-driven Wi-Fi watcher built on ConnectivityManager network callbacks (no polling).
 * Changes are debounced, so a short drop while roaming between access points is not reported
 * as disconnect + connect. [onState] runs on the main thread with the settled state.
 */
class WifiWatcher(context: Context, private val onState: (connected: Boolean, ssid: String?, initial: Boolean) -> Unit) {
    private val ctx = context.applicationContext
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    /** Wi-Fi networks currently up → their name ("" while unknown). Touched only on the main thread. */
    private val networks = LinkedHashMap<Network, String>()
    private var initial = true

    private val evaluate = Runnable {
        val first = initial
        initial = false
        onState(networks.isNotEmpty(), networks.values.firstOrNull { it.isNotEmpty() }, first)
    }

    private fun schedule() {
        handler.removeCallbacks(evaluate)
        handler.postDelayed(evaluate, DEBOUNCE_MS)
    }

    private fun available(n: Network) { if (networks.putIfAbsent(n, "") == null) schedule() }
    private fun lost(n: Network) { if (networks.remove(n) != null) schedule() }
    private fun changed(n: Network, caps: NetworkCapabilities) {
        val known = networks[n]
        // Capabilities change often (signal strength); only look up the name until it is known.
        if (!known.isNullOrEmpty()) return
        val ssid = ssidOf(caps).orEmpty()
        if (known == null || ssid.isNotEmpty()) { networks[n] = ssid; schedule() }
    }

    private fun ssidOf(caps: NetworkCapabilities): String? =
        if (Build.VERSION.SDK_INT >= 31) DeviceStatus.cleanSsid((caps.transportInfo as? WifiInfo)?.ssid) ?: DeviceStatus.currentSsid(ctx)
        else DeviceStatus.currentSsid(ctx)

    // Callbacks are delivered on [handler] (main thread). Android 12+ redacts the network name unless
    // the callback asks for location info (it is still only revealed with location permission).
    private val callback: ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onAvailable(network: Network) { available(network) }
            override fun onLost(network: Network) { lost(network) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { changed(network, caps) }
        } else object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { available(network) }
            override fun onLost(network: Network) { lost(network) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { changed(network, caps) }
        }

    fun start() {
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        cm.registerNetworkCallback(req, callback, handler)
        schedule() // establishes the baseline even when no Wi-Fi is up (no callback would arrive)
    }

    fun stop() {
        handler.removeCallbacks(evaluate)
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

    private companion object { const val DEBOUNCE_MS = 4_000L }
}
