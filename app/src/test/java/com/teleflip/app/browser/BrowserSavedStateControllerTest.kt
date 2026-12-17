// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.os.Bundle
import android.webkit.WebBackForwardList
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserSavedStateControllerTest {
    @Test
    fun `normal webview bundle within limit is saved and restored`() {
        val webView = mock(WebView::class.java)
        val backForwardList = mock(WebBackForwardList::class.java)
        `when`(webView.saveState(any(Bundle::class.java))).thenAnswer { invocation ->
            val bundle = invocation.getArgument<Bundle>(0)
            bundle.putByteArray("WEBVIEW_CHROMIUM_STATE", ByteArray(4 * 1024) { 1 })
            backForwardList
        }
        `when`(webView.restoreState(any(Bundle::class.java))).thenReturn(backForwardList)

        val controller = BrowserSavedStateController(webView, privateModeUsed = { false })
        val outState = Bundle()
        controller.save(outState, miniAppSession = false, errorUrl = null)

        val savedWebViewBundle = outState.getBundle(BrowserSavedStateController.KEY_WEBVIEW_STATE)
        assertNotNull(savedWebViewBundle)
        assertNull(outState.getString(BrowserSavedStateController.KEY_FALLBACK_URL))
        assertTrue(
            BrowserSavedState.isWebViewStateWithinLimit(
                BrowserSavedStateController.parcelSizeBytes(savedWebViewBundle!!),
            ),
        )

        var loadedUrl: String? = null
        val restored = controller.restore(outState, miniAppSession = false) { loadedUrl = it }
        assertTrue(restored)
        assertNull(loadedUrl)
        verify(webView).restoreState(savedWebViewBundle)
    }

    @Test
    fun `oversized webview bundle drops stack and shrinks outState to compact fallback url`() {
        val webView = mock(WebView::class.java)
        val backForwardList = mock(WebBackForwardList::class.java)
        val oversizedPayload = ByteArray(200 * 1024) { 7 }
        val currentUrl = "https://example.com/deep/session/page"

        val unboundedOutState =
            Bundle().apply {
                putBundle(
                    BrowserSavedStateController.KEY_WEBVIEW_STATE,
                    Bundle().apply { putByteArray("WEBVIEW_CHROMIUM_STATE", oversizedPayload) },
                )
            }
        val beforeBytes = BrowserSavedStateController.parcelSizeBytes(unboundedOutState)
        assertTrue(
            "Expected unbounded outState ($beforeBytes bytes) to exceed 128 KB",
            beforeBytes > BrowserSavedState.MAX_WEBVIEW_STATE_BYTES,
        )

        `when`(webView.saveState(any(Bundle::class.java))).thenAnswer { invocation ->
            val bundle = invocation.getArgument<Bundle>(0)
            bundle.putByteArray("WEBVIEW_CHROMIUM_STATE", oversizedPayload)
            backForwardList
        }
        `when`(webView.url).thenReturn(currentUrl)

        val controller = BrowserSavedStateController(webView, privateModeUsed = { false })
        val outState = Bundle()
        controller.save(outState, miniAppSession = false, errorUrl = null)

        assertNull(outState.getBundle(BrowserSavedStateController.KEY_WEBVIEW_STATE))
        assertEquals(currentUrl, outState.getString(BrowserSavedStateController.KEY_FALLBACK_URL))

        val afterBytes = BrowserSavedStateController.parcelSizeBytes(outState)
        assertTrue(
            "Expected capped outState ($afterBytes bytes) to be well under 128 KB and smaller than $beforeBytes",
            afterBytes < 1024 && afterBytes < beforeBytes,
        )

        var loadedUrl: String? = null
        val restored = controller.restore(outState, miniAppSession = false) { loadedUrl = it }
        assertTrue(restored)
        assertEquals(currentUrl, loadedUrl)
        verify(webView, never()).restoreState(any(Bundle::class.java))
    }

    @Test
    fun `oversized webview bundle with non-retryable current url omits fallback so restore loads start`() {
        val unsafeUrls =
            listOf(
                null,
                "about:blank",
                "file:///etc/passwd",
                "https://example.com/" + "a".repeat(2048),
            )
        val oversizedPayload = ByteArray(160 * 1024) { 3 }

        for (unsafeUrl in unsafeUrls) {
            val webView = mock(WebView::class.java)
            `when`(webView.saveState(any(Bundle::class.java))).thenAnswer { invocation ->
                val bundle = invocation.getArgument<Bundle>(0)
                bundle.putByteArray("WEBVIEW_CHROMIUM_STATE", oversizedPayload)
                null
            }
            `when`(webView.url).thenReturn(unsafeUrl)

            val controller = BrowserSavedStateController(webView, privateModeUsed = { false })
            val outState = Bundle()
            controller.save(outState, miniAppSession = false, errorUrl = null)

            assertNull(outState.getBundle(BrowserSavedStateController.KEY_WEBVIEW_STATE))
            assertNull(outState.getString(BrowserSavedStateController.KEY_FALLBACK_URL))

            var loadedUrl: String? = null
            val restored = controller.restore(outState, miniAppSession = false) { loadedUrl = it }
            assertFalse(restored)
            assertNull(loadedUrl)
        }
    }
}
