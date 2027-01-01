// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftGuardPolicyTest {
    @Test
    fun sendInsideOpenWindowWithUnchangedDraftIsBlocked() {
        assertTrue(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello",
                openedAtMs = 1_000L,
                nowMs = 1_100L,
            ),
        )
    }

    @Test
    fun sendAfterOpenWindowIsAllowed() {
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello",
                openedAtMs = 1_000L,
                nowMs = 1_000L + DraftGuardPolicy.OPEN_SEND_GUARD_MS + 1L,
            ),
        )
    }

    @Test
    fun sendAfterEditingDraftIsAllowed() {
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "hello",
                currentText = "hello there",
                openedAtMs = 1_000L,
                nowMs = 1_100L,
            ),
        )
    }

    @Test
    fun noRestoredDraftNeverBlocks() {
        assertFalse(
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = "",
                currentText = "hello",
                openedAtMs = 1_000L,
                nowMs = 1_100L,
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
