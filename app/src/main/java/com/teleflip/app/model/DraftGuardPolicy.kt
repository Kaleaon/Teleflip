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
    /** Window after a conversation opens during which an unchanged restored draft cannot send. */
    const val OPEN_SEND_GUARD_MS: Long = 800L

    /**
     * True when a send attempt lands inside the open guard window with
     * the compose text still exactly the restored draft. The key press
     * that opened the chat (or its release / a habitual second press)
     * must never be the press that sends the draft; a deliberate Send
     * after the window, or after editing the text, goes through.
     */
    fun shouldBlockSendOnOpen(
        restoredDraft: String,
        currentText: String,
        openedAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (restoredDraft.isBlank() || openedAtMs <= 0L) return false
        if (currentText.trim() != restoredDraft.trim()) return false
        val elapsed = nowMs - openedAtMs
        return elapsed in 0..OPEN_SEND_GUARD_MS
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
