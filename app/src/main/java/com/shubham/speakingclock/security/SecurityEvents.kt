package com.shubham.speakingclock.security

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.FailedAttempt
import com.shubham.speakingclock.remote.WrongPinAlert
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wrong-PIN history and the optional front-camera capture.
 * Photos stay in the app's private storage, encrypted with an Android Keystore key, and are only
 * shown inside the unlocked app. Nothing is uploaded (the app has no internet permission).
 */
object SecurityEvents {
    private const val ALIAS = "capture_wrap_key"
    private const val MAX_PHOTOS = 30

    private fun dir(c: Context) = File(c.filesDir, "security").apply { mkdirs() }

    /** Called by the lock screen for every wrong PIN. Runs the capture if the threshold is reached. */
    suspend fun onWrongPin(context: Context, failedCount: Int, displayRotation: Int) {
        val s = Graph.settings(context).value
        val dao = Graph.db(context).failedAttempts()
        val now = System.currentTimeMillis()
        val reached = failedCount >= s.captureThreshold
        val capture = s.captureEnabled && reached
        val attempt = FailedAttempt(timeMillis = now, attemptNo = failedCount, captureNote = if (capture) "Capturing…" else "")
        val id = dao.insert(attempt)
        // The SMS alert waits for a location fix, so it runs on its own and never delays the capture.
        val app = context.applicationContext
        Graph.appScope.launch(Dispatchers.IO) { WrongPinAlert.onWrong(app, failedCount, WrongPinAlert.SRC_APP) }
        if (!capture) {
            if (s.captureEnabled && s.captureNotify && reached) notify(context, failedCount, null)
            return
        }
        val result = FrontCamera.capture(context, displayRotation)
        val updated = when (result) {
            is FrontCamera.Result.Ok -> attempt.copy(id = id, photoFile = save(context, result.jpeg, now), captureNote = "Photo captured")
            is FrontCamera.Result.Failed -> attempt.copy(id = id, captureNote = "No photo – ${result.reason}")
        }
        dao.update(updated)
        enforceLimit(context)
        // When the photo could not be taken, a notification is always posted instead.
        if (s.captureNotify || result is FrontCamera.Result.Failed) notify(context, failedCount, (result as? FrontCamera.Result.Failed)?.reason)
    }

    private fun notify(context: Context, failedCount: Int, failure: String?) {
        val text = "$failedCount wrong PIN attempt(s) at ${TimeUtil.formatTime(System.currentTimeMillis())}." +
            (if (failure != null) " Photo not taken: $failure." else "") + " Unlock S-Prime to review."
        Notifications.post(context, Notifications.ID_SECURITY,
            Notifications.simple(context, Notifications.CH_SECURITY, "S-Prime security alert", text, "security"))
    }

    // --- Encrypted photo files ---

    private fun save(context: Context, jpeg: ByteArray, time: Long): String = saveJpeg(context, jpeg, "cap_$time")

    /** Encrypts [jpeg] into a private file and returns its name. Shared by the capture and SMS-photo paths. */
    fun saveJpeg(context: Context, jpeg: ByteArray, baseName: String): String {
        val name = "$baseName.bin"
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = c.doFinal(jpeg)
        File(dir(context), name).outputStream().use { it.write(byteArrayOf(c.iv.size.toByte())); it.write(c.iv); it.write(enc) }
        return name
    }

    fun deleteFile(context: Context, name: String) { runCatching { File(dir(context), name).delete() } }

    fun loadJpeg(context: Context, name: String): ByteArray? = try {
        val all = File(dir(context), name).readBytes()
        val ivLen = all[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 1, ivLen))
        c.doFinal(all, 1 + ivLen, all.size - 1 - ivLen)
    } catch (_: Exception) { null }

    /** Decodes a JPEG and applies its EXIF rotation (some cameras rotate via the EXIF tag only). */
    fun decode(jpeg: ByteArray, maxSide: Int = 1024): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val deg = runCatching {
            when (ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        return if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
    }

    /** Deletes every captured photo (history entries are kept, marked "Photo deleted"). */
    suspend fun deleteAllPhotos(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        Graph.db(context).failedAttempts().clearPhotoRefs()
    }

    suspend fun clearHistory(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        Graph.db(context).failedAttempts().deleteAll()
    }

    private suspend fun enforceLimit(context: Context) {
        val dao = Graph.db(context).failedAttempts()
        val photos = dao.withPhotos()
        photos.take((photos.size - MAX_PHOTOS).coerceAtLeast(0)).forEach { a ->
            a.photoFile?.let { File(dir(context), it).delete() }
            dao.update(a.copy(photoFile = null, captureNote = "Photo removed (only the newest $MAX_PHOTOS are kept)"))
        }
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
