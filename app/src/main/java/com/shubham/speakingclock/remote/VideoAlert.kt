package com.shubham.speakingclock.remote

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.ui.VideoAlertActivity
import java.io.File

/**
 * Full-screen video alerts. The family saves any number of short videos in S-Prime, each under a name
 * ("Mom", "Dad", "Brother"…). The SMS "video alert <name> <key>" plays that person's video full-screen
 * over the lock screen; the S-Prime PIN dismisses it. The wrong-PIN lockout is configurable in Security
 * (set it to "No limit" so a child can keep retrying without locking the app).
 *
 * Each video is one file, "<name>.mp4", in app-private storage – the file name is the only record of the
 * name, so there is no separate list to get out of step. Videos are never uploaded.
 */
object VideoAlert {
    data class Video(val name: String, val file: File)

    private const val EXT = ".mp4"
    private const val LEGACY_FILE = "video_alert.mp4"   // the single unnamed video of earlier versions
    private const val MAX_NAME = 30

    private fun dir(c: Context) = File(c.filesDir, "video_alerts").apply { mkdirs() }

    /** All saved videos, sorted by name. */
    fun list(c: Context): List<Video> {
        val dir = dir(c)
        File(c.filesDir, LEGACY_FILE).let { if (it.length() > 0) it.renameTo(File(dir, "My video$EXT")) }
        return dir.listFiles().orEmpty().filter { it.name.endsWith(EXT) && it.length() > 0 }
            .map { Video(it.name.removeSuffix(EXT), it) }.sortedBy { it.name.lowercase() }
    }

    fun find(c: Context, name: String): Video? = cleanName(name).let { n -> list(c).firstOrNull { it.name.equals(n, true) } }

    /** Letters, digits and single spaces only: safe as a file name and easy to type in an SMS. */
    fun cleanName(raw: String): String =
        raw.replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim().take(MAX_NAME).trim()

    // --- Adding: a picked or recorded video waits in "pending" until it is given a name ---

    /** The only folder shared through the FileProvider (the camera app writes the recording here). */
    private fun pendingFile(c: Context) = File(File(c.filesDir, "video_capture").apply { mkdirs() }, "pending$EXT")

    fun captureUri(c: Context): Uri =
        androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".fileprovider", pendingFile(c))

    fun hasPending(c: Context): Boolean = pendingFile(c).length() > 0
    fun discardPending(c: Context) { pendingFile(c).delete() }

    /** Copies the picked [uri] to pending. False if it cannot be read or is not a playable video. Slow: call off the main thread. */
    fun stage(c: Context, uri: Uri): Boolean {
        val part = File(pendingFile(c).parentFile, "incoming.part")
        val ok = runCatching {
            c.contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use { input.copyTo(it) } }
            durationSec(part) != null && part.renameTo(pendingFile(c))
        }.getOrDefault(false)
        part.delete()
        return ok
    }

    /** Stores the pending video as [name], replacing a video that already has that name. */
    fun savePending(c: Context, name: String): Boolean {
        val n = cleanName(name)
        if (n.isEmpty() || !hasPending(c)) return false
        val old = find(c, n)
        val dest = File(dir(c), n + EXT)
        if (!pendingFile(c).renameTo(dest)) return false
        if (old != null && old.file.name != dest.name) old.file.delete()   // same name in different letter case
        return true
    }

    fun rename(c: Context, v: Video, name: String): Boolean {
        val n = cleanName(name)
        if (n.isEmpty() || find(c, n).let { it != null && it.name != v.name }) return false
        val wasActive = active(c)?.name == v.name
        if (!v.file.renameTo(File(dir(c), n + EXT))) return false
        if (wasActive) setActive(c, n)
        return true
    }

    fun delete(c: Context, v: Video) {
        if (active(c)?.name == v.name) stop(c)
        v.file.delete()
    }

    /** Length in seconds, or null if [file] is not a video Android can read. */
    fun durationSec(file: File): Int? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") null
            else ((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000).toInt()
        } catch (_: RuntimeException) { null } finally { runCatching { r.release() } }
    }

    // --- Showing ---

    /** The video being shown now, or null when no alert is on. */
    fun active(c: Context): Video? =
        Graph.runtime(c).string(RuntimeState.VIDEO_ALERT_NAME).takeIf { it.isNotEmpty() }?.let { find(c, it) }

    private fun setActive(c: Context, name: String) = Graph.runtime(c).edit { putString(RuntimeState.VIDEO_ALERT_NAME, name) }

    /**
     * Shows the video called [name]; a blank name is enough when only one is saved. Returns a truthful
     * one-line summary (used for the SMS reply and history).
     */
    fun start(c: Context, name: String = ""): String {
        val all = list(c)
        if (all.isEmpty()) return "Video alert: not shown – no video saved yet (S-Prime › Safety › Video alerts)."
        val saved = "Saved: ${all.joinToString(", ") { it.name }}."
        val v = if (name.isBlank()) all.singleOrNull() ?: return "Video alert: not shown – say which video, e.g. \"video alert ${all.first().name} <key>\". $saved"
            else find(c, name) ?: return "Video alert: not shown – no video called \"${name.trim()}\". $saved"
        setActive(c, v.name)
        val full = showScreen(c, v)
        return if (full) "Video alert ON: \"${v.name}\" full-screen; the S-Prime PIN dismisses it."
            else "Video alert \"${v.name}\": shown as a notification only (Android blocked full-screen). Tap it to play."
    }

    /** Ends the alert; returns false if it was not showing. */
    fun stop(c: Context): Boolean {
        val was = active(c) != null
        setActive(c, "")
        Notifications.cancel(c, Notifications.ID_VIDEO_ALERT)
        VideoAlertActivity.dismiss(c)
        return was
    }

    /** Re-shows the alert after a reboot if it was still active. */
    fun resume(c: Context) { active(c)?.let { showScreen(c, it) } }

    /** Posts the full-screen notification and tries to launch directly; false if full-screen is not allowed. */
    private fun showScreen(c: Context, v: Video): Boolean {
        val intent = Intent(c, VideoAlertActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val full = PendingIntent.getActivity(c, 63, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, Notifications.CH_REMOTE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Video message: ${v.name}")
            .setContentText("Tap to play. Enter the S-Prime PIN to dismiss.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .build()
        Notifications.post(c, Notifications.ID_VIDEO_ALERT, n)
        runCatching { c.startActivity(intent) }
        return Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }
}
