// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNewWindowTest {
    @Test
    fun `web address loads in this window`() {
        assertEquals(
            BrowserNewWindow.Action.LOAD_IN_PLACE,
            BrowserNewWindow.actionFor("https://example.com/sign-in"),
        )
        assertEquals(
            BrowserNewWindow.Action.LOAD_IN_PLACE,
            BrowserNewWindow.actionFor("  http://example.com  "),
        )
    }

    @Test
    fun `phone address goes to the phone apps`() {
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("tel:+13095550100"),
        )
        assertEquals(
            BrowserNewWindow.Action.OPEN_EXTERNALLY,
            BrowserNewWindow.actionFor("mailto:joe@example.com"),
        )
    }

    @Test
    fun `dangerous address is refused`() {
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("file:///data/data/com.teleflip.app/"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("javascript:alert(1)"),
        )
        assertEquals(
            BrowserNewWindow.Action.BLOCK,
            BrowserNewWindow.actionFor("intent://scan/#Intent;scheme=zxing;end"),
        )
    }

    @Test
    fun `blank first address waits for the real one`() {
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor("about:blank"),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor("  ABOUT:BLANK  "),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor(""),
        )
        assertEquals(
            BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            BrowserNewWindow.actionFor(null),
        )
    }

    @Test
    fun `window opens only while browser is there`() {
        assertTrue(BrowserNewWindow.shouldOpen(activityGone = false))
        assertFalse(BrowserNewWindow.shouldOpen(activityGone = true))
    }

    @Test
    fun `real address applies while browser is there`() {
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.LOAD_IN_PLACE,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.OPEN_EXTERNALLY,
            ),
        )
        assertTrue(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.BLOCK,
            ),
        )
    }

    @Test
    fun `waiting address never applies`() {
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = false,
                BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.WAIT_FOR_ADDRESS,
            ),
        )
    }

    @Test
    fun `late address after leaving applies nothing`() {
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.LOAD_IN_PLACE,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.OPEN_EXTERNALLY,
            ),
        )
        assertFalse(
            BrowserNewWindow.shouldApply(
                activityGone = true,
                BrowserNewWindow.Action.BLOCK,
            ),
        )
    }

    @Test
    fun `close goes back only while browser is there`() {
        assertTrue(BrowserNewWindow.shouldClose(activityGone = false))
        assertFalse(BrowserNewWindow.shouldClose(activityGone = true))
    }
}
