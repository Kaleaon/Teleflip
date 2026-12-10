// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunRestoreOfferTest {
    @Test
    fun offersOnFirstWaitPhoneNumberWithCandidateAndPermission() {
        assertTrue(
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = true,
                alreadyOffered = false,
                hasStoragePermission = true,
            ) { true },
        )
    }

    @Test
    fun skipsWithoutCandidate() {
        assertFalse(
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = true,
                alreadyOffered = false,
                hasStoragePermission = true,
            ) { false },
        )
    }

    @Test
    fun neverOffersTwiceInOneProcess() {
        var scanned = false
        assertFalse(
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = true,
                alreadyOffered = true,
                hasStoragePermission = true,
            ) {
                scanned = true
                true
            },
        )
        assertFalse("candidate scan must not run once offered", scanned)
    }

    @Test
    fun neverOffersOutsideWaitPhoneNumber() {
        var scanned = false
        assertFalse(
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = false,
                alreadyOffered = false,
                hasStoragePermission = true,
            ) {
                scanned = true
                true
            },
        )
        assertFalse("candidate scan must not run mid-login", scanned)
    }

    @Test
    fun skipsSilentlyWithoutStoragePermission() {
        var scanned = false
        assertFalse(
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = true,
                alreadyOffered = false,
                hasStoragePermission = false,
            ) {
                scanned = true
                true
            },
        )
        assertFalse("candidate scan must not run without permission", scanned)
    }
}
