// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.Camera
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.teleflip.app.telegram.QrLoginLinkValidator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rear-camera NV21 QR code scanner modeled on [VideoNoteRecorder].
 *
 * Uses the legacy [Camera] API for Android 8.1 Go (`minSdk 26`) compatibility
 * and decodes preview frames with the bundled ZXing [QRCodeReader].
 *
 * Camera resources are released immediately when a valid `tg://login?token=`
 * QR code is decoded, when camera initialization fails, or when [stopScanning]
 * is called.
 */
@Suppress("DEPRECATION")
class QrCodeScanner(
    private val context: Context,
) {
    internal var camera: Camera? = null
    internal var cameraCountProvider: () -> Int = { Camera.getNumberOfCameras() }
    internal var cameraInfoProvider: (Int, Camera.CameraInfo) -> Unit = { id, info -> Camera.getCameraInfo(id, info) }
    internal var cameraOpener: (Int) -> Camera = { id -> Camera.open(id) }
    internal var frameDecoder: (ByteArray, Int, Int) -> String? = { data, width, height -> decodeNv21(data, width, height) }
    internal var mainExecutor: (Runnable) -> Unit = { runnable ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            mainHandler.post(runnable)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanning = AtomicBoolean(false)
    private val decoding = AtomicBoolean(false)
    private var lastDecodeAttemptMs: Long = 0L
    private var decodeExecutor: ExecutorService? = null
    private var previewWidth: Int = 0
    private var previewHeight: Int = 0
    private var onQrDecoded: ((String) -> Unit)? = null
    private var onInvalidQr: ((String) -> Unit)? = null

    fun isScanning(): Boolean = scanning.get()

    /**
     * Opens the rear camera, starts preview on [holder], and decodes NV21 frames.
     * Returns false (with no camera left open) if camera hardware is unavailable or
     * fails to initialize.
     */
    fun startScanning(
        holder: SurfaceHolder,
        onQrDecoded: (String) -> Unit,
        onInvalidQr: (String) -> Unit,
    ): Boolean {
        stopScanning()
        val cam = openRearCamera() ?: return false
        camera = cam
        this.onQrDecoded = onQrDecoded
        this.onInvalidQr = onInvalidQr
        return try {
            configureCameraParameters(cam)
            val previewSize = cam.parameters.previewSize
            previewWidth = previewSize?.width ?: DEFAULT_PREVIEW_WIDTH
            previewHeight = previewSize?.height ?: DEFAULT_PREVIEW_HEIGHT
            cam.setPreviewDisplay(holder)
            decodeExecutor = Executors.newSingleThreadExecutor()
            scanning.set(true)
            lastDecodeAttemptMs = 0L
            cam.setPreviewCallback { data, _ ->
                onPreviewFrame(data)
            }
            cam.startPreview()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start QR camera preview: ${e.message}")
            stopScanning()
            false
        }
    }

    /** Triggers a one-shot autofocus pass if the camera is currently active. */
    fun requestAutoFocus() {
        val cam = camera ?: return
        if (!scanning.get()) return
        runCatching {
            cam.autoFocus { _, _ -> }
        }
    }

    /** Stops preview, shuts down frame decoding, and releases the camera. */
    fun stopScanning() {
        scanning.set(false)
        decoding.set(false)
        onQrDecoded = null
        onInvalidQr = null
        val executor = decodeExecutor
        decodeExecutor = null
        runCatching { executor?.shutdownNow() }
        val cam = camera
        camera = null
        if (cam != null) {
            runCatching { cam.setPreviewCallback(null) }
            runCatching { cam.stopPreview() }
            runCatching { cam.release() }
        }
    }

    private fun onPreviewFrame(data: ByteArray?) {
        if (data == null || !scanning.get()) return
        val now = System.currentTimeMillis()
        if (now - lastDecodeAttemptMs < DECODE_INTERVAL_MS) return
        if (!decoding.compareAndSet(false, true)) return
        lastDecodeAttemptMs = now
        val width = previewWidth
        val height = previewHeight
        val frameCopy = data.copyOf()
        val executor = decodeExecutor
        if (executor == null || executor.isShutdown) {
            decoding.set(false)
            return
        }
        try {
            executor.execute {
                try {
                    if (!scanning.get()) return@execute
                    val decodedText = frameDecoder(frameCopy, width, height) ?: return@execute
                    handleDecodedText(decodedText)
                } finally {
                    decoding.set(false)
                }
            }
        } catch (_: Exception) {
            decoding.set(false)
        }
    }

    private fun handleDecodedText(decodedText: String) {
        val normalized = QrLoginLinkValidator.normalize(decodedText)
        if (normalized != null) {
            if (!scanning.compareAndSet(true, false)) return
            val callback = onQrDecoded
            mainExecutor(
                Runnable {
                    stopScanning()
                    callback?.invoke(normalized)
                },
            )
        } else {
            if (!scanning.compareAndSet(true, false)) return
            val invalidCallback = onInvalidQr
            mainExecutor(
                Runnable {
                    stopScanning()
                    invalidCallback?.invoke(decodedText)
                },
            )
        }
    }

    private fun openRearCamera(): Camera? {
        val id = preferredRearCameraId()
        if (id < 0) return null
        var cam: Camera? = null
        return try {
            cam = cameraOpener(id)
            val info = Camera.CameraInfo()
            cameraInfoProvider(id, info)
            cam.setDisplayOrientation(info.orientation)
            cam
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open rear camera: ${e.message}")
            runCatching { cam?.release() }
            null
        }
    }

    internal fun preferredRearCameraId(): Int {
        var fallback = -1
        val info = Camera.CameraInfo()
        val count = cameraCountProvider()
        for (id in 0 until count) {
            cameraInfoProvider(id, info)
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) return id
            if (fallback < 0) fallback = id
        }
        return fallback
    }

    private fun configureCameraParameters(cam: Camera) {
        val params = cam.parameters
        if (params.supportedPreviewFormats?.contains(ImageFormat.NV21) == true) {
            params.previewFormat = ImageFormat.NV21
        }
        val sizes = params.supportedPreviewSizes
        if (!sizes.isNullOrEmpty()) {
            val chosen = choosePreviewSize(sizes.map { it.width to it.height })
            if (chosen != null) {
                params.setPreviewSize(chosen.first, chosen.second)
            }
        }
        val focusModes = params.supportedFocusModes
        when {
            focusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true ->
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            focusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO) == true ->
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
            focusModes?.contains(Camera.Parameters.FOCUS_MODE_AUTO) == true ->
                params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
        }
        cam.parameters = params
    }

    companion object {
        private const val TAG = "QrCodeScanner"
        private const val DECODE_INTERVAL_MS = 200L
        private const val DEFAULT_PREVIEW_WIDTH = 640
        private const val DEFAULT_PREVIEW_HEIGHT = 480
        private const val MAX_PREVIEW_WIDTH = 1280
        private const val TARGET_PREVIEW_PIXELS = 640 * 480

        val requiredPermissions: Array<String> = arrayOf(Manifest.permission.CAMERA)

        fun hasPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

        fun hasCameraHardware(context: Context): Boolean {
            val pm = context.packageManager ?: return false
            return pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
                pm.hasSystemFeature(PackageManager.FEATURE_CAMERA)
        }

        /**
         * Chooses a preview size close to 640x480 (capped at 1280px wide) so ZXing
         * decoding remains responsive on low-RAM Android 8.1 Go devices.
         */
        fun choosePreviewSize(sizes: List<Pair<Int, Int>>): Pair<Int, Int>? {
            if (sizes.isEmpty()) return null
            val bounded = sizes.filter { (w, h) -> w > 0 && h > 0 && w <= MAX_PREVIEW_WIDTH }
            val candidates = bounded.ifEmpty { sizes.filter { (w, h) -> w > 0 && h > 0 } }
            return candidates.minByOrNull { (w, h) -> kotlin.math.abs((w * h) - TARGET_PREVIEW_PIXELS) }
        }

        /**
         * Decodes a QR code from an NV21 camera preview frame using ZXing [QRCodeReader].
         * Returns the decoded text or null if no QR code was detected in the frame.
         */
        fun decodeNv21(
            data: ByteArray,
            width: Int,
            height: Int,
        ): String? {
            if (width <= 0 || height <= 0 || data.size < width * height) return null
            val source =
                PlanarYUVLuminanceSource(
                    data,
                    width,
                    height,
                    0,
                    0,
                    width,
                    height,
                    false,
                )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val reader = QRCodeReader()
            val hints = mapOf(DecodeHintType.TRY_HARDER to java.lang.Boolean.TRUE)
            return try {
                reader.decode(bitmap, hints).text
            } catch (_: NotFoundException) {
                null
            } catch (_: Exception) {
                null
            } finally {
                reader.reset()
            }
        }
    }
}
