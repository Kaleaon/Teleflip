// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.os.Handler
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class Camera2LifecycleHelperTest {
    @Test
    fun openCamera_lateOnOpenedAfterTimeoutClosesCameraOnceAndInvalidatesSession() {
        val helper = Camera2LifecycleHelper(callbackTimeoutMs = 25L)
        val device = mock(CameraDevice::class.java)
        val callbackRef = AtomicReference<CameraDevice.StateCallback?>()
        val abandoned = AtomicBoolean(false)

        val opened =
            helper.openCamera(
                cameraId = "0",
                isSessionValid = { !abandoned.get() },
                onAbandon = { abandoned.set(true) },
                onActiveDeviceLost = {},
                cameraOpener = { _, cb, _ -> callbackRef.set(cb) },
                handler = mock(Handler::class.java),
                tag = "TestTag",
            )

        assertNull(opened)
        assertTrue("Expected session to be invalidated on timeout", abandoned.get())
        callbackRef.get()!!.onOpened(device)
        verify(device, times(1)).close()
    }

    @Test
    fun createCaptureSession_lateOnConfiguredAfterTimeoutClosesSessionOnceAndInvalidatesSession() {
        val helper = Camera2LifecycleHelper(callbackTimeoutMs = 25L)
        val device = mock(CameraDevice::class.java)
        val session = mock(CameraCaptureSession::class.java)
        val callbackRef = AtomicReference<CameraCaptureSession.StateCallback?>()
        val abandoned = AtomicBoolean(false)

        val configured =
            helper.createCaptureSession(
                device = device,
                surfaces = listOf(mock(Surface::class.java)),
                isSessionValid = { !abandoned.get() },
                onAbandon = { abandoned.set(true) },
                sessionCreator = { _, _, cb, _ -> callbackRef.set(cb) },
                handler = mock(Handler::class.java),
                tag = "TestTag",
            )

        assertNull(configured)
        assertTrue("Expected session to be invalidated on timeout", abandoned.get())
        callbackRef.get()!!.onConfigured(session)
        verify(session, times(1)).close()
    }

    @Test
    fun openCamera_throwsAfterCapturingCallbackAbandonsAndClosesLateDevice() {
        val helper = Camera2LifecycleHelper(callbackTimeoutMs = 50L)
        val device = mock(CameraDevice::class.java)
        val callbackRef = AtomicReference<CameraDevice.StateCallback?>()
        val abandoned = AtomicBoolean(false)

        val opened =
            helper.openCamera(
                cameraId = "0",
                isSessionValid = { true },
                onAbandon = { abandoned.set(true) },
                onActiveDeviceLost = {},
                cameraOpener = { _, cb, _ ->
                    callbackRef.set(cb)
                    throw RuntimeException("HAL failure")
                },
                handler = mock(Handler::class.java),
                tag = "TestTag",
            )

        assertNull(opened)
        assertTrue(abandoned.get())
        callbackRef.get()!!.onOpened(device)
        verify(device, times(1)).close()
    }

    @Test
    fun createCaptureSession_interruptedWaitAbandonsAndClosesLateSession() {
        val helper = Camera2LifecycleHelper(callbackTimeoutMs = 5_000L)
        val device = mock(CameraDevice::class.java)
        val session = mock(CameraCaptureSession::class.java)
        val callbackRef = AtomicReference<CameraCaptureSession.StateCallback?>()
        val abandoned = AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val interruptedAfterReturn = AtomicBoolean(false)
        val resultRef = AtomicReference<CameraCaptureSession?>(session)

        val worker =
            Thread {
                val res =
                    helper.createCaptureSession(
                        device = device,
                        surfaces = listOf(mock(Surface::class.java)),
                        isSessionValid = { true },
                        onAbandon = { abandoned.set(true) },
                        sessionCreator = { _, _, cb, _ ->
                            callbackRef.set(cb)
                            entered.countDown()
                        },
                        handler = mock(Handler::class.java),
                        tag = "TestTag",
                    )
                resultRef.set(res)
                interruptedAfterReturn.set(Thread.currentThread().isInterrupted)
            }
        worker.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        worker.interrupt()
        worker.join(2_000L)

        assertNull(resultRef.get())
        assertTrue("Expected interrupt flag to be restored", interruptedAfterReturn.get())
        assertTrue(abandoned.get())
        callbackRef.get()!!.onConfigured(session)
        verify(session, times(1)).close()
    }

    @Test
    fun openCamera_concurrentTimeoutAndOnOpenedNeverLeaksOrReturnsClosedCamera() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val helper = Camera2LifecycleHelper(callbackTimeoutMs = 1L)
            repeat(60) {
                val closeCount = AtomicInteger(0)
                val device = mock(CameraDevice::class.java)
                doAnswer {
                    closeCount.incrementAndGet()
                    null
                }.`when`(device).close()
                val deliveredLatch = CountDownLatch(1)
                val abandoned = AtomicBoolean(false)

                val result =
                    helper.openCamera(
                        cameraId = "0",
                        isSessionValid = { !abandoned.get() },
                        onAbandon = { abandoned.set(true) },
                        onActiveDeviceLost = {},
                        cameraOpener = { _, cb, _ ->
                            executor.execute {
                                Thread.sleep(1)
                                cb.onOpened(device)
                                deliveredLatch.countDown()
                            }
                        },
                        handler = mock(Handler::class.java),
                        tag = "TestTag",
                    )

                assertTrue(deliveredLatch.await(2, TimeUnit.SECONDS))
                if (result != null) {
                    assertSame(device, result)
                    assertEquals("Returned camera must not be closed", 0, closeCount.get())
                } else {
                    assertEquals("Abandoned camera must be closed exactly once", 1, closeCount.get())
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun createCaptureSession_concurrentTimeoutAndOnConfiguredNeverLeaksOrReturnsClosedSession() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val helper = Camera2LifecycleHelper(callbackTimeoutMs = 1L)
            val device = mock(CameraDevice::class.java)
            val surface = mock(Surface::class.java)
            repeat(60) {
                val closeCount = AtomicInteger(0)
                val session = mock(CameraCaptureSession::class.java)
                doAnswer {
                    closeCount.incrementAndGet()
                    null
                }.`when`(session).close()
                val deliveredLatch = CountDownLatch(1)
                val abandoned = AtomicBoolean(false)

                val result =
                    helper.createCaptureSession(
                        device = device,
                        surfaces = listOf(surface),
                        isSessionValid = { !abandoned.get() },
                        onAbandon = { abandoned.set(true) },
                        sessionCreator = { _, _, cb, _ ->
                            executor.execute {
                                Thread.sleep(1)
                                cb.onConfigured(session)
                                deliveredLatch.countDown()
                            }
                        },
                        handler = mock(Handler::class.java),
                        tag = "TestTag",
                    )

                assertTrue(deliveredLatch.await(2, TimeUnit.SECONDS))
                if (result != null) {
                    assertSame(session, result)
                    assertEquals("Returned capture session must not be closed", 0, closeCount.get())
                } else {
                    assertEquals("Abandoned capture session must be closed exactly once", 1, closeCount.get())
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
