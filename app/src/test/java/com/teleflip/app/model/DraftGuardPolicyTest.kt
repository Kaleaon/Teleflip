// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftGuardPolicyTest {
    @Test
    fun firstSendWithUnchangedDraftIsBlocked() {
        assertTrue(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello",
                guardArmed = true,
            ),
        )
    }

    @Test
    fun sendAfterGuardDisarmedIsAllowed() {
        // The guard is not time-based: a freeze during open cannot
        // expire it. Only the caller disarming it after blocking the
        // first attempt lets the deliberate second press through.
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello",
                guardArmed = false,
            ),
        )
    }

    @Test
    fun sendAfterEditingDraftIsAllowed() {
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello there",
                guardArmed = true,
            ),
        )
    }

    @Test
    fun noRestoredDraftNeverBlocks() {
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "",
                currentText = "hello",
                guardArmed = true,
            ),
        )
    }

    @Test
    fun backWithUntouchedRestoredDraftPreservesIt() {
        assertTrue(
            DraftGuardPolicy.shouldPreserveDraftOnExit(
                restoredDraft = "hello",
                currentText = "",
                editedSinceRestore = false,
            ),
        )
    }

    @Test
    fun backAfterUserClearsDraftDoesNotPreserve() {
        assertFalse(
            DraftGuardPolicy.shouldPreserveDraftOnExit(
                restoredDraft = "hello",
                currentText = "",
                editedSinceRestore = true,
            ),
        )
    }

    @Test
    fun backWithDraftStillInBoxSavesNormally() {
        assertFalse(
            DraftGuardPolicy.shouldPreserveDraftOnExit(
                restoredDraft = "hello",
                currentText = "hello",
                editedSinceRestore = false,
            ),
        )
    }
}
