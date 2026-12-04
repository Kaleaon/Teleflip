// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted, stretched passcode hashing (standards gap SEC-06).
 *
 * The old format was a single unsalted SHA-256 of the PIN, stored as 64
 * hex chars in plain prefs: a 4-digit PIN has 10,000 possibilities, so
 * the old hash was brute-forced offline in milliseconds once the prefs
 * file was extracted (SEC-04/SEC-05). The new format is PBKDF2-HmacSHA256
 * with a per-install random salt and 100,000 iterations, stored as
 * `pbkdf2-sha256$<iterations>$<base64 salt>$<base64 hash>`.
 *
 * PBKDF2WithHmacSHA256 and java.util.Base64 both need API 26+; the app's
 * minSdk is 26, so no new dependency is needed. This file is pure JVM
 * (no Android classes) so it is covered by the off-Gradle pure suite.
 *
 * Migration is transparent, not a re-set prompt: [upgradeIfLegacy]
 * verifies a PIN against a legacy hash and, on success, returns the same
 * PIN re-hashed in the new format, so the stored hash is upgraded the
 * first time the user unlocks after the update. The user keeps the same
 * PIN, no extra keypad dialogs are added, and a dismissed prompt can
 * never leave the weak hash in place. A legacy hash that never verifies
 * stays legacy until the user unlocks or changes the PIN.
 */
object PasscodeHash {
    /** KDF iterations: ~0.1-0.3 s on Go-class hardware, once per unlock. */
    const val ITERATIONS: Int = 100_000

    /** Salt size in bytes (128-bit, per-install random). */
    const val SALT_BYTES: Int = 16

    /** Derived-key size in bytes (256-bit). */
    const val HASH_BYTES: Int = 32

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val SCHEME = "pbkdf2-sha256"

    /** Upper bound accepted when parsing a stored iteration count. */
    private const val MAX_ITERATIONS = 1_000_000

    private const val LEGACY_HEX_LENGTH = 64

    /** A fresh per-install random salt. */
    fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        return salt
    }

    /** Hash [pin] in the current format, with a fresh random salt. */
    fun hash(pin: String): String = hash(pin, generateSalt(), ITERATIONS)

    internal fun hash(
        pin: String,
        salt: ByteArray,
        iterations: Int,
    ): String {
        val derived = derive(pin, salt, iterations)
        val encoder = Base64.getEncoder().withoutPadding()
        return "$SCHEME\$$iterations\$${encoder.encodeToString(salt)}\$${encoder.encodeToString(derived)}"
    }

    /** True when [stored] is in the current `pbkdf2-sha256$...` format. */
    fun isCurrentFormat(stored: String?): Boolean = stored != null && stored.startsWith("$SCHEME\$")

    /** True when [stored] is the old unsalted SHA-256 hex format. */
    fun isLegacyFormat(stored: String?): Boolean {
        if (stored == null || stored.length != LEGACY_HEX_LENGTH) return false
        return stored.all { it in '0'..'9' || it in 'a'..'f' }
    }

    /**
     * Verify [pin] against [stored] in either format.
     * Returns false for null, malformed, or non-matching values — never throws.
     */
    fun verify(
        pin: String,
        stored: String?,
    ): Boolean {
        if (stored == null) return false
        return if (isLegacyFormat(stored)) verifyLegacy(pin, stored) else verifyCurrent(pin, stored)
    }

    /**
     * If [stored] is a legacy hash and [pin] matches it, return the same
     * PIN re-hashed in the current format; null otherwise (wrong PIN, or
     * already in the current format). Lets the caller upgrade the stored
     * hash in place on the next successful unlock.
     */
    fun upgradeIfLegacy(
        pin: String,
        stored: String?,
    ): String? {
        if (stored == null || !isLegacyFormat(stored)) return null
        return if (verifyLegacy(pin, stored)) hash(pin) else null
    }

    /** Verify against a legacy unsalted SHA-256 hex hash. */
    fun verifyLegacy(
        pin: String,
        legacyHex: String,
    ): Boolean =
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val hashBytes = digest.digest(pin.toByteArray(Charsets.UTF_8))
            val hex = hashBytes.joinToString("") { "%02x".format(it) }
            MessageDigest.isEqual(hex.toByteArray(Charsets.UTF_8), legacyHex.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }

    private fun verifyCurrent(
        pin: String,
        stored: String,
    ): Boolean {
        return try {
            val parts = stored.split("$")
            if (parts.size != 4 || parts[0] != SCHEME) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            if (iterations <= 0 || iterations > MAX_ITERATIONS) return false
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[2])
            val expected = decoder.decode(parts[3])
            if (salt.isEmpty() || expected.isEmpty()) return false
            val derived = derive(pin, salt, iterations)
            MessageDigest.isEqual(derived, expected)
        } catch (_: Exception) {
            false
        }
    }

    private fun derive(
        pin: String,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, HASH_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
