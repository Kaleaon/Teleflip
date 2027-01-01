// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Guards against the two draft-loss paths Joe reported Dec 31, 2026:
 * opening a chat auto-sending its restored draft, and Back erasing a
 * draft that was never edited. Pure policy so both rules are unit
 * testable without Android views.
 */
object DraftGuardPolicy {

    /**
     * True for the FIRST send attempt after opening while the compose
     * text is still exactly the restored draft. Deliberately not
     * time-based (Antigravity review Dec 31, 2026): a main-thread
     * freeze during open longer than any fixed window would let the
     * queued opening press send the draft. The caller disarms the
     * guard when it blocks, so the user's next, deliberate Send
     * press goes through; editing the text also goes through.
     */
    fun shouldBlockSendOnOpen(
        restoredDraft: String,
        currentText: String,
        guardArmed: Boolean,
    ): Boolean {
        if (!guardArmed || restoredDraft.isBlank()) return false
        return currentText.trim() == restoredDraft.trim()
    }

    /**
     * True when leaving a conversation must keep the saved draft as-is:
     * a draft was restored, the compose box reads empty at exit, and
     * the user never edited it. An empty box in that state is a view
     * teardown artifact, not the user clearing their draft. If they
     * did edit (including deleting everything themselves), the empty
     * text is theirs and the draft clears.
     */
    fun shouldPreserveDraftOnExit(
        restoredDraft: String,
        currentText: String,
        editedSinceRestore: Boolean,
    ): Boolean = restoredDraft.isNotBlank() && currentText.isBlank() && !editedSinceRestore
}
