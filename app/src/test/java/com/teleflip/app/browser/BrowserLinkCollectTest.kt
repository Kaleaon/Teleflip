// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLinkCollectTest {
    @Test
    fun `a collect in the current generation may speak`() {
        assertTrue(BrowserLinkCollect.isCurrent(started = 3, current = 3))
    }

    @Test
    fun `a collect from an older generation is stale`() {
        assertFalse(BrowserLinkCollect.isCurrent(started = 3, current = 4))
        assertFalse(BrowserLinkCollect.isCurrent(started = 3, current = 2))
    }

    @Test
    fun `a current reader count applies while reader mode is on`() {
        assertTrue(
            BrowserLinkCollect.shouldApplyReaderCount(
                started = 3,
                current = 3,
                readerModeOn = true,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a reader count that arrives after moving on is dropped`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyReaderCount(
                started = 3,
                current = 4,
                readerModeOn = true,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a reader count is dropped once reader mode is off`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyReaderCount(
                started = 3,
                current = 3,
                readerModeOn = false,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a reader count is dropped once the browser is gone`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyReaderCount(
                started = 3,
                current = 3,
                readerModeOn = true,
                activityGone = true,
            ),
        )
    }

    @Test
    fun `a current page-finished count applies while light mode is off`() {
        assertTrue(
            BrowserLinkCollect.shouldApplyPageCount(
                started = 3,
                current = 3,
                lightModeOn = false,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a page-finished count that arrives after moving on is dropped`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyPageCount(
                started = 3,
                current = 4,
                lightModeOn = false,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a page-finished count is dropped once light mode is on`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyPageCount(
                started = 3,
                current = 3,
                lightModeOn = true,
                activityGone = false,
            ),
        )
    }

    @Test
    fun `a page-finished count is dropped once the browser is gone`() {
        assertFalse(
            BrowserLinkCollect.shouldApplyPageCount(
                started = 3,
                current = 3,
                lightModeOn = false,
                activityGone = true,
            ),
        )
    }
}
