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

    /**
     * A targeted range update for a FULL_REPLACE-sized swap whose
     * actual change is small (Dec 12 2026 render audit, Joe's
     * "scroll through any text" report): a deep conversation
     * re-emitting with one appended/edited message used to get
     * notifyDataSetChanged, rebinding every visible row and
     * relayouting the whole list on every emission. Trimming the
     * common prefix/suffix (same item, same contents) leaves the
     * changed middle; when that middle is within the diff ceiling
     * it can be dispatched as one range insert/remove/change,
     * which preserves recycling and D-pad focus. A middle larger
     * than the ceiling returns null and the caller falls back to
     * the wholesale replace.
     */
    data class RangePlan(
        val prefix: Int,
        val oldMiddle: Int,
        val newMiddle: Int,
    )

    fun <T> rangePlan(
        oldList: List<T>,
        newList: List<T>,
        sameItemAndContents: (T, T) -> Boolean,
    ): RangePlan? {
        var prefix = 0
        val maxPrefix = minOf(oldList.size, newList.size)
        while (prefix < maxPrefix && sameItemAndContents(oldList[prefix], newList[prefix])) {
            prefix++
        }
        var suffix = 0
        val maxSuffix = minOf(oldList.size - prefix, newList.size - prefix)
        while (suffix < maxSuffix &&
            sameItemAndContents(
                oldList[oldList.size - 1 - suffix],
                newList[newList.size - 1 - suffix],
            )
        ) {
            suffix++
        }
        val oldMiddle = oldList.size - prefix - suffix
        val newMiddle = newList.size - prefix - suffix
        if (oldMiddle + newMiddle > MAX_DIFF_ITEMS) return null
        return RangePlan(prefix, oldMiddle, newMiddle)
    }
}
