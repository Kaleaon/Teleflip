package com.teleflip.app.model

/**
 * When a list update may go through DiffUtil (bug-report triage
 * Dec 10 2026, group #3): a CRASH OutOfMemoryError in
 * `DiffUtil$Snake.toDiagonal` on the AsyncListDiffer background
 * thread, 48 MiB heap on the SC3218. ListAdapter always diffs —
 * with move detection on — no matter how large the lists are, and
 * TeleFlip's lists are unbounded: a deep-paged chat list, or a
 * conversation with ~12k loaded messages. Myers diff cost and its
 * snake/diagonal allocations grow with the edit distance, and the
 * move-detection second pass is quadratic in the changed set, so a
 * big jump (folder switch, conversation open, deep page landing)
 * allocates against a heap that is already nearly full.
 *
 * The bound: diff only when old + new stays within [MAX_DIFF_ITEMS]
 * (normal chat-list and message-window updates, where item-level
 * updates preserve D-pad focus best). Anything larger — or an
 * empty side, where there is nothing to preserve — replaces the
 * whole list with one notifyDataSetChanged; the adapters' existing
 * focus-restore wrapper re-focuses by id afterwards. Move
 * detection is off in both paths: a moved row rebinds as
 * remove+insert, which is invisible on a keypad list and skips
 * the quadratic pass entirely.
 */
object ListDiffPolicy {
    enum class Strategy {
        DIFF,
        FULL_REPLACE,
    }

    /** Old + new item ceiling for a DiffUtil pass. */
    const val MAX_DIFF_ITEMS = 2000

    fun strategy(
        oldSize: Int,
        newSize: Int,
    ): Strategy =
        if (oldSize == 0 || newSize == 0 || oldSize + newSize > MAX_DIFF_ITEMS) {
            Strategy.FULL_REPLACE
        } else {
            Strategy.DIFF
        }
}
