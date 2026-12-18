// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.ComponentCallbacks2
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.storage.BrowserStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class BrowserWebViewLifecycleTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        BrowserProcessTerminator.resetForTest()
        BrowserStorage.clearCache()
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
    fun testOnTrimMemoryClearsRamCacheAndFormDataAtOrAboveThreshold() {
        val webView = mock(WebView::class.java)

        BrowserWebViewLifecycle.onTrimMemory(webView, ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
        verify(webView, never()).clearCache(false)
        verify(webView, never()).clearFormData()

        BrowserWebViewLifecycle.onTrimMemory(webView, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        verify(webView).clearCache(false)
        verify(webView).clearFormData()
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
        order.verify(webView).clearFormData()
        order.verify(webView).setLayerType(View.LAYER_TYPE_NONE, null)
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
        order.verify(webView).setLayerType(View.LAYER_TYPE_NONE, null)
        order.verify(container).removeView(webView)
        order.verify(webView).removeAllViews()
        order.verify(webView).destroy()
        assertTrue(clientCaptor.value != null)
        // The dead instance must not be driven through the normal
        // teardown: no loads, no history or cache calls on it.
        verify(webView, never()).loadUrl("about:blank")
        verify(webView, never()).clearHistory()
        verify(webView, never()).clearCache(false)
        verify(webView, never()).clearFormData()
        verify(webView, never()).stopLoading()
    }

    @Test
    fun testProcessTerminatorFlushesAndTerminatesOnlyWhenIdleInBrowserProcess() {
        var flushCount = 0
        var terminateCount = 0
        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.hasPendingWrites = { true }
        BrowserProcessTerminator.flushExecutor = Executor { it.run() }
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
        BrowserProcessTerminator.hasPendingWrites = { true }
        BrowserProcessTerminator.flushExecutor = Executor { it.run() }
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
        BrowserProcessTerminator.hasPendingWrites = { true }
        BrowserProcessTerminator.flushExecutor = Executor { it.run() }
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

    @Test
    fun testProcessTerminatorSkipsFlushOnCleanSession() {
        var flushCount = 0
        var executorCount = 0
        var terminateCount = 0
        BrowserStorage.clearCache()
        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.flushExecutor =
            Executor { task ->
                executorCount++
                task.run()
            }
        BrowserProcessTerminator.flushStorage = { flushCount++ }
        BrowserProcessTerminator.scheduleOnMain = { it() }
        BrowserProcessTerminator.terminateProcess = { terminateCount++ }

        BrowserProcessTerminator.onActivityCreated()
        BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = false)

        assertEquals(0, executorCount)
        assertEquals(0, flushCount)
        assertEquals(1, terminateCount)
    }

    @Test
    fun testProcessTerminatorFlushesOffMainThreadBeforeTerminatingOnDirtySession() {
        val callingThread = Thread.currentThread().name
        val bgExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-terminator-flush") }
        val flushStarted = CountDownLatch(1)
        val allowFlushFinish = CountDownLatch(1)
        val terminateCompleted = CountDownLatch(1)
        val flushThread = AtomicReference<String?>()
        val events = mutableListOf<String>()
        val terminateCount = AtomicInteger(0)

        BrowserStorage.setJavaScriptEnabled(context, false)
        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.flushExecutor = bgExecutor
        BrowserProcessTerminator.flushStorage = { ctx ->
            flushThread.set(Thread.currentThread().name)
            synchronized(events) { events.add("flush_start") }
            flushStarted.countDown()
            assertTrue(allowFlushFinish.await(5, TimeUnit.SECONDS))
            BrowserStorage.flush(ctx)
            synchronized(events) { events.add("flush_end") }
        }
        BrowserProcessTerminator.scheduleOnMain = { task ->
            synchronized(events) { events.add("schedule_main") }
            task()
        }
        BrowserProcessTerminator.terminateProcess = {
            synchronized(events) { events.add("terminate") }
            terminateCount.incrementAndGet()
            terminateCompleted.countDown()
        }

        try {
            BrowserProcessTerminator.onActivityCreated()
            BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = false)

            assertTrue("Flush should start on background executor", flushStarted.await(5, TimeUnit.SECONDS))
            assertNotEquals("Flush must not run on main/calling thread", callingThread, flushThread.get())
            assertEquals("Process must not terminate while flush is in flight", 0, terminateCount.get())

            allowFlushFinish.countDown()
            assertTrue("Termination should run after flush completes", terminateCompleted.await(5, TimeUnit.SECONDS))
            assertEquals(1, terminateCount.get())
            assertEquals(listOf("flush_start", "flush_end", "schedule_main", "terminate"), events)
            assertFalse("Dirty flag should be cleared after flush", BrowserStorage.hasPendingWrites())
        } finally {
            bgExecutor.shutdownNow()
        }
    }

    @Test
    fun testProcessTerminatorCancelsTerminationIfActivityStartsDuringAsyncFlush() {
        val bgExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-terminator-race") }
        val flushStarted = CountDownLatch(1)
        val allowFlushFinish = CountDownLatch(1)
        val mainScheduled = CountDownLatch(1)
        val terminateCount = AtomicInteger(0)

        BrowserProcessTerminator.isBrowserProcessProvider = { true }
        BrowserProcessTerminator.hasPendingWrites = { true }
        BrowserProcessTerminator.flushExecutor = bgExecutor
        BrowserProcessTerminator.flushStorage = {
            flushStarted.countDown()
            assertTrue(allowFlushFinish.await(5, TimeUnit.SECONDS))
        }
        BrowserProcessTerminator.scheduleOnMain = { task ->
            task()
            mainScheduled.countDown()
        }
        BrowserProcessTerminator.terminateProcess = { terminateCount.incrementAndGet() }

        try {
            BrowserProcessTerminator.onActivityCreated()
            BrowserProcessTerminator.onActivityDestroyed(context, hasActiveDownload = false)

            assertTrue(flushStarted.await(5, TimeUnit.SECONDS))
            // A new BrowserActivity starts while the background flush is still running.
            BrowserProcessTerminator.onActivityCreated()
            allowFlushFinish.countDown()

            assertTrue(mainScheduled.await(5, TimeUnit.SECONDS))
            assertEquals(
                "Must not terminate :browser if a new activity started during async flush",
                0,
                terminateCount.get(),
            )
        } finally {
            bgExecutor.shutdownNow()
        }
    }
}
