package com.shubham.speakingclock.remote

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The SMS-command security key. Only a salted PBKDF2-HMAC-SHA256 hash is stored, never the key.
 * Keys must contain a letter: SMS made only of digits can look like one-time codes, which newer
 * Android versions may withhold from apps for hours.
 */
class CommandKey(context: Context) {
    private val prefs = context.getSharedPreferences("cmd_key", Context.MODE_PRIVATE)

    fun isSet() = prefs.contains(HASH)

    fun set(key: String) {
        require(validate(key) == null)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString(SALT, b64(salt)).putString(HASH, b64(hash(key, salt))).commit()
    }

    fun clear() { prefs.edit().clear().commit() }

    /** Case-sensitive, constant-time comparison. */
    fun matches(candidate: String): Boolean {
        val salt = prefs.getString(SALT, null)?.let(::unb64) ?: return false
        val stored = prefs.getString(HASH, null)?.let(::unb64) ?: return false
        if (candidate.length !in MIN_LEN..MAX_LEN) return false
        return MessageDigest.isEqual(hash(candidate, salt), stored)
    }

    private fun hash(key: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(key.toCharArray(), salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    companion object {
        const val MIN_LEN = 6
        const val MAX_LEN = 24
        private const val ITERATIONS = 60_000
        private const val SALT = "salt"
        private const val HASH = "hash"

        /** Returns a problem description, or null when the key is acceptable. */
        fun validate(key: String): String? = when {
            key.length < MIN_LEN -> "At least $MIN_LEN characters"
            key.length > MAX_LEN -> "At most $MAX_LEN characters"
            key.any { it.isWhitespace() } -> "No spaces"
            key.none { it.isLetter() } -> "Include at least one letter (digit-only keys look like OTP codes)"
            key.none { it.isDigit() } -> "Include at least one digit"
            else -> null
        }
    }
}
