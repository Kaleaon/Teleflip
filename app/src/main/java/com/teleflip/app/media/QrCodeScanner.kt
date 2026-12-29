// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.teleflip.app.IdleTimeoutExecutors
import com.teleflip.app.telegram.QrLoginLinkValidator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Rear-camera YUV_420_888 QR code scanner modeled on [VideoNoteRecorder].
 *
 * Uses the platform `android.hardware.camera2` API (`minSdk 26`) with zero extra
 * dependencies and decodes Y luminance frames with the bundled ZXing [QRCodeReader].
 *
 * All Camera2 HAL lifecycle operations execute on a dedicated single-threaded
 * daemon worker, preview analysis frames are read via [ImageReader] with every
 * [Image] closed in a `finally` block, and callbacks are delivered on the main looper.
 */
class QrCodeScanner(
    private val context: Context,
) {
    @Volatile internal var cameraDevice: CameraDevice? = null

    @Volatile internal var captureSession: CameraCaptureSession? = null

    @Volatile internal var imageReader: ImageReader? = null

    @Volatile internal var cameraThread: HandlerThread? = null

    private var cameraHandler: Handler? = null

    internal var cameraIdListProvider: () -> Array<String> = {
        cameraManager()?.cameraIdList ?: emptyArray()
    }
    internal var cameraCharacteristicsProvider: (String) -> CameraCharacteristics? = { id ->
        cameraManager()?.getCameraCharacteristics(id)
    }
    internal var cameraOpener: (String, CameraDevice.StateCallback, Handler) -> Unit = { id, callback, handler ->
        openCameraWithManager(id, callback, handler)
    }
    internal var captureSessionCreator: (
        CameraDevice,
        List<Surface>,
        CameraCaptureSession.StateCallback,
        Handler,
    ) -> Unit = { device, surfaces, callback, handler ->
        createCaptureSessionCompat(device, surfaces, callback, handler)
    }
    internal var imageReaderFactory: (Int, Int, Int, Int) -> ImageReader = { width, height, format, maxImages ->
        ImageReader.newInstance(width, height, format, maxImages)
    }
    internal var repeatingRequestStarter: (
        CameraDevice,
        CameraCaptureSession,
        List<Surface>,
        Int?,
        Handler,
    ) -> Unit = { device, session, targets, afMode, handler ->
        val requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        targets.forEach { requestBuilder.addTarget(it) }
        afMode?.let { requestBuilder.set(CaptureRequest.CONTROL_AF_MODE, it) }
        session.setRepeatingRequest(requestBuilder.build(), null, handler)
    }
    internal var autoFocusTriggerRunner: (
        CameraDevice,
        CameraCaptureSession,
        List<Surface>,
        Int?,
        Handler,
    ) -> Unit = { device, session, targets, afMode, handler ->
        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        targets.forEach { builder.addTarget(it) }
        afMode?.let { builder.set(CaptureRequest.CONTROL_AF_MODE, it) }
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
        session.capture(builder.build(), null, handler)
    }
    internal var cameraHandlerProvider: () -> Handler = { ensureCameraHandlerOnWorker() }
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

    @Volatile private var activePreviewSurface: Surface? = null

    @Volatile private var activeAfMode: Int? = null

    @Volatile private var supportsAutoFocus: Boolean = false

    @Volatile private var luminanceBuffer: ByteArray? = null

    @Volatile private var onQrDecoded: ((String) -> Unit)? = null

    @Volatile private var onInvalidQr: ((String) -> Unit)? = null

    fun isScanning(): Boolean = scanning.get()

    /**
     * Asynchronously opens the rear camera, starts preview on [holder], and decodes YUV_420_888 frames.
     * All Camera2 HAL work runs on [workerExecutor]; [onStarted], [onQrDecoded], and [onInvalidQr]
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
            triggerAutoFocusOnWorker(mySession)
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

    private fun triggerAutoFocusOnWorker(mySession: Int) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = activePreviewSurface ?: return
        val reader = imageReader ?: return
        if (!scanning.get() || sessionId.get() != mySession || !supportsAutoFocus) return
        runCatching {
            autoFocusTriggerRunner(device, session, listOf(preview, reader.surface), activeAfMode, cameraHandlerProvider())
        }
    }

    private fun startScanningOnWorker(
        mySession: Int,
        holder: SurfaceHolder,
    ): Boolean {
        releaseCameraOnWorker()
        if (sessionId.get() != mySession) return false
        val cameraId = preferredRearCameraId() ?: return false
        val characteristics = runCatching { cameraCharacteristicsProvider(cameraId) }.getOrNull()
        val handler = cameraHandlerProvider()
        val device = openRearCamera(cameraId, mySession, handler)
        if (device == null || sessionId.get() != mySession) {
            runCatching { device?.close() }
            releaseCameraOnWorker()
            return false
        }
        cameraDevice = device
        return configureAndStartPreviewOnWorker(mySession, device, characteristics, holder, handler)
    }

    private fun configureAndStartPreviewOnWorker(
        mySession: Int,
        device: CameraDevice,
        characteristics: CameraCharacteristics?,
        holder: SurfaceHolder,
        handler: Handler,
    ): Boolean =
        try {
            val previewSurface = holder.surface
            if (previewSurface == null || sessionId.get() != mySession) {
                releaseCameraOnWorker()
                false
            } else {
                configurePreviewSizeAndAf(characteristics)
                val reader = imageReaderFactory(previewWidth, previewHeight, ImageFormat.YUV_420_888, IMAGE_READER_MAX_IMAGES)
                imageReader = reader
                activePreviewSurface = previewSurface
                lastDecodeAttemptMs = 0L
                reader.setOnImageAvailableListener({ availableReader -> onImageAvailable(mySession, availableReader) }, handler)
                val session = createCaptureSessionSync(device, listOf(previewSurface, reader.surface), handler)
                if (session == null || sessionId.get() != mySession) {
                    runCatching { session?.close() }
                    releaseCameraOnWorker()
                    false
                } else {
                    captureSession = session
                    startRepeatingPreview(device, session, previewSurface, reader.surface, handler)
                    scanning.set(true)
                    true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start QR camera preview: ${e.message}")
            scanning.set(false)
            releaseCameraOnWorker()
            false
        }

    private fun configurePreviewSizeAndAf(characteristics: CameraCharacteristics?) {
        val streamMap = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val outputSizes = streamMap?.getOutputSizes(ImageFormat.YUV_420_888)
        val chosen =
            if (!outputSizes.isNullOrEmpty()) {
                choosePreviewSize(outputSizes.map { it.width to it.height })
            } else {
                null
            }
        previewWidth = chosen?.first ?: DEFAULT_PREVIEW_WIDTH
        previewHeight = chosen?.second ?: DEFAULT_PREVIEW_HEIGHT

        val afModes = characteristics?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        activeAfMode = selectPreferredAfMode(afModes)
        supportsAutoFocus = activeAfMode != null
    }

    private fun startRepeatingPreview(
        device: CameraDevice,
        session: CameraCaptureSession,
        previewSurface: Surface,
        readerSurface: Surface,
        handler: Handler,
    ) {
        repeatingRequestStarter(device, session, listOf(previewSurface, readerSurface), activeAfMode, handler)
    }

    private fun releaseCameraOnWorker() {
        val session = captureSession
        captureSession = null
        if (session != null) {
            runCatching { session.stopRepeating() }
            runCatching { session.close() }
        }
        val device = cameraDevice
        cameraDevice = null
        if (device != null) {
            runCatching { device.close() }
        }
        val reader = imageReader
        imageReader = null
        if (reader != null) {
            runCatching { reader.setOnImageAvailableListener(null, null) }
            runCatching { reader.close() }
        }
        activePreviewSurface = null
        activeAfMode = null
        supportsAutoFocus = false
        luminanceBuffer = null
        val thread = cameraThread
        cameraThread = null
        cameraHandler = null
        if (thread != null) {
            runCatching { thread.quitSafely() }
        }
    }

    private fun ensureCameraHandlerOnWorker(): Handler {
        val existingHandler = cameraHandler
        val existingThread = cameraThread
        if (existingHandler != null && existingThread != null && existingThread.isAlive) {
            return existingHandler
        }
        if (existingThread != null) {
            runCatching { existingThread.quitSafely() }
        }
        val thread =
            HandlerThread("QrCodeScannerCamera").apply {
                isDaemon = true
                start()
            }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler
        return handler
    }

    private fun onImageAvailable(
        frameSession: Int,
        reader: ImageReader,
    ) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        var yData: ByteArray? = null
        var width = 0
        var height = 0
        var shouldDecode = false
        try {
            if (isSessionActive(frameSession, reader)) {
                val now = timeProvider()
                val throttled = now - lastDecodeAttemptMs < DECODE_INTERVAL_MS
                if (!throttled && decoding.compareAndSet(false, true)) {
                    lastDecodeAttemptMs = now
                    width = image.width
                    height = image.height
                    yData = extractLuminancePlane(image, luminanceBuffer)
                    if (yData != null) {
                        luminanceBuffer = yData
                        shouldDecode = true
                    } else if (sessionId.get() == frameSession) {
                        decoding.set(false)
                    }
                }
            }
        } finally {
            runCatching { image.close() }
        }
        if (shouldDecode && yData != null) {
            dispatchDecode(frameSession, reader, yData, width, height)
        }
    }

    private fun dispatchDecode(
        frameSession: Int,
        reader: ImageReader,
        data: ByteArray,
        width: Int,
        height: Int,
    ) {
        try {
            decodeExecutor.execute {
                decodeFrameOnWorker(frameSession, reader, data, width, height)
            }
        } catch (_: Exception) {
            if (sessionId.get() == frameSession) {
                decoding.set(false)
            }
        }
    }

    private fun decodeFrameOnWorker(
        frameSession: Int,
        reader: ImageReader,
        data: ByteArray,
        width: Int,
        height: Int,
    ) {
        try {
            if (isSessionActive(frameSession, reader)) {
                val decodedText = frameDecoder(data, width, height)
                if (decodedText != null) {
                    handleDecodedText(frameSession, decodedText)
                }
            }
        } finally {
            if (sessionId.get() == frameSession) {
                decoding.set(false)
            }
        }
    }

    private fun isSessionActive(
        frameSession: Int,
        reader: ImageReader,
    ): Boolean = scanning.get() && sessionId.get() == frameSession && imageReader === reader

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

    private fun cameraManager(): CameraManager? = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private fun openCameraWithManager(
        cameraId: String,
        callback: CameraDevice.StateCallback,
        handler: Handler,
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("CAMERA permission not granted")
        }
        val manager = cameraManager() ?: throw IllegalStateException("CameraManager unavailable")
        manager.openCamera(cameraId, callback, handler)
    }

    private fun openRearCamera(
        cameraId: String,
        mySession: Int,
        handler: Handler,
    ): CameraDevice? {
        val openedRef = AtomicReference<CameraDevice?>(null)
        val latch = CountDownLatch(1)
        val callback =
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (sessionId.get() != mySession) {
                        runCatching { camera.close() }
                    } else {
                        openedRef.set(camera)
                    }
                    latch.countDown()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    latch.countDown()
                    if (cameraDevice === camera) {
                        workerExecutor.execute { releaseCameraOnWorker() }
                    }
                }

                override fun onError(
                    camera: CameraDevice,
                    error: Int,
                ) {
                    Log.e(TAG, "CameraDevice error ($error) for camera $cameraId")
                    runCatching { camera.close() }
                    latch.countDown()
                    if (cameraDevice === camera) {
                        workerExecutor.execute { releaseCameraOnWorker() }
                    }
                }
            }
        return try {
            cameraOpener(cameraId, callback, handler)
            if (!latch.await(CAMERA_CALLBACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Log.e(TAG, "Timed out waiting for camera $cameraId to open")
                runCatching { openedRef.getAndSet(null)?.close() }
                null
            } else {
                openedRef.get()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open rear camera: ${e.message}")
            runCatching { openedRef.getAndSet(null)?.close() }
            null
        }
    }

    private fun createCaptureSessionSync(
        device: CameraDevice,
        surfaces: List<Surface>,
        handler: Handler,
    ): CameraCaptureSession? {
        val sessionRef = AtomicReference<CameraCaptureSession?>(null)
        val latch = CountDownLatch(1)
        val callback =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    sessionRef.set(session)
                    latch.countDown()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    Log.e(TAG, "Failed to configure CameraCaptureSession")
                    latch.countDown()
                }
            }
        captureSessionCreator(device, surfaces, callback, handler)
        if (!latch.await(CAMERA_CALLBACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            Log.e(TAG, "Timed out waiting for CameraCaptureSession configuration")
            runCatching { sessionRef.getAndSet(null)?.close() }
            return null
        }
        return sessionRef.get()
    }

    private fun createCaptureSessionCompat(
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

    internal fun preferredRearCameraId(): String? {
        val ids = runCatching { cameraIdListProvider() }.getOrNull() ?: return null
        var fallback: String? = null
        for (id in ids) {
            val facing =
                runCatching { cameraCharacteristicsProvider(id)?.get(CameraCharacteristics.LENS_FACING) }.getOrNull()
            if (facing == CameraCharacteristics.LENS_FACING_BACK) return id
            if (fallback == null) fallback = id
        }
        return fallback
    }

    companion object {
        private const val TAG = "QrCodeScanner"
        private const val DECODE_INTERVAL_MS = 200L
        private const val CAMERA_CALLBACK_TIMEOUT_MS = 5_000L
        private const val DEFAULT_PREVIEW_WIDTH = 640
        private const val DEFAULT_PREVIEW_HEIGHT = 480
        private const val MAX_PREVIEW_WIDTH = 1280
        private const val TARGET_PREVIEW_PIXELS = 640 * 480
        private const val IMAGE_READER_MAX_IMAGES = 2

        private val sharedWorkerExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("QrCodeScannerWorker")

        private val sharedDecodeExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("QrCodeScannerDecodeWorker")

        val requiredPermissions: Array<String> = arrayOf(Manifest.permission.CAMERA)

        fun hasPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

        fun hasCameraHardware(context: Context): Boolean {
            val pm = context.packageManager ?: return false
            return pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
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

        internal fun selectPreferredAfMode(afModes: IntArray?): Int? =
            when {
                afModes == null -> null
                afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                afModes.contains(CaptureRequest.CONTROL_AF_MODE_AUTO) ->
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> null
            }

        /**
         * Copies the Y luminance plane from a `YUV_420_888` [Image] into a tightly packed
         * `width * height` byte array suitable for [PlanarYUVLuminanceSource].
         */
        internal fun extractLuminancePlane(
            image: Image,
            reuseBuffer: ByteArray? = null,
        ): ByteArray? {
            val width = image.width
            val height = image.height
            val planes = image.planes
            if (width <= 0 || height <= 0 || planes.isEmpty()) return null
            val yPlane = planes[0]
            val buffer = yPlane.buffer.duplicate()
            buffer.rewind()
            val requiredSize = width * height
            val out = if (reuseBuffer != null && reuseBuffer.size == requiredSize) reuseBuffer else ByteArray(requiredSize)
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride
            if (pixelStride == 1 && rowStride == width) {
                if (buffer.remaining() < requiredSize) return null
                buffer.get(out, 0, requiredSize)
                return out
            }
            if (rowStride <= 0 || pixelStride <= 0) return null
            return copyStridedLuminance(buffer, out, width, height, rowStride, pixelStride)
        }

        private fun copyStridedLuminance(
            buffer: java.nio.ByteBuffer,
            out: ByteArray,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
        ): ByteArray? {
            for (row in 0 until height) {
                val rowStart = row * rowStride
                val rowEnd = rowStart + (width - 1) * pixelStride
                if (rowEnd >= buffer.limit()) return null
                if (pixelStride == 1) {
                    buffer.position(rowStart)
                    buffer.get(out, row * width, width)
                } else {
                    for (col in 0 until width) {
                        out[row * width + col] = buffer.get(rowStart + col * pixelStride)
                    }
                }
            }
            return out
        }

        /**
         * Decodes a QR code from an NV21 or Y luminance camera preview frame using ZXing [QRCodeReader].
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
