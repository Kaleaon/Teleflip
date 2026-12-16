// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser page-edge jump rules, kept pure
 * so they are unit-testable without a
 * WebView.
 *
 * The number keys already drive the page —
 * zoom, reader, light mode, find, page
 * scroll — but 0 and # did nothing at all,
 * and a long page could only be crossed a
 * screen at a time with 2 and 8: no way to
 * jump straight to the top or the bottom
 * the way keypad browsers have always
 * offered. Now 0 jumps to the top of the
 * page and # to the bottom, in every
 * browser mode, and the jump always says
 * where it landed — including when there
 * was nowhere to go, so the keys are never
 * silent no-ops. While the address bar has
 * focus the keys keep typing, exactly as
 * before; nothing here is stored or
 * logged, so private-mode and mini-app
 * sessions jump the same way.
 */
object BrowserPageJump {
    /** The page edge a jump key asks for. */
    enum class Edge { TOP, BOTTOM }

    /**
     * What to announce for a jump to [edge],
     * from whether the page can still scroll
     * toward that edge and whether it can
     * scroll back away from it. Both false
     * means the whole page is already on
     * screen, which is its own answer rather
     * than a claim about either edge.
     */
    fun announcement(
        edge: Edge,
        canScrollTowardEdge: Boolean,
        canScrollAwayFromEdge: Boolean,
    ): String =
        when {
            canScrollTowardEdge ->
                if (edge == Edge.TOP) "Top of page" else "Bottom of page"
            canScrollAwayFromEdge ->
                if (edge == Edge.TOP) {
                    "Already at the top of the page"
                } else {
                    "Already at the bottom of the page"
                }
            else -> "The whole page is already showing"
        }
}
