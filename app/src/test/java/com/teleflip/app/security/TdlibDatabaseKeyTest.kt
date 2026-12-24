// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.spec.SecretKeySpec

class TdlibDatabaseKeyTest {
    private val wrappingKey = SecretKeySpec(ByteArray(16) { 0x2A.toByte() }, "AES")
    private val otherWrappingKey = SecretKeySpec(ByteArray(16) { 0x51.toByte() }, "AES")

    @Test
    fun testGenerateReturns32UniqueBytes() {
        val first = TdlibDatabaseKey.generate()
        val second = TdlibDatabaseKey.generate()
        assertEquals(TdlibDatabaseKey.KEY_BYTES, first.size)
        assertEquals(TdlibDatabaseKey.KEY_BYTES, second.size)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun testEnvelopeRoundTrip() {
        val key = TdlibDatabaseKey.generate()
        val stored = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)
        assertNotNull(stored)
        assertTrue(stored!!.startsWith("v1."))
        assertArrayEquals(key, TdlibDatabaseKey.decryptFromStorage(stored, wrappingKey))
    }

    @Test
    fun testEnvelopeWrappingIsRandomized() {
        val key = TdlibDatabaseKey.generate()
        val first = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)
        val second = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)
        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first, second)
        assertArrayEquals(key, TdlibDatabaseKey.decryptFromStorage(first, wrappingKey))
        assertArrayEquals(key, TdlibDatabaseKey.decryptFromStorage(second, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsWrongLengthKey() {
        assertNull(TdlibDatabaseKey.encryptForStorage(ByteArray(31), wrappingKey))
        assertNull(TdlibDatabaseKey.encryptForStorage(ByteArray(33), wrappingKey))
        assertNull(TdlibDatabaseKey.encryptForStorage(ByteArray(0), wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsTamperedCiphertext() {
        val key = TdlibDatabaseKey.generate()
        val stored = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)!!
        val tampered = tamperLastChar(stored, 2)
        assertNull(TdlibDatabaseKey.decryptFromStorage(tampered, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsTamperedIv() {
        val key = TdlibDatabaseKey.generate()
        val stored = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)!!
        val tampered = tamperLastChar(stored, 1)
        assertNull(TdlibDatabaseKey.decryptFromStorage(tampered, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsWrongWrappingKey() {
        val key = TdlibDatabaseKey.generate()
        val stored = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)!!
        assertNull(TdlibDatabaseKey.decryptFromStorage(stored, otherWrappingKey))
    }

    @Test
    fun testEnvelopeRejectsMalformedBlobs() {
        val key = TdlibDatabaseKey.generate()
        val stored = TdlibDatabaseKey.encryptForStorage(key, wrappingKey)!!
        assertNull(TdlibDatabaseKey.decryptFromStorage(null, wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("garbage", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("v1.only-two-parts", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("v1.a.b.c", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("v2.${stored.substringAfter(".")}", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("v1.!!!not-base64!!!.${stored.substringAfterLast(".")}", wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage("v1.${stored.substringAfter(".").substringBefore(".")}.", wrappingKey))
    }

    @Test
    fun testResolveUsesStoredKey() {
        val key = TdlibDatabaseKey.generate()
        val withDb = TdlibDatabaseKey.resolve(dbExisted = true, storedKey = key, hadStoredBlob = true, wrappingAvailable = true)
        assertTrue(withDb is TdlibDatabaseKey.Resolution.UseKey)
        assertArrayEquals(key, (withDb as TdlibDatabaseKey.Resolution.UseKey).key)
        val withoutDb = TdlibDatabaseKey.resolve(dbExisted = false, storedKey = key, hadStoredBlob = true, wrappingAvailable = true)
        assertTrue(withoutDb is TdlibDatabaseKey.Resolution.UseKey)
        assertArrayEquals(key, (withoutDb as TdlibDatabaseKey.Resolution.UseKey).key)
    }

    @Test
    fun testResolveLegacyWhenDbExistsWithoutKey() {
        val resolution = TdlibDatabaseKey.resolve(dbExisted = true, storedKey = null, hadStoredBlob = false, wrappingAvailable = true)
        assertEquals(TdlibDatabaseKey.Resolution.LegacyNoKey, resolution)
    }

    @Test
    fun testResolveGeneratesWhenNoDbAndNoKey() {
        val resolution = TdlibDatabaseKey.resolve(dbExisted = false, storedKey = null, hadStoredBlob = false, wrappingAvailable = true)
        assertEquals(TdlibDatabaseKey.Resolution.GenerateNew, resolution)
    }

    @Test
    fun testResolveResetsWhenBlobUndecryptable() {
        val withDb = TdlibDatabaseKey.resolve(dbExisted = true, storedKey = null, hadStoredBlob = true, wrappingAvailable = true)
        assertEquals(TdlibDatabaseKey.Resolution.KeyLostReset, withDb)
        val withoutDb = TdlibDatabaseKey.resolve(dbExisted = false, storedKey = null, hadStoredBlob = true, wrappingAvailable = true)
        assertEquals(TdlibDatabaseKey.Resolution.KeyLostReset, withoutDb)
    }

    @Test
    fun testResolveDefersWhenWrappingUnavailable() {
        assertEquals(
            TdlibDatabaseKey.Resolution.DeferUnencrypted,
            TdlibDatabaseKey.resolve(dbExisted = true, storedKey = null, hadStoredBlob = false, wrappingAvailable = false),
        )
        assertEquals(
            TdlibDatabaseKey.Resolution.DeferUnencrypted,
            TdlibDatabaseKey.resolve(dbExisted = false, storedKey = null, hadStoredBlob = false, wrappingAvailable = false),
        )
    }

    @Test
    fun testResolveLocksEncryptedSessionWhenWrappingUnavailable() {
        // A stored blob means an encrypted database: an empty key
        // cannot open it, so the launch must lock instead of
        // looking logged out — whether or not the directory is
        // currently present (a fresh one would shadow the session).
        assertEquals(
            TdlibDatabaseKey.Resolution.SessionLocked,
            TdlibDatabaseKey.resolve(dbExisted = true, storedKey = null, hadStoredBlob = true, wrappingAvailable = false),
        )
        assertEquals(
            TdlibDatabaseKey.Resolution.SessionLocked,
            TdlibDatabaseKey.resolve(dbExisted = false, storedKey = null, hadStoredBlob = true, wrappingAvailable = false),
        )
    }

    @Test
    fun testQuarantineMovesDatabaseAsidePreservingContents() {
        val parent = Files.createTempDirectory("teleflip-keylost").toFile()
        try {
            val dbDir = File(parent, "tdlib_12345")
            assertTrue(dbDir.mkdirs())
            File(dbDir, "td.binlog").writeText("session")
            val quarantined = TdlibDatabaseKey.quarantineDatabaseDir(dbDir, 1_700_000_000_000L)
            assertNotNull(quarantined)
            assertEquals("tdlib_12345.keylost-1700000000000", quarantined!!.name)
            assertFalse(dbDir.exists())
            assertEquals("session", File(quarantined, "td.binlog").readText())
        } finally {
            parent.deleteRecursively()
        }
    }

    @Test
    fun testQuarantinePicksUnusedNameWhenTargetExists() {
        val parent = Files.createTempDirectory("teleflip-keylost").toFile()
        try {
            val dbDir = File(parent, "tdlib_12345")
            assertTrue(dbDir.mkdirs())
            assertTrue(File(parent, "tdlib_12345.keylost-42").mkdirs())
            assertTrue(File(parent, "tdlib_12345.keylost-42-2").mkdirs())
            val quarantined = TdlibDatabaseKey.quarantineDatabaseDir(dbDir, 42L)
            assertNotNull(quarantined)
            assertEquals("tdlib_12345.keylost-42-3", quarantined!!.name)
            assertFalse(dbDir.exists())
        } finally {
            parent.deleteRecursively()
        }
    }

    @Test
    fun testQuarantineMissingDatabaseReturnsNull() {
        val parent = Files.createTempDirectory("teleflip-keylost").toFile()
        try {
            assertNull(TdlibDatabaseKey.quarantineDatabaseDir(File(parent, "tdlib_12345"), 42L))
        } finally {
            parent.deleteRecursively()
        }
    }

    /** Flip the last base64 char of part [partIndex] (0-based) to a different valid char. */
    private fun tamperLastChar(
        stored: String,
        partIndex: Int,
    ): String {
        val parts = stored.split(".").toMutableList()
        val part = parts[partIndex]
        val replacement = if (part.last() == 'A') 'B' else 'A'
        parts[partIndex] = part.dropLast(1) + replacement
        return parts.joinToString(".")
    }
}
