// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.ComponentCallbacks2
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

@RunWith(AndroidJUnit4::class)
class BrowserWebViewLifecycleTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        BrowserProcessTerminator.resetForTest()
    }

    @Test
    fun testOnPauseAndOnResumeDelegateToWebView() {
        val webView = mock(WebView::class.java)

        BrowserWebViewLifecycle.onPause(webView)
        verify(webView).onPause()
        verify(webView).pauseTimers()

        BrowserWebViewLifecycle.onResume(webView)
        verify(webView).resumeTimers()
        verify(webView).onResume()
    }

    @Test
    fun testOnTrimMemoryClearsRamCacheAtOrAboveThreshold() {
        val webView = mock(WebView::class.java)

        BrowserWebViewLifecycle.onTrimMemory(webView, ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
        verify(webView, never()).clearCache(false)

        BrowserWebViewLifecycle.onTrimMemory(webView, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        verify(webView).clearCache(false)
    }

    @Test
    fun testDestroyRunsFullTeardownSequence() {
        val container = mock(ViewGroup::class.java)
        val webView = mock(WebView::class.java)

        BrowserWebViewLifecycle.destroy(container, webView)

        val order = inOrder(webView, container)
        order.verify(webView).stopLoading()
        order.verify(webView).webChromeClient = null
        order.verify(webView).setDownloadListener(null)
        order.verify(webView).loadUrl("about:blank")
        order.verify(webView).clearHistory()
        order.verify(webView).clearCache(false)
        order.verify(container).removeView(webView)
        order.verify(webView).removeAllViews()
        order.verify(webView).destroy()
    }

    @Test
    fun testDestroyAfterRenderProcessGoneOnlyDetachesAndDestroys() {
        val container = mock(ViewGroup::class.java)
        val webView = mock(WebView::class.java)
        val clientCaptor = ArgumentCaptor.forClass(WebViewClient::class.java)

        BrowserWebViewLifecycle.destroyAfterRenderProcessGone(container, webView)

        val order = inOrder(webView, container)
        order.verify(webView).setWebViewClient(clientCaptor.capture())
        order.verify(webView).webChromeClient = null
        order.verify(webView).setDownloadListener(null)
        order.verify(container).removeView(webView)
        order.verify(webView).removeAllViews()
        order.verify(webView).destroy()
        assertTrue(clientCaptor.value != null)
        // The dead instance must not be driven through the normal
        // teardown: no loads, no history or cache calls on it.
        verify(webView, never()).loadUrl("about:blank")
        verify(webView, never()).clearHistory()
        verify(webView, never()).clearCache(false)
        verify(webView, never()).stopLoading()
    }

    @Test
    fun testProcessTerminatorFlushesAndTerminatesOnlyWhenIdleInBrowserProcess() {
        var flushCount = 0
        var terminateCount = 0
        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.flushStorage = { flushCount++ }
        BrowserProcessTerminator.scheduleOnMain = { it() }
        BrowserProcessTerminator.terminateProcess = { terminateCount++ }

        BrowserProcessTerminator.onActivityCreated()
        BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = false)

        assertEquals(1, flushCount)
        assertEquals(1, terminateCount)
    }

    @Test
    fun testProcessTerminatorDefersUntilDownloadFinishes() {
        var flushCount = 0
        var terminateCount = 0
        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.flushStorage = { flushCount++ }
        BrowserProcessTerminator.scheduleOnMain = { it() }
        BrowserProcessTerminator.terminateProcess = { terminateCount++ }

        BrowserProcessTerminator.onActivityCreated()
        BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = true)
        assertEquals(0, flushCount)
        assertEquals(0, terminateCount)

        BrowserProcessTerminator.onDownloadIdleAfterDestroy(context)
        assertEquals(1, flushCount)
        assertEquals(1, terminateCount)
    }

    @Test
    fun testProcessTerminatorDoesNotTerminateOutsideBrowserProcess() {
        var flushCount = 0
        var terminateCount = 0
        BrowserProcessTerminator.isBrowserProcessProvider = { false }
        BrowserProcessTerminator.flushStorage = { flushCount++ }
        BrowserProcessTerminator.scheduleOnMain = { it() }
        BrowserProcessTerminator.terminateProcess = { terminateCount++ }

        BrowserProcessTerminator.onActivityCreated()
        BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = false)

        assertEquals(1, flushCount)
        assertEquals(0, terminateCount)
        assertFalse(BrowserWebViewLifecycle.shouldClearCacheOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(BrowserWebViewLifecycle.shouldClearCacheOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
    }
}
