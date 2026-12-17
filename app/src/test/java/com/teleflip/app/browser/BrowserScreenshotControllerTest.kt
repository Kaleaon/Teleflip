package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class BrowserScreenshotControllerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var downloadsDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        downloadsDir = tempFolder.newFolder("downloads")
    }

    private fun mockWebView(
        title: String = "Example Page",
        url: String = "https://example.com/article",
        width: Int = 480,
        height: Int = 854,
        onDraw: ((Canvas) -> Unit)? = null,
    ): WebView {
        val webView = Mockito.mock(WebView::class.java)
        Mockito.`when`(webView.title).thenReturn(title)
        Mockito.`when`(webView.url).thenReturn(url)
        Mockito.`when`(webView.width).thenReturn(width)
        Mockito.`when`(webView.height).thenReturn(height)
        Mockito.doAnswer { invocation ->
            val canvas = invocation.getArgument<Canvas>(0)
            if (onDraw != null) {
                onDraw(canvas)
            } else {
                val paint = Paint().apply { color = Color.DKGRAY }
                canvas.drawColor(Color.WHITE)
                canvas.drawRect(10f, 10f, (width - 10).toFloat(), (height - 10).toFloat(), paint)
            }
            null
        }.`when`(webView).draw(Mockito.any(Canvas::class.java))
        return webView
    }

    @Test
    fun testCaptureAllocatesRgb565AndHalvesMemoryAcrossViewports() {
        val viewports = listOf(480 to 854, 720 to 1280)
        for ((w, h) in viewports) {
            val capturedConfig = AtomicReference<Bitmap.Config?>()
            val capturedBitmap = AtomicReference<Bitmap?>()
            val announcements = mutableListOf<String>()
            val webView = mockWebView(title = "Viewport ${w}x$h", width = w, height = h)
            val controller =
                BrowserScreenshotController(
                    webView = webView,
                    context = context,
                    announce = { announcements.add(it) },
                    backgroundExecutor = Executor { it.run() },
                    uiDispatcher = { it() },
                    downloadDirectoryProvider = { downloadsDir },
                    bitmapFactory = { width, height, config ->
                        capturedConfig.set(config)
                        Bitmap.createBitmap(width, height, config).also { capturedBitmap.set(it) }
                    },
                )

            controller.captureCurrentPage()

            val bitmap = capturedBitmap.get()!!
            assertEquals(Bitmap.Config.RGB_565, capturedConfig.get())
            assertEquals(w * h * 2, bitmap.byteCount)
            assertTrue("Allocated bitmap must be recycled after save", bitmap.isRecycled)
            val expectedName = "Viewport ${w}x$h.png"
            assertEquals(listOf("Screenshot saved as $expectedName"), announcements)
            val savedFile = File(downloadsDir, expectedName)
            assertTrue("PNG file must exist", savedFile.exists())
            assertTrue("PNG file must be non-empty", savedFile.length() > 0L)
        }
    }

    @Test
    fun testOutOfMemoryErrorDuringBitmapAllocationIsCaughtGracefully() {
        val executorInvocations = AtomicInteger(0)
        val announcements = mutableListOf<String>()
        var failAllocation = true
        val webView = mockWebView()
        val controller =
            BrowserScreenshotController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor =
                    Executor { task ->
                        executorInvocations.incrementAndGet()
                        task.run()
                    },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
                bitmapFactory = { width, height, config ->
                    if (failAllocation) {
                        throw OutOfMemoryError("Simulated OOM")
                    }
                    Bitmap.createBitmap(width, height, config)
                },
            )

        controller.captureCurrentPage()

        assertEquals(0, executorInvocations.get())
        assertEquals(listOf("Screenshot could not be saved"), announcements)

        // In-flight flag must be cleared so a subsequent capture succeeds.
        failAllocation = false
        controller.captureCurrentPage()
        assertEquals(1, executorInvocations.get())
        assertEquals("Screenshot saved as Example Page.png", announcements.last())
    }

    @Test
    fun testDrawFailureRecyclesAllocatedBitmapAndAnnouncesFailure() {
        val allocatedBitmap = AtomicReference<Bitmap?>()
        val executorInvocations = AtomicInteger(0)
        val announcements = mutableListOf<String>()
        val failDraw = AtomicBoolean(true)
        val webView =
            mockWebView(
                onDraw = {
                    if (failDraw.get()) {
                        throw IllegalStateException("WebView draw failed")
                    }
                },
            )
        val controller =
            BrowserScreenshotController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor =
                    Executor { task ->
                        executorInvocations.incrementAndGet()
                        task.run()
                    },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
                bitmapFactory = { width, height, config ->
                    Bitmap.createBitmap(width, height, config).also { allocatedBitmap.set(it) }
                },
            )

        controller.captureCurrentPage()

        assertTrue("Bitmap must be recycled when draw fails", allocatedBitmap.get()!!.isRecycled)
        assertEquals(0, executorInvocations.get())
        assertEquals(listOf("Screenshot could not be saved"), announcements)

        // In-flight flag must be cleared so a subsequent capture succeeds.
        failDraw.set(false)
        controller.captureCurrentPage()
        assertEquals(1, executorInvocations.get())
        assertEquals("Screenshot saved as Example Page.png", announcements.last())
    }

    @Test
    fun testDirectoryIoAndPngCompressionRunOffMainThreadAndAnnounceViaUiDispatcher() {
        val callingThreadName = Thread.currentThread().name
        val drawThreadName = AtomicReference<String?>()
        val ioThreadName = AtomicReference<String?>()
        val uiDispatchCount = AtomicInteger(0)
        val announced = AtomicReference<String?>()
        val allocatedBitmap = AtomicReference<Bitmap?>()
        val done = CountDownLatch(1)

        val bgExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "screenshot-bg-test")
            }
        try {
            val webView =
                mockWebView(
                    onDraw = {
                        drawThreadName.set(Thread.currentThread().name)
                    },
                )
            val controller =
                BrowserScreenshotController(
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
                    bitmapFactory = { width, height, config ->
                        Bitmap.createBitmap(width, height, config).also { allocatedBitmap.set(it) }
                    },
                )

            controller.captureCurrentPage()

            assertTrue("Background screenshot save timed out", done.await(5, TimeUnit.SECONDS))
            assertEquals(callingThreadName, drawThreadName.get())
            assertEquals("screenshot-bg-test", ioThreadName.get())
            assertNotEquals(callingThreadName, ioThreadName.get())
            assertEquals(1, uiDispatchCount.get())
            assertEquals("Screenshot saved as Example Page.png", announced.get())
            assertTrue(allocatedBitmap.get()!!.isRecycled)
            assertTrue(File(downloadsDir, "Example Page.png").exists())
        } finally {
            bgExecutor.shutdownNow()
        }
    }

    @Test
    fun testPartialFileDeletedAndBitmapRecycledWhenCompressReturnsFalse() {
        val announcements = mutableListOf<String>()
        val mockBitmap = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(
            mockBitmap.compress(
                Mockito.eq(Bitmap.CompressFormat.PNG),
                Mockito.anyInt(),
                Mockito.any(OutputStream::class.java),
            ),
        ).thenAnswer { invocation ->
            val out = invocation.getArgument<OutputStream>(2)
            out.write(byteArrayOf(1, 2, 3, 4))
            false
        }

        val webView = mockWebView(onDraw = {})
        val controller =
            BrowserScreenshotController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor = Executor { it.run() },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
                bitmapFactory = { _, _, _ -> mockBitmap },
            )

        controller.captureCurrentPage()

        assertFalse(
            "Partial target file must be deleted when compress returns false",
            File(downloadsDir, "Example Page.png").exists(),
        )
        Mockito.verify(mockBitmap).recycle()
        assertEquals(listOf("Screenshot could not be saved"), announcements)
    }

    @Test
    fun testPartialFileDeletedAndBitmapRecycledWhenCompressThrows() {
        val announcements = mutableListOf<String>()
        val mockBitmap = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(
            mockBitmap.compress(
                Mockito.eq(Bitmap.CompressFormat.PNG),
                Mockito.anyInt(),
                Mockito.any(OutputStream::class.java),
            ),
        ).thenAnswer { invocation ->
            val out = invocation.getArgument<OutputStream>(2)
            out.write(byteArrayOf(9, 8, 7))
            throw RuntimeException("Simulated PNG encode failure")
        }

        val webView = mockWebView(onDraw = {})
        val controller =
            BrowserScreenshotController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor = Executor { it.run() },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
                bitmapFactory = { _, _, _ -> mockBitmap },
            )

        controller.captureCurrentPage()

        assertFalse(
            "Partial target file must be deleted when compress throws",
            File(downloadsDir, "Example Page.png").exists(),
        )
        Mockito.verify(mockBitmap).recycle()
        assertEquals(listOf("Screenshot could not be saved"), announcements)
    }

    @Test
    fun testRejectedExecutionRecyclesBitmapAndClearsInFlightGuard() {
        val allocatedBitmaps = mutableListOf<Bitmap>()
        val announcements = mutableListOf<String>()
        var rejectNext = true
        val webView = mockWebView()
        val controller =
            BrowserScreenshotController(
                webView = webView,
                context = context,
                announce = { announcements.add(it) },
                backgroundExecutor =
                    Executor { task ->
                        if (rejectNext) {
                            throw RejectedExecutionException("Executor saturated")
                        }
                        task.run()
                    },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { downloadsDir },
                bitmapFactory = { width, height, config ->
                    Bitmap.createBitmap(width, height, config).also { allocatedBitmaps.add(it) }
                },
            )

        controller.captureCurrentPage()

        assertEquals(1, allocatedBitmaps.size)
        assertTrue("Bitmap must be recycled on executor rejection", allocatedBitmaps[0].isRecycled)
        assertEquals(listOf("Screenshot could not be saved"), announcements)

        // Subsequent capture must succeed once executor accepts tasks again.
        rejectNext = false
        controller.captureCurrentPage()
        assertEquals(2, allocatedBitmaps.size)
        assertTrue(allocatedBitmaps[1].isRecycled)
        assertEquals("Screenshot saved as Example Page.png", announcements.last())
    }

    @Test
    fun testInFlightGuardRejectsOverlappingCaptures() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val firstDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val bitmapAllocations = AtomicInteger(0)
        val announcements = mutableListOf<String>()
        val completedCount = AtomicInteger(0)

        val bgExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "screenshot-inflight-test")
            }
        try {
            val webView = mockWebView()
            val controller =
                BrowserScreenshotController(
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
                        started.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        downloadsDir
                    },
                    bitmapFactory = { width, height, config ->
                        bitmapAllocations.incrementAndGet()
                        Bitmap.createBitmap(width, height, config)
                    },
                )

            controller.captureCurrentPage()
            assertTrue(started.await(5, TimeUnit.SECONDS))

            // Rapid second tap while first capture is still in flight must be ignored.
            controller.captureCurrentPage()
            assertEquals(1, bitmapAllocations.get())

            release.countDown()
            assertTrue(firstDone.await(5, TimeUnit.SECONDS))

            // After first capture completes, another capture is allowed and gets a unique name.
            controller.captureCurrentPage()
            assertTrue(secondDone.await(5, TimeUnit.SECONDS))
            assertEquals(2, bitmapAllocations.get())
            assertEquals(
                listOf(
                    "Screenshot saved as Example Page.png",
                    "Screenshot saved as Example Page (1).png",
                ),
                announcements,
            )
        } finally {
            bgExecutor.shutdownNow()
        }
    }

    @Test
    fun testSkipsAnnouncementWhenActivityIsFinishingOrDestroyed() {
        for (isFinishing in listOf(true, false)) {
            val isDestroyed = !isFinishing
            val activity = Mockito.mock(Activity::class.java)
            Mockito.`when`(activity.isFinishing).thenReturn(isFinishing)
            Mockito.`when`(activity.isDestroyed).thenReturn(isDestroyed)

            val announcements = mutableListOf<String>()
            val allocatedBitmap = AtomicReference<Bitmap?>()
            val webView = mockWebView(title = "Lifecycle $isFinishing")
            val controller =
                BrowserScreenshotController(
                    webView = webView,
                    context = activity,
                    announce = { announcements.add(it) },
                    backgroundExecutor = Executor { it.run() },
                    uiDispatcher = { it() },
                    downloadDirectoryProvider = { downloadsDir },
                    bitmapFactory = { width, height, config ->
                        Bitmap.createBitmap(width, height, config).also { allocatedBitmap.set(it) }
                    },
                )

            controller.captureCurrentPage()

            assertTrue(
                "Announcement must be skipped when isFinishing=$isFinishing isDestroyed=$isDestroyed",
                announcements.isEmpty(),
            )
            assertTrue(allocatedBitmap.get()!!.isRecycled)
            assertTrue(File(downloadsDir, "Lifecycle $isFinishing.png").exists())
        }
    }

    @Test
    fun testMainThreadCaptureMetricsAfterOffload() {
        val bgExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "screenshot-metrics-test")
            }
        try {
            val viewports = listOf(480 to 854, 720 to 1280)
            for ((w, h) in viewports) {
                val byteCountRef = AtomicInteger(0)
                val completionLatch = AtomicReference(CountDownLatch(1))
                val webView = mockWebView(title = "Metrics ${w}x$h", width = w, height = h)
                val controller =
                    BrowserScreenshotController(
                        webView = webView,
                        context = context,
                        announce = { completionLatch.get().countDown() },
                        backgroundExecutor = bgExecutor,
                        uiDispatcher = { it() },
                        downloadDirectoryProvider = { downloadsDir },
                        bitmapFactory = { width, height, config ->
                            Bitmap.createBitmap(width, height, config).also {
                                byteCountRef.set(it.byteCount)
                            }
                        },
                    )

                // Warm up 1 run.
                controller.captureCurrentPage()
                assertTrue(completionLatch.get().await(5, TimeUnit.SECONDS))

                val mainThreadTimesMs = mutableListOf<Double>()
                repeat(5) {
                    val latch = CountDownLatch(1)
                    completionLatch.set(latch)
                    val start = System.nanoTime()
                    controller.captureCurrentPage()
                    val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
                    mainThreadTimesMs.add(elapsedMs)
                    assertTrue(latch.await(5, TimeUnit.SECONDS))
                }

                assertEquals(w * h * 2, byteCountRef.get())
                println(
                    "AFTER ${w}x$h: medianMs=${"%.2f".format(mainThreadTimesMs.sorted()[2])} " +
                        "avgMs=${"%.2f".format(mainThreadTimesMs.average())} byteCount=${byteCountRef.get()}",
                )
            }
        } finally {
            bgExecutor.shutdownNow()
        }
    }
}
