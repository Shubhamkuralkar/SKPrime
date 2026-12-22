package com.shubham.speakingclock.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * App PIN storage.
 *
 * - The PIN (and the recovery answer) are hashed with PBKDF2-HMAC-SHA256, a random 16-byte salt
 *   and 120,000 iterations. The PIN itself is never stored.
 * - The resulting record is additionally encrypted with AES-256-GCM using a non-exportable key
 *   held in the Android Keystore, so the hash cannot be read or brute-forced off-device.
 * - Failed attempts trigger an escalating lockout.
 */
class PinManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("security", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    /** Wrong attempts allowed before a lockout, from settings; 0 means no lockout (unlimited retries). */
    private fun maxAttempts(): Int =
        runCatching { com.shubham.speakingclock.Graph.settings(appContext).value.pinMaxAttempts }
            .getOrDefault(DEFAULT_MAX_ATTEMPTS)

    enum class State { NOT_SET, SET, UNREADABLE }

    /** [failed] = consecutive wrong attempts so far (0 when the entry was not evaluated). */
    data class Verify(val ok: Boolean, val lockedForMs: Long = 0, val attemptsLeft: Int = 0, val failed: Int = 0)

    fun state(): State {
        val blob = prefs.getString(KEY_BLOB, null) ?: return State.NOT_SET
        return if (decrypt(blob) != null) State.SET else State.UNREADABLE
    }

    fun recoveryQuestion(): String? = record()?.optString("q")

    fun setPin(pin: String, question: String, answer: String) {
        require(isValidPin(pin))
        val pinSalt = salt(); val ansSalt = salt()
        val rec = JSONObject()
            .put("ps", b64(pinSalt)).put("ph", b64(hash(pin, pinSalt)))
            .put("q", question.trim())
            .put("as", b64(ansSalt)).put("ah", b64(hash(normalizeAnswer(answer), ansSalt)))
            .put("it", ITERATIONS)
        store(rec)
        resetAttempts()
    }

    fun changePin(newPin: String) {
        require(isValidPin(newPin))
        val rec = record() ?: return
        val s = salt()
        rec.put("ps", b64(s)).put("ph", b64(hash(newPin, s, rec.optInt("it", ITERATIONS))))
        store(rec)
    }

    fun changeRecovery(question: String, answer: String) {
        val rec = record() ?: return
        val s = salt()
        rec.put("q", question.trim()).put("as", b64(s)).put("ah", b64(hash(normalizeAnswer(answer), s, rec.optInt("it", ITERATIONS))))
        store(rec)
    }

    fun verifyPin(pin: String): Verify = verifyWith(pin, "ps", "ph")

    fun verifyAnswer(answer: String): Verify = verifyWith(normalizeAnswer(answer), "as", "ah")

    private fun verifyWith(secret: String, saltKey: String, hashKey: String): Verify {
        val lock = lockRemainingMs()
        if (lock > 0) return Verify(false, lock)
        val rec = record() ?: return Verify(false)
        val ok = MessageDigest.isEqual(
            hash(secret, unb64(rec.getString(saltKey)), rec.optInt("it", ITERATIONS)),
            unb64(rec.getString(hashKey)))
        if (ok) { resetAttempts(); return Verify(true) }
        val failed = prefs.getInt(KEY_FAILS, 0) + 1
        val editor = prefs.edit().putInt(KEY_FAILS, failed)
        val max = maxAttempts()
        var lockMs = 0L
        var left = 0
        if (max > 0) {
            if (failed % max == 0) {
                // 30 s, 60 s, 120 s, ... capped at 30 minutes.
                val step = (failed / max - 1).coerceAtMost(6)
                lockMs = (30_000L shl step).coerceAtMost(30 * 60_000L)
                editor.putLong(KEY_LOCK_UNTIL, System.currentTimeMillis() + lockMs)
            }
            left = max - failed % max
        }
        editor.apply()
        return Verify(false, lockMs, left, failed)
    }

    fun lockRemainingMs(): Long {
        val until = prefs.getLong(KEY_LOCK_UNTIL, 0)
        val now = System.currentTimeMillis()
        // Guard against the clock being moved backwards to dodge the lockout.
        if (until - now > 30 * 60_000L) prefs.edit().putLong(KEY_LOCK_UNTIL, now + 30 * 60_000L).apply()
        return (minOf(until, now + 30 * 60_000L) - now).coerceAtLeast(0)
    }

    /** Wipes the PIN (used only by recovery after the correct answer was verified). */
    fun clear() { prefs.edit().clear().apply() }

    private fun resetAttempts() = prefs.edit().putInt(KEY_FAILS, 0).putLong(KEY_LOCK_UNTIL, 0).apply()

    private fun record(): JSONObject? = prefs.getString(KEY_BLOB, null)?.let { decrypt(it) }?.let { JSONObject(it) }

    private fun store(rec: JSONObject) { prefs.edit().putString(KEY_BLOB, encrypt(rec.toString())).commit() }

    private fun hash(secret: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun salt() = ByteArray(16).also { random.nextBytes(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    // --- Android Keystore AES-GCM wrapping ---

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

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return b64(c.iv) + ":" + b64(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    private fun decrypt(blob: String): String? = try {
        val (iv, data) = blob.split(":").let { unb64(it[0]) to unb64(it[1]) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(c.doFinal(data), Charsets.UTF_8)
    } catch (e: Exception) { null }

    companion object {
        const val MAX_LEN = 10
        const val DEFAULT_MAX_ATTEMPTS = 5
        private const val ITERATIONS = 120_000
        private const val ALIAS = "app_pin_wrap_key"
        private const val KEY_BLOB = "pin_record"
        private const val KEY_FAILS = "failed_attempts"
        private const val KEY_LOCK_UNTIL = "lock_until"

        fun isValidPin(pin: String) = pin.length in 1..MAX_LEN && pin.all { it in '0'..'9' }
        fun normalizeAnswer(a: String) = a.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}
