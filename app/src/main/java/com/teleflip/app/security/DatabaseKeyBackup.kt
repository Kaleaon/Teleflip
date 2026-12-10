// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.util.Base64

/**
 * Backup file format for the raw TDLib database key (parity queue A1,
 * SD-card session backup; Joe's order Dec 7, 2026).
 *
 * The database key normally never exists in plaintext outside memory:
 * it is wrapped by an Android Keystore key (see [DatabaseKeyStore]).
 * That wrapping key is erased with the app, so a session backup that
 * must restore after an erase/reinstall has to carry the raw key next
 * to the backed-up database — otherwise the restored database can
 * never be opened. This file is that carry format: a header line
 * naming the format and version, then the 32 key bytes in Base64.
 *
 * The backup folder holding this file is therefore as sensitive as
 * the signed-in session itself. Callers must warn the user plainly
 * before writing it, and must never log the encoded form.
 *
 * Integrity of the file on the card is covered by the session
 * backup's SHA-256 manifest (see SessionBackup); this format only
 * has to reject anything that is not exactly a v1 key file, so a
 * truncated, swapped, or hand-edited file fails closed instead of
 * importing a wrong key over a good database.
 *
 * Pure JVM (no Android classes) so it is covered by the off-Gradle
 * pure suite. `java.util.Base64` needs API 26+; minSdk is 26.
 */
object DatabaseKeyBackup {
    /** File name used inside the backup's settings section. */
    const val FILE_NAME = "database-key.txt"

    private const val HEADER = "teleflip-database-key-backup v1"

    /**
     * Encode [key] as backup file text, or null when [key] is not
     * [TdlibDatabaseKey.KEY_BYTES] long. The result is a secret:
     * write it only into the user-confirmed backup folder.
     */
    fun encode(key: ByteArray): String? {
        if (key.size != TdlibDatabaseKey.KEY_BYTES) return null
        val encoded = Base64.getEncoder().encodeToString(key)
        return "$HEADER\n$encoded\n"
    }

    /**
     * Decode backup file text produced by [encode]. Returns the raw
     * key, or null for anything else — wrong header, extra content,
     * malformed Base64, or a decoded length other than
     * [TdlibDatabaseKey.KEY_BYTES]. Never throws.
     */
    fun decode(text: String): ByteArray? {
        val lines = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size != 2 || lines[0] != HEADER) return null
        val key =
            try {
                Base64.getDecoder().decode(lines[1])
            } catch (_: IllegalArgumentException) {
                return null
            }
        return if (key.size == TdlibDatabaseKey.KEY_BYTES) key else null
    }
}
