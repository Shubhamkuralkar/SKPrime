package com.shubham.speakingclock.vault

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.VaultItem
import com.shubham.speakingclock.security.SecurityEvents
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Media lock: files the user moves here are copied, encrypted, into S-Prime's private storage and
 * are only readable inside the unlocked app (behind the PIN). Encryption is streamed, so large
 * photos and videos don't load fully into memory. The original file is deleted only when the user
 * confirms it. Nothing leaves the phone (the app has no internet permission).
 */
object Vault {
    private const val ALIAS = "vault_key"
    private fun dir(c: Context) = File(c.filesDir, "vault").apply { mkdirs() }

    data class Imported(val name: String, val mime: String, val size: Long, val file: String, val isImage: Boolean)

    /** Streams [uri] into an encrypted vault file. Returns metadata, or null on failure. */
    fun importFrom(c: Context, uri: Uri): Imported? {
        var name = uri.lastPathSegment ?: "file"
        var size = 0L
        runCatching {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    if (!cur.isNull(0)) name = cur.getString(0)
                    if (!cur.isNull(1)) size = cur.getLong(1)
                }
            }
        }
        val mime = c.contentResolver.getType(uri) ?: "application/octet-stream"
        val fileName = "v_${System.nanoTime()}.bin"
        return try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                val written = encryptTo(File(dir(c), fileName), input)
                Imported(name, mime, if (size > 0) size else written, fileName, mime.startsWith("image/"))
            }
        } catch (_: Exception) { runCatching { File(dir(c), fileName).delete() }; null }
    }

    /** Decrypts a vault item to the given output (used for export back out of the vault). */
    fun exportTo(c: Context, item: VaultItem, output: OutputStream): Boolean = try {
        decryptFrom(File(dir(c), item.file)).use { it.copyTo(output) }; true
    } catch (_: Exception) { false }

    /** Decrypts an image vault item for in-app preview. */
    fun decodeImage(c: Context, item: VaultItem, maxSide: Int = 1600): Bitmap? = try {
        decryptFrom(File(dir(c), item.file)).use { it.readBytes() }.let { SecurityEvents.decode(it, maxSide) }
    } catch (_: Exception) { null }

    suspend fun remove(c: Context, item: VaultItem) {
        runCatching { File(dir(c), item.file).delete() }
        Graph.db(c).vault().delete(item.id)
    }

    private fun encryptTo(target: File, input: InputStream): Long {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        var count = 0L
        target.outputStream().use { raw ->
            raw.write(cipher.iv.size); raw.write(cipher.iv)
            CipherOutputStream(raw, cipher).use { cos ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; cos.write(buf, 0, n); count += n }
            }
        }
        return count
    }

    private fun decryptFrom(source: File): InputStream {
        val raw = source.inputStream()
        val ivLen = raw.read()
        val iv = ByteArray(ivLen).also { raw.read(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return CipherInputStream(raw, cipher)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return gen.generateKey()
    }
}
