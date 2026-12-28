// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class BrowserSavePageControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var downloadsDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        downloadsDir = tempFolder.newFolder("downloads")
        context.getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Suppress("UNCHECKED_CAST")
    private fun mockWebView(
        title: String? = "Example Page",
        url: String? = "https://example.com/article",
        onSaveWebArchive: ((String, Boolean, ValueCallback<String?>) -> Unit)? = null,
    ): WebView {
        val webView = Mockito.mock(WebView::class.java)
        Mockito.`when`(webView.title).thenReturn(title)
        Mockito.`when`(webView.url).thenReturn(url)
        Mockito.doAnswer { invocation ->
            val basename = invocation.getArgument<String>(0)
            val autoname = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<ValueCallback<String?>>(2)
            if (onSaveWebArchive != null) {
                onSaveWebArchive(basename, autoname, callback)
            } else {
                File(basename).writeText("mht-archive")
                callback.onReceiveValue(basename)
            }
            null
        }.`when`(webView).saveWebArchive(
            Mockito.anyString(),
            Mockito.anyBoolean(),
            Mockito.any(ValueCallback::class.java) as ValueCallback<String?>?,
        )
        return webView
    }

    @Test
    fun testDirectoryResolutionRunsOffMainThreadAndDispatchesSaveWebArchiveViaUiDispatcher() {
        val callingThreadName = Thread.currentThread().name
        val ioThreadName = AtomicReference<String?>()
        val uiDispatchCount = AtomicInteger(0)
        val savedTargetPath = AtomicReference<String?>()
        val announced = AtomicReference<String?>()
        val done = CountDownLatch(1)

        File(downloadsDir, "Example Page.mht").writeText("existing")
        val bgExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "savepage-bg-test")
            }
        try {
            val webView =
                mockWebView(
                    onSaveWebArchive = { path, autoname, callback ->
                        assertEquals(false, autoname)
                        savedTargetPath.set(path)
                        callback.onReceiveValue(path)
                    },
                )
            val controller =
                BrowserSavePageController(
                    webView = webView,
                    context = context,
                    announce = { message ->
                        announced.set(message)
                        done.countDown()
                    },
                    backgroundExecutor = bgExecutor,
                    uiDispatcher = { task ->
                        uiDispatchCount.incrementAndGet()
                        task()
                    },
                    downloadDirectoryProvider = {
                        ioThreadName.set(Thread.currentThread().name)
                        downloadsDir
                    },
                )

            controller.saveCurrentPage()

            assertTrue("Background save page timed out", done.await(5, TimeUnit.SECONDS))
            assertEquals("savepage-bg-test", ioThreadName.get())
            assertNotEquals(callingThreadName, ioThreadName.get())
            assertEquals(1, uiDispatchCount.get())
            assertEquals(File(downloadsDir, "Example Page (1).mht").absolutePath, savedTargetPath.get())
            assertEquals("Page saved as Example Page (1).mht", announced.get())
        } finally {
            bgExecutor.shutdownNow()
        }
    }

    @Test
    fun testIoExceptionAnnouncesInternalAndSdMessagesAndResetsInFlight() {
        val announcements = mutableListOf<String>()
        var throwError = true
        val webView = mockWebView()
        val controller =
            BrowserSavePageController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor = Executor { it.run() },
                uiDispatcher = { it() },
                downloadDirectoryProvider = {
                    if (throwError) throw IOException("Public Downloads unavailable")
                    downloadsDir
                },
            )

        context.getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_STORAGE_LOCATION, "internal")
            .commit()
        controller.saveCurrentPage()
        assertEquals(listOf("Public Downloads unavailable"), announcements)

        context.getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_STORAGE_LOCATION, "sd_card")
            .commit()
        controller.saveCurrentPage()
        assertEquals(
            "SD page archives need direct Downloads access. File downloads support the granted SD folder.",
            announcements.last(),
        )

        // In-flight flag must be reset so a subsequent save succeeds.
        throwError = false
        controller.saveCurrentPage()
        assertEquals("Page saved as Example Page.mht", announcements.last())
    }

    @Test
    fun testMkdirsFailureAndRejectedExecutionResetInFlight() {
        val announcements = mutableListOf<String>()
        val blockerFile = File(tempFolder.root, "not_a_dir").apply { writeText("blocker") }
        var returnUncreatable = true
        var rejectExecution = false
        val webView = mockWebView()
        val controller =
            BrowserSavePageController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor =
                    Executor { task ->
                        if (rejectExecution) throw RejectedExecutionException("Saturated")
                        task.run()
                    },
                uiDispatcher = { it() },
                downloadDirectoryProvider = {
                    if (returnUncreatable) File(blockerFile, "child") else downloadsDir
                },
            )

        controller.saveCurrentPage()
        assertEquals(listOf("Page could not be saved"), announcements)

        returnUncreatable = false
        rejectExecution = true
        controller.saveCurrentPage()
        assertEquals(listOf("Page could not be saved", "Page could not be saved"), announcements)

        rejectExecution = false
        controller.saveCurrentPage()
        assertEquals("Page saved as Example Page.mht", announcements.last())
    }

    @Test
    fun testInFlightGuardRejectsOverlappingSaves() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val firstDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val providerCalls = AtomicInteger(0)
        val announcements = mutableListOf<String>()
        val completedCount = AtomicInteger(0)

        val bgExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "savepage-inflight-test")
            }
        try {
            val webView = mockWebView()
            val controller =
                BrowserSavePageController(
                    webView = webView,
                    context = context,
                    announce = { message ->
                        synchronized(announcements) { announcements.add(message) }
                        if (completedCount.incrementAndGet() == 1) {
                            firstDone.countDown()
                        } else {
                            secondDone.countDown()
                        }
                    },
                    backgroundExecutor = bgExecutor,
                    uiDispatcher = { it() },
                    downloadDirectoryProvider = {
                        providerCalls.incrementAndGet()
                        started.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        downloadsDir
                    },
                )

            controller.saveCurrentPage()
            assertTrue(started.await(5, TimeUnit.SECONDS))

            // Second tap while first save is still in flight must be ignored.
            controller.saveCurrentPage()
            assertEquals(1, providerCalls.get())

            release.countDown()
            assertTrue(firstDone.await(5, TimeUnit.SECONDS))

            controller.saveCurrentPage()
            assertTrue(secondDone.await(5, TimeUnit.SECONDS))
            assertEquals(2, providerCalls.get())
            assertEquals(
                listOf("Page saved as Example Page.mht", "Page saved as Example Page (1).mht"),
                announcements,
            )
        } finally {
            bgExecutor.shutdownNow()
        }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun testSkipsSaveWebArchiveAndAnnouncementWhenActivityIsFinishingOrDestroyed() {
        for (isFinishing in listOf(true, false)) {
            val isDestroyed = !isFinishing
            val activity = Mockito.mock(Activity::class.java)
            Mockito.`when`(activity.isFinishing).thenReturn(isFinishing)
            Mockito.`when`(activity.isDestroyed).thenReturn(isDestroyed)
            Mockito.`when`(activity.getSharedPreferences(Mockito.anyString(), Mockito.anyInt()))
                .thenReturn(context.getSharedPreferences(STORAGE_PREFS, Context.MODE_PRIVATE))

            val announcements = mutableListOf<String>()
            val webView = mockWebView(title = "Lifecycle $isFinishing")
            val controller =
                BrowserSavePageController(
                    webView = webView,
                    context = activity,
                    announce = { announcements.add(it) },
                    backgroundExecutor = Executor { it.run() },
                    uiDispatcher = { it() },
                    downloadDirectoryProvider = { downloadsDir },
                )

            controller.saveCurrentPage()

            assertTrue(
                "Announcement must be skipped when isFinishing=$isFinishing isDestroyed=$isDestroyed",
                announcements.isEmpty(),
            )
            Mockito.verify(webView, Mockito.never()).saveWebArchive(
                Mockito.anyString(),
                Mockito.anyBoolean(),
                Mockito.any(ValueCallback::class.java) as ValueCallback<String?>?,
            )
        }
    }

    @Test
    fun testSaveWebArchiveNullResultAnnouncesFailureAndResetsInFlight() {
        val announcements = mutableListOf<String>()
        var failNext = true
        val webView =
            mockWebView(
                onSaveWebArchive = { path, _, callback ->
                    if (failNext) {
                        callback.onReceiveValue(null)
                    } else {
                        callback.onReceiveValue(path)
                    }
                },
            )
        val controller =
            BrowserSavePageController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor = Executor { it.run() },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
            )

        controller.saveCurrentPage()
        assertEquals(listOf("Page could not be saved"), announcements)

        failNext = false
        controller.saveCurrentPage()
        assertEquals("Page saved as Example Page.mht", announcements.last())
    }

    private companion object {
        const val STORAGE_PREFS = "teleflip_prefs"
        const val PREF_STORAGE_LOCATION = "pref_storage_location"
    }
}
