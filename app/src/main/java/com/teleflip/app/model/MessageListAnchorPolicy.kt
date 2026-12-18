// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Message-list scroll anchor across bottom-bar swaps (Joe,
 * Dec 18 2026: tapping record on a voice note shot the view
 * randomly far up the previous-message list). Showing the
 * recording bar hides the compose box, which changes the
 * RecyclerView height and moves focus out of the list; the
 * stackFromEnd layout manager then re-anchors on relayout
 * and the reading position is lost. The fix captures the
 * first visible message and its pixel offset before the
 * swap and restores that exact anchor after it, so starting,
 * stopping, cancelling or sending a voice note never moves
 * the list under Joe.
 * Pure: no Android classes, plain-JUnit testable.
 */
object MessageListAnchorPolicy {
    /** First visible adapter position + its offset from the list top. */
    data class Anchor(
        val position: Int,
        val offsetPx: Int,
    )

    /**
     * Anchor to restore after a bar swap, or null when there
     * is nothing to restore (no anchor captured, or the list
     * is empty). A position past the end (messages removed
     * while recording) clamps to the last message.
     */
    fun restoreTarget(
        anchor: Anchor?,
        itemCount: Int,
    ): Anchor? {
        if (anchor == null || itemCount <= 0) return null
        if (anchor.position < 0) return null
        return Anchor(
            position = anchor.position.coerceAtMost(itemCount - 1),
            offsetPx = anchor.offsetPx,
        )
    }

    /**
     * True when the list drifted from [anchor] during the
     * swap and the restore scroll is needed. Same position
     * and offset means the relayout kept the reading place
     * and no scroll should be forced.
     */
    fun drifted(
        anchor: Anchor,
        currentPosition: Int,
        currentOffsetPx: Int,
    ): Boolean = currentPosition != anchor.position || currentOffsetPx != anchor.offsetPx
}
