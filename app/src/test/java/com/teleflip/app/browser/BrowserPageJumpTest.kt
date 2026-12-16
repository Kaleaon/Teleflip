// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPageJumpTest {
    @Test
    fun `a jump that can move names the edge it lands on`() {
        assertEquals(
            "Top of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = true, canScrollAwayFromEdge = true),
        )
        assertEquals(
            "Bottom of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = true, canScrollAwayFromEdge = true),
        )
    }

    @Test
    fun `a jump from the far edge still names its landing edge`() {
        assertEquals(
            "Top of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = true, canScrollAwayFromEdge = false),
        )
        assertEquals(
            "Bottom of page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = true, canScrollAwayFromEdge = false),
        )
    }

    @Test
    fun `a jump with nowhere to go says so instead of staying silent`() {
        assertEquals(
            "Already at the top of the page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = false, canScrollAwayFromEdge = true),
        )
        assertEquals(
            "Already at the bottom of the page",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = false, canScrollAwayFromEdge = true),
        )
    }

    @Test
    fun `a page that fits the screen is its own answer for both keys`() {
        assertEquals(
            "The whole page is already showing",
            BrowserPageJump.announcement(BrowserPageJump.Edge.TOP, canScrollTowardEdge = false, canScrollAwayFromEdge = false),
        )
        assertEquals(
            "The whole page is already showing",
            BrowserPageJump.announcement(BrowserPageJump.Edge.BOTTOM, canScrollTowardEdge = false, canScrollAwayFromEdge = false),
        )
    }
}
