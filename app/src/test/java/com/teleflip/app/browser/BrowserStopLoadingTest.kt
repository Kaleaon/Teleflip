// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserStopLoadingTest {
    @Test
    fun `a started page below full progress is loading`() {
        assertTrue(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = 0))
        assertTrue(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = 42))
        assertTrue(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = 99))
    }

    @Test
    fun `full progress ends the loading state`() {
        assertFalse(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = 100))
        assertFalse(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = 140))
    }

    @Test
    fun `no started page is never loading`() {
        assertFalse(BrowserStopLoading.isLoading(pageStarted = false, lastProgress = 0))
        assertFalse(BrowserStopLoading.isLoading(pageStarted = false, lastProgress = 42))
        assertFalse(BrowserStopLoading.isLoading(pageStarted = false, lastProgress = 100))
    }

    @Test
    fun `a negative progress report still counts as loading`() {
        assertTrue(BrowserStopLoading.isLoading(pageStarted = true, lastProgress = -1))
    }

    @Test
    fun `progress label shows the percent while loading`() {
        assertEquals("0%", BrowserStopLoading.progressLabel(0))
        assertEquals("42%", BrowserStopLoading.progressLabel(42))
        assertEquals("99%", BrowserStopLoading.progressLabel(99))
    }

    @Test
    fun `progress label is blank at full progress`() {
        assertEquals("", BrowserStopLoading.progressLabel(100))
        assertEquals("", BrowserStopLoading.progressLabel(140))
    }
}
