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
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.teleflip.app.telegram.QrLoginLinkValidator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rear-camera NV21 QR code scanner modeled on [VideoNoteRecorder].
 *
 * Uses the legacy [Camera] API for Android 8.1 Go (`minSdk 26`) compatibility
 * and decodes preview frames with the bundled ZXing [QRCodeReader].
 *
 * All Camera HAL lifecycle operations execute on a dedicated single-threaded
 * daemon worker, preview frames reuse preallocated NV21 callback buffers, and
 * callbacks are delivered on the main looper.
 */
@Suppress("DEPRECATION")
class QrCodeScanner(
    private val context: Context,
) {
    @Volatile internal var camera: Camera? = null
    internal var cameraCountProvider: () -> Int = { Camera.getNumberOfCameras() }
    internal var cameraInfoProvider: (Int, Camera.CameraInfo) -> Unit = { id, info -> Camera.getCameraInfo(id, info) }
    internal var cameraOpener: (Int) -> Camera = { id -> Camera.open(id) }
    internal var workerExecutor: ExecutorService = sharedWorkerExecutor
    internal var decodeExecutor: ExecutorService = sharedDecodeExecutor
    internal var timeProvider: () -> Long = System::currentTimeMillis
    internal var frameDecoder: (ByteArray, Int, Int) -> String? = { data, width, height ->
        decodeNv21(data, width, height, decodeReader)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    internal var mainPoster: (() -> Unit) -> Unit = { action -> mainHandler.post(action) }

    private val sessionId = AtomicInteger(0)
    private val scanning = AtomicBoolean(false)
    private val decoding = AtomicBoolean(false)
    private val decodeReader = QRCodeReader()

    @Volatile private var lastDecodeAttemptMs: Long = 0L

    @Volatile private var previewWidth: Int = 0

    @Volatile private var previewHeight: Int = 0

    @Volatile private var onQrDecoded: ((String) -> Unit)? = null

    @Volatile private var onInvalidQr: ((String) -> Unit)? = null

    fun isScanning(): Boolean = scanning.get()

    /**
     * Asynchronously opens the rear camera, starts preview on [holder], and decodes NV21 frames.
     * All Camera HAL work runs on [workerExecutor]; [onStarted], [onQrDecoded], and [onInvalidQr]
     * are delivered on the main looper.
     */
    fun startScanning(
        holder: SurfaceHolder,
        onQrDecoded: (String) -> Unit,
        onInvalidQr: (String) -> Unit,
        onStarted: (Boolean) -> Unit = {},
    ) {
        val mySession = sessionId.incrementAndGet()
        scanning.set(false)
        decoding.set(false)
        mainHandler.removeCallbacksAndMessages(null)
        this.onQrDecoded = onQrDecoded
        this.onInvalidQr = onInvalidQr
        workerExecutor.execute {
            val started = startScanningOnWorker(mySession, holder)
            if (sessionId.get() == mySession) {
                postToMain {
                    if (sessionId.get() == mySession) {
                        onStarted(started)
                    }
                }
            }
        }
    }

    /** Triggers a one-shot autofocus pass on the worker thread if the camera is currently active. */
    fun requestAutoFocus() {
        val mySession = sessionId.get()
        if (!scanning.get()) return
        workerExecutor.execute {
            val cam = camera
            if (cam != null && scanning.get() && sessionId.get() == mySession) {
                runCatching {
                    cam.autoFocus { _, _ -> }
                }
            }
        }
    }

    /** Stops preview, clears pending main-thread callbacks, and releases the camera asynchronously. */
    fun stopScanning() {
        stopScanning(onComplete = null)
    }

    /** Stops preview, clears pending main-thread callbacks, releases the camera, and notifies [onComplete]. */
    fun stopScanning(onComplete: (() -> Unit)?) {
        sessionId.incrementAndGet()
        scanning.set(false)
        decoding.set(false)
        onQrDecoded = null
        onInvalidQr = null
        mainHandler.removeCallbacksAndMessages(null)
        workerExecutor.execute {
            releaseCameraOnWorker()
            if (onComplete != null) {
                postToMain { onComplete() }
            }
        }
    }

    private fun startScanningOnWorker(
        mySession: Int,
        holder: SurfaceHolder,
    ): Boolean {
        releaseCameraOnWorker()
        var started = false
        if (sessionId.get() == mySession) {
            val cam = openRearCamera()
            if (cam != null) {
                if (sessionId.get() != mySession) {
                    runCatching { cam.release() }
                } else {
                    camera = cam
                    started = configureAndStartPreviewOnWorker(mySession, cam, holder)
                }
            }
        }
        return started
    }

    private fun configureAndStartPreviewOnWorker(
        mySession: Int,
        cam: Camera,
        holder: SurfaceHolder,
    ): Boolean =
        try {
            val previewFormat = configureCameraParameters(cam)
            if (sessionId.get() != mySession) {
                releaseCameraOnWorker()
                false
            } else {
                cam.setPreviewDisplay(holder)
                val bufferSize = calculatePreviewBufferSize(previewWidth, previewHeight, previewFormat)
                lastDecodeAttemptMs = 0L
                cam.setPreviewCallbackWithBuffer { data, callbackCamera ->
                    onPreviewFrame(mySession, callbackCamera ?: cam, data)
                }
                repeat(PREVIEW_BUFFER_COUNT) {
                    cam.addCallbackBuffer(ByteArray(bufferSize))
                }
                if (sessionId.get() != mySession) {
                    releaseCameraOnWorker()
                    false
                } else {
                    scanning.set(true)
                    cam.startPreview()
                    true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start QR camera preview: ${e.message}")
            scanning.set(false)
            releaseCameraOnWorker()
            false
        }

    private fun releaseCameraOnWorker() {
        val cam = camera
        camera = null
        if (cam != null) {
            runCatching { cam.setPreviewCallbackWithBuffer(null) }
            runCatching { cam.stopPreview() }
            runCatching { cam.release() }
        }
    }

    private fun onPreviewFrame(
        frameSession: Int,
        cam: Camera,
        data: ByteArray?,
    ) {
        if (data == null || !isSessionActive(frameSession, cam)) return
        val now = timeProvider()
        val throttled = now - lastDecodeAttemptMs < DECODE_INTERVAL_MS
        if (throttled || !decoding.compareAndSet(false, true)) {
            returnBufferIfActive(frameSession, cam, data)
            return
        }
        lastDecodeAttemptMs = now
        val width = previewWidth
        val height = previewHeight
        try {
            decodeExecutor.execute {
                decodeFrameOnWorker(frameSession, cam, data, width, height)
            }
        } catch (_: Exception) {
            if (sessionId.get() == frameSession) {
                decoding.set(false)
            }
            returnBufferIfActive(frameSession, cam, data)
        }
    }

    private fun decodeFrameOnWorker(
        frameSession: Int,
        cam: Camera,
        data: ByteArray,
        width: Int,
        height: Int,
    ) {
        try {
            if (isSessionActive(frameSession, cam)) {
                val decodedText = frameDecoder(data, width, height)
                if (decodedText != null) {
                    handleDecodedText(frameSession, decodedText)
                }
            }
        } finally {
            if (sessionId.get() == frameSession) {
                decoding.set(false)
            }
            returnBufferIfActive(frameSession, cam, data)
        }
    }

    private fun isSessionActive(
        frameSession: Int,
        cam: Camera,
    ): Boolean = scanning.get() && sessionId.get() == frameSession && camera === cam

    private fun returnBufferIfActive(
        frameSession: Int,
        cam: Camera,
        data: ByteArray,
    ) {
        if (isSessionActive(frameSession, cam)) {
            runCatching { cam.addCallbackBuffer(data) }
        }
    }

    private fun handleDecodedText(
        frameSession: Int,
        decodedText: String,
    ) {
        if (sessionId.get() != frameSession || !scanning.compareAndSet(true, false)) return
        val normalized = QrLoginLinkValidator.normalize(decodedText)
        val callback = if (normalized != null) onQrDecoded else onInvalidQr
        val payload = normalized ?: decodedText
        postToMain {
            if (sessionId.get() == frameSession) {
                stopScanning()
                callback?.invoke(payload)
            }
        }
    }

    private fun postToMain(action: () -> Unit) {
        mainPoster(action)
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

    private fun configureCameraParameters(cam: Camera): Int {
        val params = cam.parameters
        if (params.supportedPreviewFormats?.contains(ImageFormat.NV21) == true) {
            params.previewFormat = ImageFormat.NV21
        }
        val sizes = params.supportedPreviewSizes
        val chosen =
            if (!sizes.isNullOrEmpty()) {
                choosePreviewSize(sizes.map { it.width to it.height })?.also { (w, h) ->
                    params.setPreviewSize(w, h)
                }
            } else {
                null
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
        val previewSize = params.previewSize
        previewWidth = chosen?.first ?: previewSize?.width ?: DEFAULT_PREVIEW_WIDTH
        previewHeight = chosen?.second ?: previewSize?.height ?: DEFAULT_PREVIEW_HEIGHT
        val format = params.previewFormat
        return if (ImageFormat.getBitsPerPixel(format) > 0) format else ImageFormat.NV21
    }

    companion object {
        private const val TAG = "QrCodeScanner"
        private const val DECODE_INTERVAL_MS = 200L
        private const val DEFAULT_PREVIEW_WIDTH = 640
        private const val DEFAULT_PREVIEW_HEIGHT = 480
        private const val MAX_PREVIEW_WIDTH = 1280
        private const val TARGET_PREVIEW_PIXELS = 640 * 480
        private const val PREVIEW_BUFFER_COUNT = 2
        private const val NV21_BITS_PER_PIXEL = 12

        private val sharedWorkerExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "QrCodeScannerWorker").apply {
                    isDaemon = true
                }
            }

        private val sharedDecodeExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "QrCodeScannerDecodeWorker").apply {
                    isDaemon = true
                }
            }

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
         * Calculates the byte size of a preview frame buffer from [width], [height],
         * and [ImageFormat.getBitsPerPixel].
         */
        internal fun calculatePreviewBufferSize(
            width: Int,
            height: Int,
            format: Int = ImageFormat.NV21,
        ): Int {
            val bitsPerPixel = ImageFormat.getBitsPerPixel(format)
            val effectiveBitsPerPixel = if (bitsPerPixel > 0) bitsPerPixel else NV21_BITS_PER_PIXEL
            return (width * height * effectiveBitsPerPixel) / 8
        }

        /**
         * Decodes a QR code from an NV21 camera preview frame using ZXing [QRCodeReader].
         * Rectangular frames are cropped to a centered square matching the viewfinder;
         * square inputs decode the full frame. Returns the decoded text or null.
         */
        fun decodeNv21(
            data: ByteArray,
            width: Int,
            height: Int,
            reader: QRCodeReader = QRCodeReader(),
        ): String? {
            if (width <= 0 || height <= 0 || data.size < width * height) return null
            val cropSize = minOf(width, height)
            val left = (width - cropSize) / 2
            val top = (height - cropSize) / 2
            val source =
                PlanarYUVLuminanceSource(
                    data,
                    width,
                    height,
                    left,
                    top,
                    cropSize,
                    cropSize,
                    false,
                )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            return try {
                reader.decode(bitmap).text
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
