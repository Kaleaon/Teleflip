// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Pure tests for the SD-card session backup key file (parity A1):
 * the raw database key must round-trip exactly, and anything that is
 * not exactly a v1 key file must be refused so a corrupt or swapped
 * file can never import a wrong key over a restored database.
 */
class DatabaseKeyBackupTest {
    private fun sampleKey(): ByteArray = ByteArray(TdlibDatabaseKey.KEY_BYTES) { (it * 7 + 1).toByte() }

    @Test
    fun roundTripPreservesKey() {
        val key = sampleKey()
        val encoded = DatabaseKeyBackup.encode(key)
        assertTrue(encoded != null)
        assertArrayEquals(key, DatabaseKeyBackup.decode(encoded!!))
    }

    @Test
    fun encodedFormCarriesHeaderAndOneBase64Line() {
        val encoded = DatabaseKeyBackup.encode(sampleKey())!!
        val lines = encoded.trim().lines()
        assertEquals(2, lines.size)
        assertEquals("teleflip-database-key-backup v1", lines[0])
        assertEquals(
            TdlibDatabaseKey.KEY_BYTES,
            Base64.getDecoder().decode(lines[1]).size,
        )
    }

    @Test
    fun encodeRefusesWrongLengthKeys() {
        assertNull(DatabaseKeyBackup.encode(ByteArray(0)))
        assertNull(DatabaseKeyBackup.encode(ByteArray(TdlibDatabaseKey.KEY_BYTES - 1)))
        assertNull(DatabaseKeyBackup.encode(ByteArray(TdlibDatabaseKey.KEY_BYTES + 1)))
    }

    @Test
    fun decodeRefusesWrongHeader() {
        val encoded = DatabaseKeyBackup.encode(sampleKey())!!
        assertNull(DatabaseKeyBackup.decode(encoded.replace("v1", "v2")))
        assertNull(DatabaseKeyBackup.decode(encoded.replace("teleflip", "other")))
        assertNull(DatabaseKeyBackup.decode(Base64.getEncoder().encodeToString(sampleKey())))
    }

    @Test
    fun decodeRefusesMalformedBase64() {
        assertNull(DatabaseKeyBackup.decode("teleflip-database-key-backup v1\n!!!not-base64!!!\n"))
        assertNull(DatabaseKeyBackup.decode("teleflip-database-key-backup v1\n"))
        assertNull(DatabaseKeyBackup.decode(""))
    }

    @Test
    fun decodeRefusesWrongDecodedLength() {
        val short = Base64.getEncoder().encodeToString(ByteArray(16))
        val long = Base64.getEncoder().encodeToString(ByteArray(64))
        assertNull(DatabaseKeyBackup.decode("teleflip-database-key-backup v1\n$short\n"))
        assertNull(DatabaseKeyBackup.decode("teleflip-database-key-backup v1\n$long\n"))
    }

    @Test
    fun decodeRefusesExtraContent() {
        val encoded = DatabaseKeyBackup.encode(sampleKey())!!
        assertNull(DatabaseKeyBackup.decode(encoded + "extra\n"))
        assertNull(DatabaseKeyBackup.decode("junk\n" + encoded))
    }

    @Test
    fun decodeToleratesSurroundingWhitespace() {
        val key = sampleKey()
        val encoded = DatabaseKeyBackup.encode(key)!!
        assertArrayEquals(key, DatabaseKeyBackup.decode("\n  " + encoded.replace("\n", "  \n") + "\n"))
    }
}
