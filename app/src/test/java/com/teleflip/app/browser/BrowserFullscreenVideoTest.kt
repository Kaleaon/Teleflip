// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFullscreenVideoTest {
    @Test
    fun `first fullscreen request shows`() {
        assertEquals(
            BrowserFullscreenVideo.ShowAction.SHOW,
            BrowserFullscreenVideo.showAction(isShowing = false),
        )
    }

    @Test
    fun `second fullscreen request is refused while one shows`() {
        assertEquals(
            BrowserFullscreenVideo.ShowAction.REFUSE_ALREADY_SHOWING,
            BrowserFullscreenVideo.showAction(isShowing = true),
        )
    }

    @Test
    fun `hide only acts when a view is showing`() {
        assertTrue(BrowserFullscreenVideo.shouldHide(isShowing = true))
        assertFalse(BrowserFullscreenVideo.shouldHide(isShowing = false))
    }

    @Test
    fun `back exits fullscreen only while it shows`() {
        assertTrue(BrowserFullscreenVideo.backExitsFullscreen(isShowing = true))
        assertFalse(BrowserFullscreenVideo.backExitsFullscreen(isShowing = false))
    }
}
