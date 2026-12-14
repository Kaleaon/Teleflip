// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.update.UpdateDownloadProgress
import com.teleflip.app.update.UpdateDownloadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BrowserDownloadControllerTest {
    @Test
    fun testStartDispatchesProgressAndCompletionAndRejectsConcurrentStart() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val progressCount = AtomicInteger(0)
        var finalResult: UpdateDownloadResult? = null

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
                ) {
                    finalResult = result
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
}
