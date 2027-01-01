// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.util.Log
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared synchronous-with-timeout Camera2 lifecycle helper with race-free
 * single-owner handoff for [CameraDevice] opens and [CameraCaptureSession]
 * configuration.
 *
 * When a wait times out, throws, or is interrupted, the handoff is atomically
 * marked abandoned and the caller session token is invalidated. Any late
 * `onOpened` or `onConfigured` callback immediately closes the resource inside
 * `runCatching` and never leaks it in a discarded reference.
 */
internal class Camera2LifecycleHelper(
    internal var callbackTimeoutMs: Long = DEFAULT_CALLBACK_TIMEOUT_MS,
) {
    fun openCamera(
        cameraId: String,
        isSessionValid: () -> Boolean,
        onAbandon: () -> Unit,
        onActiveDeviceLost: (CameraDevice) -> Unit,
        cameraOpener: (String, CameraDevice.StateCallback, Handler) -> Unit,
        handler: Handler,
        tag: String,
    ): CameraDevice? {
        val handoff = SingleOwnerHandoff<CameraDevice>(isSessionValid, onAbandon)
        val callback =
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    handoff.deliver(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    handoff.failWithResource(camera)
                    onActiveDeviceLost(camera)
                }

                override fun onError(
                    camera: CameraDevice,
                    error: Int,
                ) {
                    Log.e(tag, "CameraDevice error ($error) for camera $cameraId")
                    handoff.failWithResource(camera)
                    onActiveDeviceLost(camera)
                }
            }
        return try {
            cameraOpener(cameraId, callback, handler)
            handoff.awaitOrAbandon(callbackTimeoutMs) {
                Log.e(tag, "Timed out waiting for camera $cameraId to open")
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to open camera $cameraId: ${e.message}")
            handoff.abandon()
            null
        }
    }

    fun createCaptureSession(
        device: CameraDevice,
        surfaces: List<Surface>,
        isSessionValid: () -> Boolean,
        onAbandon: () -> Unit,
        sessionCreator: (CameraDevice, List<Surface>, CameraCaptureSession.StateCallback, Handler) -> Unit,
        handler: Handler,
        tag: String,
    ): CameraCaptureSession? {
        val handoff = SingleOwnerHandoff<CameraCaptureSession>(isSessionValid, onAbandon)
        val callback =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    handoff.deliver(session)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    Log.e(tag, "Failed to configure CameraCaptureSession")
                    handoff.fail()
                }
            }
        return try {
            sessionCreator(device, surfaces, callback, handler)
            handoff.awaitOrAbandon(callbackTimeoutMs) {
                Log.e(tag, "Timed out waiting for CameraCaptureSession configuration")
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to create CameraCaptureSession: ${e.message}")
            handoff.abandon()
            null
        }
    }

    private class SingleOwnerHandoff<T : AutoCloseable>(
        private val isSessionValid: () -> Boolean,
        private val onAbandon: () -> Unit,
    ) {
        private val state = AtomicReference<Any?>(PENDING)
        private val latch = CountDownLatch(1)

        fun deliver(resource: T) {
            if (!isSessionValid() || !state.compareAndSet(PENDING, resource)) {
                runCatching { resource.close() }
            } else if (!isSessionValid() && state.compareAndSet(resource, ABANDONED)) {
                runCatching { resource.close() }
            }
            latch.countDown()
        }

        fun fail() {
            state.compareAndSet(PENDING, ABANDONED)
            latch.countDown()
        }

        fun failWithResource(resource: T) {
            state.compareAndSet(PENDING, ABANDONED)
            state.compareAndSet(resource, ABANDONED)
            runCatching { resource.close() }
            latch.countDown()
        }

        fun awaitOrAbandon(
            timeoutMs: Long,
            onTimeout: () -> Unit,
        ): T? {
            val completed =
                try {
                    latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    abandon()
                    return null
                }
            return if (!completed) {
                onTimeout()
                abandon()
                null
            } else {
                claimIfValid()
            }
        }

        fun abandon() {
            val previous = state.getAndSet(ABANDONED)
            extractResource(previous)?.let { resource ->
                runCatching { resource.close() }
            }
            onAbandon()
        }

        private fun claimIfValid(): T? {
            val resource = extractResource(state.getAndSet(ABANDONED)) ?: return null
            return if (isSessionValid()) {
                resource
            } else {
                runCatching { resource.close() }
                null
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun extractResource(value: Any?): T? =
            if (value !== PENDING && value !== ABANDONED) {
                value as? T
            } else {
                null
            }

        companion object {
            private val PENDING = Any()
            private val ABANDONED = Any()
        }
    }

    companion object {
        internal const val DEFAULT_CALLBACK_TIMEOUT_MS = 5_000L

        internal fun createCaptureSessionCompat(
            device: CameraDevice,
            surfaces: List<Surface>,
            callback: CameraCaptureSession.StateCallback,
            handler: Handler,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputs = surfaces.map { OutputConfiguration(it) }
                val executor = Executor { command -> handler.post(command) }
                val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, callback)
                device.createCaptureSession(config)
            } else {
                createLegacyCaptureSession(device, surfaces, callback, handler)
            }
        }

        @Suppress("DEPRECATION")
        private fun createLegacyCaptureSession(
            device: CameraDevice,
            surfaces: List<Surface>,
            callback: CameraCaptureSession.StateCallback,
            handler: Handler,
        ) {
            device.createCaptureSession(surfaces, callback, handler)
        }
    }
}
