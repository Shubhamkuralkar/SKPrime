package com.shubham.speakingclock.cleanup

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.system.Perms
import java.io.File
import java.util.Locale

/**
 * Storage helpers limited to what a normal app may do:
 * - clear S-Prime's OWN cache;
 * - read (not clear) other apps' cache sizes, which Android allows only with Usage access;
 * - delete files the user explicitly picked with the system file picker, after confirmation.
 * Other apps' caches can only be cleared by the user in Android's own storage settings.
 */
object Cleaner {
    data class Storage(val freeBytes: Long, val totalBytes: Long)
    data class AppCache(val packageName: String, val label: String, val cacheBytes: Long)
    data class Picked(val uri: Uri, val name: String, val sizeBytes: Long)

    fun storage(context: Context): Storage = try {
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        Storage(ssm.getFreeBytes(StorageManager.UUID_DEFAULT), ssm.getTotalBytes(StorageManager.UUID_DEFAULT))
    } catch (_: Exception) {
        val fs = StatFs(context.filesDir.absolutePath)
        Storage(fs.availableBytes, fs.totalBytes)
    }

    private fun cacheDirs(context: Context) = listOfNotNull(context.cacheDir, context.externalCacheDir)

    fun ownCacheBytes(context: Context): Long = cacheDirs(context).sumOf { sizeOf(it) }

    /** Deletes the contents of S-Prime's cache folders. Returns the bytes freed. */
    fun clearOwnCache(context: Context): Long {
        val before = ownCacheBytes(context)
        cacheDirs(context).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
        val freed = (before - ownCacheBytes(context)).coerceAtLeast(0)
        Graph.runtime(context).edit {
            putLong(RuntimeState.CLEAN_LAST_AT, System.currentTimeMillis())
            putLong(RuntimeState.CLEAN_LAST_FREED, freed)
        }
        return freed
    }

    /** Total cache of all apps on internal storage, or null without Usage access. */
    fun allAppsCacheBytes(context: Context): Long? {
        if (!Perms.usageAccess(context)) return null
        return try {
            context.getSystemService(StorageStatsManager::class.java)
                .queryStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle()).cacheBytes
        } catch (_: Exception) { null }
    }

    /** Launcher apps ordered by cache size (needs Usage access for apps other than S-Prime). */
    fun appCaches(context: Context, limit: Int = 15): List<AppCache>? {
        if (!Perms.usageAccess(context)) return null
        val pm = context.packageManager
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .mapNotNull { ai ->
                try {
                    val bytes = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, ai.packageName, Process.myUserHandle()).cacheBytes
                    AppCache(ai.packageName, pm.getApplicationLabel(ai).toString(), bytes)
                } catch (_: Exception) { null }
            }
            .filter { it.cacheBytes > 0 }
            .sortedByDescending { it.cacheBytes }
            .take(limit)
    }

    /** Name and size of files the user picked in the system file picker. */
    fun describe(context: Context, uris: List<Uri>): List<Picked> = uris.map { uri ->
        var name = uri.lastPathSegment ?: "file"
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        Picked(uri, name, size)
    }

    /** Deletes only the given user-picked documents. Returns (bytes freed, names that could not be deleted). */
    fun deletePicked(context: Context, files: List<Picked>): Pair<Long, List<String>> {
        var freed = 0L
        val failed = mutableListOf<String>()
        for (f in files) {
            val ok = runCatching { DocumentsContract.deleteDocument(context.contentResolver, f.uri) }.getOrDefault(false)
            if (ok) freed += f.sizeBytes.coerceAtLeast(0) else failed += f.name
        }
        if (freed > 0) Graph.runtime(context).edit {
            putLong(RuntimeState.CLEAN_LAST_AT, System.currentTimeMillis())
            putLong(RuntimeState.CLEAN_LAST_FREED, freed)
        }
        return freed to failed
    }

    data class BigFile(val uri: Uri, val name: String, val sizeBytes: Long, val mime: String)

    /**
     * Lists files inside a user-picked folder (Storage Access Framework tree), largest first.
     * Only the folder the user chose is scanned; nothing is deleted here. Capped to [limit] entries.
     */
    fun largestInTree(context: Context, treeUri: Uri, limit: Int = 200): List<BigFile> {
        val out = ArrayList<BigFile>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val stack = ArrayDeque(listOf(rootDocId))
        var scanned = 0
        while (stack.isNotEmpty() && scanned < 20_000) {
            val parent = stack.removeLast()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
            runCatching {
                context.contentResolver.query(childrenUri, arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        scanned++
                        val docId = c.getString(0)
                        val mime = c.getString(3) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) stack.addLast(docId)
                        else out += BigFile(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            c.getString(1) ?: "file", if (c.isNull(2)) 0L else c.getLong(2), mime)
                    }
                }
            }
        }
        return out.sortedByDescending { it.sizeBytes }.take(limit)
    }

    /** Deletes user-picked files from the tree. Returns (bytes freed, names that failed). */
    fun deleteBigFiles(context: Context, files: List<BigFile>): Pair<Long, List<String>> {
        var freed = 0L; val failed = mutableListOf<String>()
        for (f in files) {
            val ok = runCatching { DocumentsContract.deleteDocument(context.contentResolver, f.uri) }.getOrDefault(false)
            if (ok) freed += f.sizeBytes else failed += f.name
        }
        if (freed > 0) Graph.runtime(context).edit {
            putLong(RuntimeState.CLEAN_LAST_AT, System.currentTimeMillis())
            putLong(RuntimeState.CLEAN_LAST_FREED, freed)
        }
        return freed to failed
    }

    private fun sizeOf(f: File): Long =
        if (f.isDirectory) f.listFiles()?.sumOf { sizeOf(it) } ?: 0L else f.length()

    fun mb(bytes: Long): String = String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))

    fun gb(bytes: Long): String = String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
