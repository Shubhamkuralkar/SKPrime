package com.shubham.speakingclock.share

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * In-memory state for local Wi-Fi sharing. The share list is the ONLY thing the built-in web server
 * will serve — it never exposes the rest of the phone. Everything here lives only while the app runs.
 */
object ShareState {
    data class Shared(val uri: Uri, val name: String, val size: Long, val mime: String)
    data class Received(val file: File, val name: String, val size: Long, val at: Long)

    private val _files = MutableStateFlow<List<Shared>>(emptyList())
    val files: StateFlow<List<Shared>> = _files.asStateFlow()
    private val _received = MutableStateFlow<List<Received>>(emptyList())
    val received: StateFlow<List<Received>> = _received.asStateFlow()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _url = MutableStateFlow<String?>(null)
    val url: StateFlow<String?> = _url.asStateFlow()

    /** Serving options, read by the server on each request. */
    @Volatile var allowUpload = false
    @Volatile var code = ""

    fun setFiles(list: List<Shared>) { _files.value = list }
    fun addFiles(list: List<Shared>) { _files.value = (_files.value + list).distinctBy { it.uri } }
    fun removeFile(uri: Uri) { _files.value = _files.value.filterNot { it.uri == uri } }
    fun snapshot(): List<Shared> = _files.value

    fun setRunning(on: Boolean, url: String?) { _running.value = on; _url.value = url }

    fun receivedDir(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, "Received").apply { mkdirs() }
    fun refreshReceived(context: Context) {
        _received.value = receivedDir(context).listFiles().orEmpty()
            .filter { it.isFile }.sortedByDescending { it.lastModified() }
            .map { Received(it, it.name, it.length(), it.lastModified()) }
    }

    /** First site-local IPv4 of a Wi-Fi/Ethernet interface, or null when not on a LAN. */
    fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }
}
