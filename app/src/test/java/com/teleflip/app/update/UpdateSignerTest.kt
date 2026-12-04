// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Plain-JUnit tests for the pure signer comparison in [UpdateSigner].
 * The PackageManager reads in [PackageManagerSignerChecker] need
 * Robolectric + a PackageManager and are not runnable in this VM's
 * off-Gradle pipeline (same standing limit as the other Android
 * seams); the comparison logic they feed is fully covered here.
 */
class UpdateSignerTest {
    private val signatureA = "teleflip-signer-a".toByteArray()
    private val signatureB = "teleflip-signer-b".toByteArray()
    private val signatureC = "other-signer".toByteArray()

    @Test
    fun identicalSignatureListsMatch() {
        assertTrue(UpdateSigner.signaturesMatch(listOf(signatureA), listOf(signatureA)))
    }

    @Test
    fun multiSignatureListsMatchRegardlessOfOrder() {
        assertTrue(
            UpdateSigner.signaturesMatch(
                listOf(signatureA, signatureB),
                listOf(signatureB, signatureA),
            ),
        )
    }

    @Test
    fun differentSignersDoNotMatch() {
        assertFalse(UpdateSigner.signaturesMatch(listOf(signatureA), listOf(signatureC)))
    }

    @Test
    fun extraSignerOnOneSideDoesNotMatch() {
        assertFalse(
            UpdateSigner.signaturesMatch(
                listOf(signatureA),
                listOf(signatureA, signatureB),
            ),
        )
    }

    @Test
    fun emptyInstalledSideNeverMatches() {
        assertFalse(UpdateSigner.signaturesMatch(emptyList(), listOf(signatureA)))
    }

    @Test
    fun emptyApkSideNeverMatches() {
        assertFalse(UpdateSigner.signaturesMatch(listOf(signatureA), emptyList()))
    }

    @Test
    fun bothSidesEmptyNeverMatch() {
        assertFalse(UpdateSigner.signaturesMatch(emptyList(), emptyList()))
    }

    @Test
    fun sameBytesInFreshArrayMatch() {
        assertTrue(
            UpdateSigner.signaturesMatch(
                listOf(signatureA),
                listOf("teleflip-signer-a".toByteArray()),
            ),
        )
    }
}
