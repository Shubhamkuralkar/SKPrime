package com.shubham.speakingclock.share

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A tiny dependency-free HTTP/1.1 server for local Wi-Fi sharing. It serves ONLY the files the user
 * added to the share list (by index), and — when enabled — accepts uploads into a "Received" folder.
 * It never browses or exposes anything else on the phone. Plain HTTP is fine on a home LAN; the data
 * never leaves the local network.
 */
class ShareServer(private val context: Context, private val startPort: Int = 8080) {
    private val running = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool()
    private var server: ServerSocket? = null
    @Volatile var port = startPort; private set

    /** Binds to the first free port in [startPort]..startPort+9. Returns the port, or -1 on failure. */
    fun start(): Int {
        for (p in startPort..startPort + 9) {
            try {
                server = ServerSocket(p, 50)
                port = p; running.set(true)
                pool.submit { acceptLoop() }
                return p
            } catch (_: Exception) { /* port busy, try next */ }
        }
        return -1
    }

    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        pool.shutdownNow()
    }

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try { server?.accept() ?: break } catch (_: Exception) { break }
            pool.submit { runCatching { handle(socket) }.onFailure { Log.w(TAG, "conn", it) }; runCatching { socket.close() } }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val out = socket.getOutputStream()
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val rawPath = parts[1]
        val path = rawPath.substringBefore('?')
        val query = parseQuery(rawPath.substringAfter('?', ""))
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }

        // Optional access code: via ?k= or an "sp" cookie set after the code page.
        if (ShareState.code.isNotEmpty()) {
            val provided = query["k"] ?: cookie(headers["cookie"], "sp")
            if (provided != ShareState.code) {
                if (path == "/auth" && query["k"] == ShareState.code) {
                    respond(out, "303 See Other", "text/plain", "ok".toByteArray(),
                        extra = "Set-Cookie: sp=${ShareState.code}; Path=/\r\nLocation: /\r\n")
                } else sendCodePage(out)
                return
            }
        }

        when {
            path == "/" -> sendIndex(out)
            path.startsWith("/f/") -> sendFile(out, method, path.removePrefix("/f/").toIntOrNull())
            path == "/up" && method == "POST" && ShareState.allowUpload -> handleUpload(out, input, headers)
            else -> respond(out, "404 Not Found", "text/plain", "Not found".toByteArray())
        }
    }

    private fun sendIndex(out: OutputStream) {
        val k = if (ShareState.code.isNotEmpty()) "?k=${ShareState.code}" else ""
        val files = ShareState.snapshot()
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>S-Prime share</title><style>body{font-family:sans-serif;margin:0;background:#f4f6fb;color:#1a2233}")
        sb.append("header{background:#1F5FA8;color:#fff;padding:16px 20px;font-size:20px;font-weight:bold}")
        sb.append(".w{max-width:640px;margin:0 auto;padding:16px}a{color:#1F5FA8}")
        sb.append(".f{background:#fff;border-radius:10px;padding:14px 16px;margin:10px 0;display:flex;justify-content:space-between;align-items:center;box-shadow:0 1px 3px #0001}")
        sb.append(".btn{background:#1F5FA8;color:#fff;text-decoration:none;padding:8px 14px;border-radius:8px;font-size:14px}")
        sb.append(".s{color:#667;font-size:13px}form{background:#fff;border-radius:10px;padding:16px;margin-top:16px}</style></head><body>")
        sb.append("<header>S-Prime — shared files</header><div class='w'>")
        if (files.isEmpty()) sb.append("<p>No files are being shared right now.</p>")
        files.forEachIndexed { i, f ->
            sb.append("<div class='f'><div><div>${esc(f.name)}</div><div class='s'>${human(f.size)}</div></div>")
            sb.append("<a class='btn' href='/f/$i$k'>Download</a></div>")
        }
        if (ShareState.allowUpload) {
            sb.append("<form action='/up$k' method='post' enctype='multipart/form-data'>")
            sb.append("<div style='margin-bottom:8px;font-weight:bold'>Send a file to the phone</div>")
            sb.append("<input type='file' name='file' multiple><br><br><button class='btn' type='submit'>Upload</button></form>")
        }
        sb.append("<p class='s'>Served by S-Prime on your Wi-Fi. Nothing leaves your local network.</p></div></body></html>")
        respond(out, "200 OK", "text/html; charset=utf-8", sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendFile(out: OutputStream, method: String, index: Int?) {
        val file = index?.let { ShareState.snapshot().getOrNull(it) }
            ?: return respond(out, "404 Not Found", "text/plain", "No such file".toByteArray())
        val input = try { context.contentResolver.openInputStream(file.uri) } catch (_: Exception) { null }
            ?: return respond(out, "410 Gone", "text/plain", "File unavailable".toByteArray())
        input.use {
            val head = "HTTP/1.1 200 OK\r\nContent-Type: ${file.mime}\r\n" +
                (if (file.size >= 0) "Content-Length: ${file.size}\r\n" else "") +
                "Content-Disposition: attachment; filename=\"${esc(file.name)}\"\r\nConnection: close\r\n\r\n"
            out.write(head.toByteArray())
            if (method != "HEAD") it.copyTo(out, 64 * 1024)
            out.flush()
        }
    }

    private fun handleUpload(out: OutputStream, input: InputStream, headers: Map<String, String>) {
        val ctype = headers["content-type"].orEmpty()
        val boundary = Regex("boundary=(.+)").find(ctype)?.groupValues?.get(1)?.trim('"')
            ?: return respond(out, "400 Bad Request", "text/plain", "No boundary".toByteArray())
        var saved = 0
        try {
            val delim = ("\r\n--$boundary").toByteArray()
            // Skip the preamble up to the first boundary line.
            skipUntil(input, ("--$boundary").toByteArray())
            readLine(input) // trailing CRLF after the first boundary
            while (true) {
                val partHeaders = ArrayList<String>()
                while (true) { val l = readLine(input) ?: break; if (l.isEmpty()) break; partHeaders += l }
                if (partHeaders.isEmpty()) break
                val disp = partHeaders.firstOrNull { it.lowercase().startsWith("content-disposition") }.orEmpty()
                val filename = Regex("filename=\"([^\"]*)\"").find(disp)?.groupValues?.get(1).orEmpty()
                if (filename.isBlank()) { copyUntilBoundary(input, null, delim); } else {
                    val target = uniqueFile(ShareState.receivedDir(context), sanitize(filename))
                    target.outputStream().use { copyUntilBoundary(input, it, delim) }
                    saved++
                }
                // After a boundary: "\r\n" (more parts) or "--\r\n" (end).
                val b1 = input.read(); val b2 = input.read()
                if (b1 == '-'.code && b2 == '-'.code) break
            }
        } catch (e: Exception) { Log.w(TAG, "upload", e) }
        ShareState.refreshReceived(context)
        val k = if (ShareState.code.isNotEmpty()) "?k=${ShareState.code}" else ""
        respond(out, "303 See Other", "text/plain", "ok".toByteArray(), extra = "Location: /$k\r\n")
    }

    // --- helpers ---

    private fun sendCodePage(out: OutputStream) {
        val html = "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<body style='font-family:sans-serif;max-width:420px;margin:40px auto;padding:0 16px'>" +
            "<h3>Enter access code</h3><form action='/auth' method='get'>" +
            "<input name='k' inputmode='numeric' style='font-size:18px;padding:8px'> " +
            "<button style='font-size:16px;padding:9px 14px'>Open</button></form></body>"
        respond(out, "200 OK", "text/html; charset=utf-8", html.toByteArray())
    }

    private fun respond(out: OutputStream, status: String, type: String, body: ByteArray, extra: String = "") {
        val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n$extra" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray()); out.write(body); out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0 && prev == -1) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (prev == '\r'.code) buf.write('\r'.code)
            if (b != '\r'.code) buf.write(b)
            prev = b
        }
        return buf.toString("UTF-8")
    }

    /** Reads and discards bytes until [marker] has been consumed. */
    private fun skipUntil(input: InputStream, marker: ByteArray) {
        var m = 0
        while (m < marker.size) {
            val b = input.read(); if (b < 0) return
            m = if (b == marker[m].toInt() and 0xFF) m + 1 else if (b == marker[0].toInt() and 0xFF) 1 else 0
        }
    }

    /** Copies bytes to [out] (or discards if null) until [delim] is seen; the delimiter is consumed. */
    private fun copyUntilBoundary(input: InputStream, out: OutputStream?, delim: ByteArray) {
        var m = 0
        while (true) {
            val b = input.read(); if (b < 0) break
            val bb = b and 0xFF
            if (bb == (delim[m].toInt() and 0xFF)) {
                m++; if (m == delim.size) break
            } else {
                if (m > 0) { out?.write(delim, 0, m); m = 0 }
                if (bb == (delim[0].toInt() and 0xFF)) m = 1 else out?.write(bb)
            }
        }
    }

    private fun parseQuery(q: String): Map<String, String> =
        if (q.isBlank()) emptyMap() else q.split('&').mapNotNull {
            val i = it.indexOf('='); if (i < 0) null else decode(it.substring(0, i)) to decode(it.substring(i + 1))
        }.toMap()

    private fun decode(s: String) = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    private fun cookie(header: String?, name: String): String? =
        header?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun sanitize(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "file" }
    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name); var i = 1
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return f
    }

    private fun human(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format("%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format("%.1f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format("%.0f KB", bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }

    private companion object { const val TAG = "S-Prime-Share" }
}
