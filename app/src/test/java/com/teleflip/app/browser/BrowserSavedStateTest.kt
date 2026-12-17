// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSavedStateTest {
    @Test
    fun `a plain browsing session may save its stack`() {
        assertTrue(BrowserSavedState.shouldSave(miniAppSession = false, privateModeUsed = false))
    }

    @Test
    fun `a mini-app session never saves`() {
        assertFalse(BrowserSavedState.shouldSave(miniAppSession = true, privateModeUsed = false))
    }

    @Test
    fun `a session that used private mode never saves`() {
        assertFalse(BrowserSavedState.shouldSave(miniAppSession = false, privateModeUsed = true))
        assertFalse(BrowserSavedState.shouldSave(miniAppSession = true, privateModeUsed = true))
    }

    @Test
    fun `no saved state loads the opening link`() {
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_START,
            BrowserSavedState.restoreAction(miniAppSession = false, hasWebViewState = false, savedErrorUrl = null),
        )
    }

    @Test
    fun `a saved stack is restored`() {
        assertEquals(
            BrowserSavedState.RestoreAction.RESTORE_STACK,
            BrowserSavedState.restoreAction(miniAppSession = false, hasWebViewState = true, savedErrorUrl = null),
        )
    }

    @Test
    fun `a saved failed address is retried`() {
        assertEquals(
            BrowserSavedState.RestoreAction.RETRY_ERROR,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = false,
                savedErrorUrl = "https://example.com/gone",
            ),
        )
    }

    @Test
    fun `a mini-app session loads its opening link whatever was saved`() {
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_START,
            BrowserSavedState.restoreAction(miniAppSession = true, hasWebViewState = true, savedErrorUrl = null),
        )
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_START,
            BrowserSavedState.restoreAction(
                miniAppSession = true,
                hasWebViewState = false,
                savedErrorUrl = "https://example.com/gone",
            ),
        )
    }

    @Test
    fun `only plain http and https addresses are retryable`() {
        assertTrue(BrowserSavedState.isRetryableErrorUrl("http://example.com/page"))
        assertTrue(BrowserSavedState.isRetryableErrorUrl("https://example.com/page?q=1"))
        assertFalse(BrowserSavedState.isRetryableErrorUrl(null))
        assertFalse(BrowserSavedState.isRetryableErrorUrl(""))
        assertFalse(BrowserSavedState.isRetryableErrorUrl("file:///etc/passwd"))
        assertFalse(BrowserSavedState.isRetryableErrorUrl("javascript:alert(1)"))
        assertFalse(BrowserSavedState.isRetryableErrorUrl("example.com/page"))
    }

    @Test
    fun `whitespace and control characters are not retryable`() {
        assertFalse(BrowserSavedState.isRetryableErrorUrl("https://example.com/a b"))
        assertFalse(BrowserSavedState.isRetryableErrorUrl("https://example.com/a\nb"))
        assertFalse(BrowserSavedState.isRetryableErrorUrl(" https://example.com/"))
    }

    @Test
    fun `an overlong saved address is not retryable`() {
        val longUrl = "https://example.com/" + "a".repeat(2048)
        assertFalse(BrowserSavedState.isRetryableErrorUrl(longUrl))
    }

    @Test
    fun `webview state size limit allows zero up to 128 KB and rejects negative or oversized`() {
        assertEquals(128 * 1024, BrowserSavedState.MAX_WEBVIEW_STATE_BYTES)
        assertTrue(BrowserSavedState.isWebViewStateWithinLimit(0))
        assertTrue(BrowserSavedState.isWebViewStateWithinLimit(BrowserSavedState.MAX_WEBVIEW_STATE_BYTES))
        assertFalse(BrowserSavedState.isWebViewStateWithinLimit(BrowserSavedState.MAX_WEBVIEW_STATE_BYTES + 1))
        assertFalse(BrowserSavedState.isWebViewStateWithinLimit(-1))
        assertFalse(BrowserSavedState.isWebViewStateWithinLimit(Int.MIN_VALUE))
    }

    @Test
    fun `a saved fallback address loads when no stack exists`() {
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_FALLBACK_URL,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = false,
                savedErrorUrl = null,
                savedFallbackUrl = "https://example.com/article",
            ),
        )
    }

    @Test
    fun `restoreAction precedence prefers mini-app, then error retry, then stack, then fallback`() {
        val errorUrl = "https://example.com/error"
        val fallbackUrl = "https://example.com/current"

        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_START,
            BrowserSavedState.restoreAction(
                miniAppSession = true,
                hasWebViewState = true,
                savedErrorUrl = errorUrl,
                savedFallbackUrl = fallbackUrl,
            ),
        )
        assertEquals(
            BrowserSavedState.RestoreAction.RETRY_ERROR,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = true,
                savedErrorUrl = errorUrl,
                savedFallbackUrl = fallbackUrl,
            ),
        )
        assertEquals(
            BrowserSavedState.RestoreAction.RESTORE_STACK,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = true,
                savedErrorUrl = null,
                savedFallbackUrl = fallbackUrl,
            ),
        )
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_FALLBACK_URL,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = false,
                savedErrorUrl = null,
                savedFallbackUrl = fallbackUrl,
            ),
        )
        assertEquals(
            BrowserSavedState.RestoreAction.LOAD_START,
            BrowserSavedState.restoreAction(
                miniAppSession = false,
                hasWebViewState = false,
                savedErrorUrl = null,
                savedFallbackUrl = "about:blank",
            ),
        )
    }
}
