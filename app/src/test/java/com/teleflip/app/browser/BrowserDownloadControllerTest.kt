// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.update.UpdateDownloadProgress
import com.teleflip.app.update.UpdateDownloadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class BrowserDownloadControllerTest {
    @Test
    fun testStartDispatchesProgressAndCompletionAndRejectsConcurrentStart() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val progressCount = AtomicInteger(0)
        var finalResult: UpdateDownloadResult? = null
        var finalStagedOnSd: Boolean? = null

        val controller =
            BrowserDownloadController(
                downloadRunner = { req ->
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    req.onProgress(UpdateDownloadProgress(50L, 100L))
                    UpdateDownloadResult.Success(100L, 100L)
                },
                uiDispatcher = { it() },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) {
                    progressCount.incrementAndGet()
                }

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    finalResult = result
                    finalStagedOnSd = stagedOnSd
                    completed.countDown()
                }
            },
        )

        val target = File.createTempFile("teleflip-dl-ok", ".bin")
        try {
            assertTrue(controller.start("https://example.com/file.bin", "TeleFlip", target))
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertTrue(controller.isDownloading)
            assertFalse(controller.start("https://example.com/other.bin", "TeleFlip", target))

            release.countDown()
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertEquals(1, progressCount.get())
            assertEquals(UpdateDownloadResult.Success(100L, 100L), finalResult)
            assertEquals(false, finalStagedOnSd)
            assertFalse(controller.isDownloading)
        } finally {
            target.delete()
        }
    }

    @Test
    fun testCancelInterruptsWorkerThreadAndKeepsPartialFile() {
        val started = CountDownLatch(1)
        val workerExited = CountDownLatch(1)
        val wasInterrupted = AtomicBoolean(false)
        val target = File.createTempFile("teleflip-dl-cancel", ".bin")
        target.writeBytes(byteArrayOf(1, 2, 3, 4))

        val controller =
            BrowserDownloadController(
                downloadRunner = { req ->
                    started.countDown()
                    try {
                        Thread.sleep(5_000)
                    } catch (expected: InterruptedException) {
                        wasInterrupted.set(true)
                        Thread.currentThread().interrupt()
                    }
                    val result = if (req.isCancelled()) UpdateDownloadResult.Cancelled else UpdateDownloadResult.Success(4L, 4L)
                    workerExited.countDown()
                    result
                },
                uiDispatcher = { it() },
            )

        try {
            assertTrue(controller.start("https://example.com/file.bin", "TeleFlip", target))
            assertTrue(started.await(5, TimeUnit.SECONDS))

            assertTrue(controller.cancel())
            assertFalse("Second cancel should return false", controller.cancel())
            assertTrue(workerExited.await(5, TimeUnit.SECONDS))
            assertTrue("Worker thread must be interrupted on cancel", wasInterrupted.get())
            assertTrue("Partial file must be preserved for Range resume", target.exists())
            assertEquals(4L, target.length())
        } finally {
            target.delete()
        }
    }

    @Test
    fun testDetachAndCancelDropsUiCallbacksAndNotifiesIdle() {
        val started = CountDownLatch(1)
        val idleNotified = CountDownLatch(1)
        val callbackInvocations = AtomicInteger(0)
        val target = File.createTempFile("teleflip-dl-detach", ".bin")

        val controller =
            BrowserDownloadController(
                downloadRunner = { req ->
                    started.countDown()
                    try {
                        Thread.sleep(5_000)
                    } catch (expected: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    req.onProgress(UpdateDownloadProgress(10L, 100L))
                    UpdateDownloadResult.Cancelled
                },
                uiDispatcher = { it() },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) {
                    callbackInvocations.incrementAndGet()
                }

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    callbackInvocations.incrementAndGet()
                }
            },
        )

        try {
            assertTrue(controller.start("https://example.com/file.bin", "TeleFlip", target))
            assertTrue(started.await(5, TimeUnit.SECONDS))

            val wasActive = controller.detachAndCancel { idleNotified.countDown() }
            assertTrue(wasActive)
            assertTrue(idleNotified.await(5, TimeUnit.SECONDS))
            assertEquals("Detached callbacks must never be invoked after destroy", 0, callbackInvocations.get())
            assertFalse(controller.isDownloading)
        } finally {
            target.delete()
        }
    }

    @Test
    fun testStartWithContextResolvesDirectoryAndTargetOffCallerThread() {
        val callingThreadName = Thread.currentThread().name
        val dirThreadName = AtomicReference<String?>()
        val targetThreadName = AtomicReference<String?>()
        val requestedType = AtomicReference<StorageLocationType?>()
        val completed = CountDownLatch(1)
        val completedName = AtomicReference<String?>()
        val completedResult = AtomicReference<UpdateDownloadResult?>()
        val completedStaged = AtomicReference<Boolean?>()
        val dir =
            File.createTempFile("teleflip-dl-dir", "").apply {
                delete()
                mkdirs()
            }
        val mockContext = Mockito.mock(Context::class.java)

        val controller =
            BrowserDownloadController(
                downloadRunner = { req ->
                    assertEquals(File(dir, "report.pdf"), req.targetFile)
                    UpdateDownloadResult.Success(256L, 256L)
                },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { _, type ->
                    dirThreadName.set(Thread.currentThread().name)
                    requestedType.set(type)
                    dir
                },
                targetResolver = { directory, filename, _, _ ->
                    targetThreadName.set(Thread.currentThread().name)
                    File(directory, filename)
                },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) = Unit

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    completedName.set(fileName)
                    completedResult.set(result)
                    completedStaged.set(stagedOnSd)
                    completed.countDown()
                }
            },
        )

        try {
            assertTrue(
                controller.start(
                    context = mockContext,
                    url = "https://example.com/report.pdf",
                    userAgent = "TeleFlip",
                    fileName = "report.pdf",
                    contentLength = 256L,
                    selectedSd = false,
                ),
            )
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertNotEquals(callingThreadName, dirThreadName.get())
            assertNotEquals(callingThreadName, targetThreadName.get())
            assertEquals(StorageLocationType.INTERNAL, requestedType.get())
            assertEquals("report.pdf", completedName.get())
            assertEquals(UpdateDownloadResult.Success(256L, 256L), completedResult.get())
            assertEquals(false, completedStaged.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun testStartWithContextReportsIoFailureWhenNotSd() {
        val completed = CountDownLatch(1)
        val completedResult = AtomicReference<UpdateDownloadResult?>()
        val completedStaged = AtomicReference<Boolean?>()
        val downloadCalls = AtomicInteger(0)
        val sdCalls = AtomicInteger(0)
        val mockContext = Mockito.mock(Context::class.java)

        val controller =
            BrowserDownloadController(
                downloadRunner = {
                    downloadCalls.incrementAndGet()
                    UpdateDownloadResult.Success(1L, 1L)
                },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { _, _ -> throw IOException("Public Downloads unavailable") },
                sdStagingRunner = { _, fileName, _, _, _ ->
                    sdCalls.incrementAndGet()
                    fileName to UpdateDownloadResult.Success(1L, 1L)
                },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) = Unit

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    completedResult.set(result)
                    completedStaged.set(stagedOnSd)
                    completed.countDown()
                }
            },
        )

        assertTrue(
            controller.start(
                context = mockContext,
                url = "https://example.com/file.bin",
                userAgent = "TeleFlip",
                fileName = "file.bin",
                contentLength = 100L,
                selectedSd = false,
            ),
        )
        assertTrue(completed.await(5, TimeUnit.SECONDS))
        assertEquals(UpdateDownloadResult.Failed("Public Downloads unavailable"), completedResult.get())
        assertEquals(false, completedStaged.get())
        assertEquals(0, downloadCalls.get())
        assertEquals(0, sdCalls.get())
    }

    @Test
    fun testStartWithContextFallsBackToSdStagingOnIoExceptionWhenSdSelected() {
        val completed = CountDownLatch(1)
        val completedName = AtomicReference<String?>()
        val completedResult = AtomicReference<UpdateDownloadResult?>()
        val completedStaged = AtomicReference<Boolean?>()
        val requestedType = AtomicReference<StorageLocationType?>()
        val stagedFile = File.createTempFile("teleflip-sd-stage", ".tmp")
        val mockContext = Mockito.mock(Context::class.java)

        val controller =
            BrowserDownloadController(
                downloadRunner = { req ->
                    assertEquals(stagedFile, req.targetFile)
                    assertEquals(1024L, req.maxBytes)
                    UpdateDownloadResult.Success(512L, 512L)
                },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { _, type ->
                    requestedType.set(type)
                    throw IOException("SD card Downloads unavailable")
                },
                sdStagingRunner = { _, fileName, _, _, runner ->
                    val res = runner(stagedFile, 1024L)
                    "staged-$fileName" to res
                },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) = Unit

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    completedName.set(fileName)
                    completedResult.set(result)
                    completedStaged.set(stagedOnSd)
                    completed.countDown()
                }
            },
        )

        try {
            assertTrue(
                controller.start(
                    context = mockContext,
                    url = "https://example.com/song.mp3",
                    userAgent = "TeleFlip",
                    fileName = "song.mp3",
                    contentLength = 512L,
                    selectedSd = true,
                ),
            )
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertEquals(StorageLocationType.SD_CARD, requestedType.get())
            assertEquals("staged-song.mp3", completedName.get())
            assertEquals(UpdateDownloadResult.Success(512L, 512L), completedResult.get())
            assertEquals(true, completedStaged.get())
        } finally {
            stagedFile.delete()
        }
    }

    @Test
    fun testCancelDuringDirectoryResolutionAbortsBeforeTargetOrHttpStream() {
        val resolving = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val completedResult = AtomicReference<UpdateDownloadResult?>()
        val targetResolverCalls = AtomicInteger(0)
        val downloadCalls = AtomicInteger(0)
        val mockContext = Mockito.mock(Context::class.java)
        val dir =
            File.createTempFile("teleflip-dl-cancel-dir", "").apply {
                delete()
                mkdirs()
            }

        val controller =
            BrowserDownloadController(
                downloadRunner = {
                    downloadCalls.incrementAndGet()
                    UpdateDownloadResult.Success(1L, 1L)
                },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { _, _ ->
                    resolving.countDown()
                    try {
                        Thread.sleep(5_000)
                    } catch (expected: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    dir
                },
                targetResolver = { directory, filename, _, _ ->
                    targetResolverCalls.incrementAndGet()
                    File(directory, filename)
                },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) = Unit

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    completedResult.set(result)
                    completed.countDown()
                }
            },
        )

        try {
            assertTrue(
                controller.start(
                    context = mockContext,
                    url = "https://example.com/file.bin",
                    userAgent = "TeleFlip",
                    fileName = "file.bin",
                    contentLength = 100L,
                    selectedSd = false,
                ),
            )
            assertTrue(resolving.await(5, TimeUnit.SECONDS))
            assertTrue(controller.cancel())
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertEquals(UpdateDownloadResult.Cancelled, completedResult.get())
            assertEquals(0, targetResolverCalls.get())
            assertEquals(0, downloadCalls.get())
            assertFalse(controller.isDownloading)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun testDetachAndCancelDuringDirectoryResolutionDropsCallbacksAndNotifiesIdle() {
        val resolving = CountDownLatch(1)
        val idleNotified = CountDownLatch(1)
        val callbackInvocations = AtomicInteger(0)
        val downloadCalls = AtomicInteger(0)
        val mockContext = Mockito.mock(Context::class.java)
        val dir =
            File.createTempFile("teleflip-dl-detach-dir", "").apply {
                delete()
                mkdirs()
            }

        val controller =
            BrowserDownloadController(
                downloadRunner = {
                    downloadCalls.incrementAndGet()
                    UpdateDownloadResult.Success(1L, 1L)
                },
                uiDispatcher = { it() },
                downloadDirectoryProvider = { _, _ ->
                    resolving.countDown()
                    try {
                        Thread.sleep(5_000)
                    } catch (expected: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    dir
                },
            )
        controller.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) {
                    callbackInvocations.incrementAndGet()
                }

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                    stagedOnSd: Boolean,
                ) {
                    callbackInvocations.incrementAndGet()
                }
            },
        )

        try {
            assertTrue(
                controller.start(
                    context = mockContext,
                    url = "https://example.com/file.bin",
                    userAgent = "TeleFlip",
                    fileName = "file.bin",
                    contentLength = 100L,
                    selectedSd = false,
                ),
            )
            assertTrue(resolving.await(5, TimeUnit.SECONDS))
            assertTrue(controller.detachAndCancel { idleNotified.countDown() })
            assertTrue(idleNotified.await(5, TimeUnit.SECONDS))
            assertEquals(0, callbackInvocations.get())
            assertEquals(0, downloadCalls.get())
            assertFalse(controller.isDownloading)
        } finally {
            dir.deleteRecursively()
        }
    }
}
