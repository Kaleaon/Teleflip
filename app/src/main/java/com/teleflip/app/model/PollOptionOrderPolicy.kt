// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Display order for poll options (slice 578).
 * TdApi.Poll.optionOrder was dropped in every
 * poll mapping: it lists the 0-based option
 * identifiers in the order the options must
 * be shown (empty means keep the original
 * order), so a poll Telegram shuffles --
 * quizzes especially -- rendered in raw
 * order instead of the mandated one. The
 * reorder happens once, where TdApi.Poll
 * becomes PollOptions, and each option keeps
 * its original identifier so voting, the
 * voters lookup, and the quiz correct-answer
 * mark still address the option Joe picked,
 * never the row it happens to sit in. A
 * malformed order (wrong size, duplicate, or
 * out-of-range identifier) falls back to the
 * original order rather than dropping or
 * repeating an option. Pure, plain-JUnit
 * testable.
 */
object PollOptionOrderPolicy {
    /**
     * Original option identifiers in display
     * order: [optionOrder] when it is a valid
     * permutation of 0 until [optionCount],
     * otherwise the identity order.
     */
    fun orderedIndices(
        optionCount: Int,
        optionOrder: IntArray?,
    ): List<Int> {
        val identity = (0 until optionCount).toList()
        if (optionOrder == null || optionOrder.size != optionCount) {
            return identity
        }
        val seen = BooleanArray(optionCount)
        for (index in optionOrder) {
            if (index !in 0 until optionCount || seen[index]) {
                return identity
            }
            seen[index] = true
        }
        return optionOrder.toList()
    }

    /**
     * The 0-based identifier TDLib expects for
     * [option] shown at [displayIndex]: the
     * stored original index when known, else
     * the display position itself (legacy
     * caches and unshuffled polls, where the
     * two are the same).
     */
    fun optionId(
        option: PollOption,
        displayIndex: Int,
    ): Int = if (option.originalIndex >= 0) option.originalIndex else displayIndex
}
