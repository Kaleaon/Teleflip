// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import com.teleflip.app.IdleTimeoutExecutors
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VideoNoteCachePruner
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** A finished round video note, ready for `sendVideoNote`. */
data class VideoNoteRecording(
    val file: File,
    val durationSeconds: Int,
    val length: Int,
)

/**
 * Round video notes camera recorder (parity queue A3, step 2).
 *
 * Uses the platform `android.hardware.camera2` API (`minSdk 26`) with
 * `MediaRecorder.VideoSource.SURFACE` to record square MPEG-4/H.264 + AAC
 * clips while previewing on the D-pad dialog's [Surface]. Front camera
 * preferred (video notes are selfies), back camera as fallback. The square
 * side is [VideoNoteSpec.chooseSquareLength] over the camera's supported
 * `MediaRecorder` output sizes — no usable square means a plain failure,
 * never a guessed size. Recording auto-stops at the one-minute cap; cancel
 * deletes the file.
 *
 * All Camera2 HAL, MediaRecorder, and File I/O operations execute on
 * a dedicated single-threaded background worker; callbacks are posted
 * to the main looper so D-pad input stays responsive.
 *
 * Needs CAMERA + RECORD_AUDIO at runtime; the dialog (step 3)
 * requests [requiredPermissions] before calling [startRecording].
 */
class VideoNoteRecorder(private val context: Context) {
    @Volatile internal var cameraDevice: CameraDevice? = null

    @Volatile internal var captureSession: CameraCaptureSession? = null

    @Volatile internal var recorder: MediaRecorder? = null

    @Volatile internal var recorderSurface: Surface? = null

    @Volatile internal var currentFile: File? = null

    @Volatile internal var cameraThread: HandlerThread? = null

    private var cameraHandler: Handler? = null

    private var length: Int = 0
    private var orientationHint: Int = 0

    @Volatile private var startTimeMillis: Long = 0

    @Volatile private var recording = false

    @Volatile private var onTick: ((Long) -> Unit)? = null

    @Volatile private var onAutoStop: ((VideoNoteRecording?) -> Unit)? = null

    private val sessionId = AtomicInteger(0)
    private val autoStopDispatched = AtomicBoolean(false)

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
        Camera2LifecycleHelper.createCaptureSessionCompat(device, surfaces, callback, handler)
    }
    internal val cameraLifecycleHelper = Camera2LifecycleHelper(CAMERA_CALLBACK_TIMEOUT_MS)
    internal var recordRequestStarter: (
        CameraDevice,
        CameraCaptureSession,
        List<Surface>,
        Handler,
    ) -> Unit = { device, session, targets, handler ->
        val requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        targets.forEach { requestBuilder.addTarget(it) }
        session.setRepeatingRequest(requestBuilder.build(), null, handler)
    }
    internal var cameraHandlerProvider: () -> Handler = { ensureCameraHandlerOnWorker() }
    internal var mediaRecorderFactory: () -> MediaRecorder = { createMediaRecorder() }
    internal var outputDirProvider: () -> File = { StorageManager.getCacheSubdirectory(context, VideoNoteCachePruner.SUBDIR_NAME) }
    internal var workerExecutor: ExecutorService = sharedWorkerExecutor
    internal var timeProvider: () -> Long = System::currentTimeMillis

    private val mainHandler = Handler(Looper.getMainLooper())
    internal var mainPoster: (() -> Unit) -> Unit = { action -> mainHandler.post(action) }

    private val ticker =
        object : Runnable {
            override fun run() {
                if (!recording) return
                val elapsed = timeProvider() - startTimeMillis
                onTick?.invoke(elapsed)
                if (VideoNoteSpec.shouldAutoStop(elapsed)) {
                    if (autoStopDispatched.compareAndSet(false, true)) {
                        val autoStopCallback = onAutoStop
                        stopRecording { result -> autoStopCallback?.invoke(result) }
                    }
                } else {
                    mainHandler.postDelayed(this, TICK_MS)
                }
            }
        }

    fun isRecording(): Boolean = recording

    /**
     * Asynchronously start recording into a cache file, previewing on [preview].
     * All Camera2 HAL, MediaRecorder, and File I/O run on [workerExecutor];
     * [onStarted], [onTick], and [onAutoStop] are delivered on the main looper.
     */
    fun startRecording(
        preview: Surface,
        onTick: (Long) -> Unit,
        onAutoStop: (VideoNoteRecording?) -> Unit,
        onStarted: (Boolean) -> Unit = {},
    ) {
        if (recording) {
            postToMain { onStarted(false) }
            return
        }
        val mySession = sessionId.incrementAndGet()
        autoStopDispatched.set(false)
        workerExecutor.execute {
            val started = startRecordingOnWorker(mySession, preview, onTick, onAutoStop)
            postToMain { onStarted(started) }
        }
    }

    /** Asynchronously stop recording on the worker thread and deliver the note on the main looper. */
    fun stopRecording(onResult: (VideoNoteRecording?) -> Unit) {
        mainHandler.removeCallbacks(ticker)
        workerExecutor.execute {
            val result = stopRecordingOnWorker()
            postToMain { onResult(result) }
        }
    }

    /** Asynchronously abandon any pending or active recording and delete the partial file. */
    fun cancelRecording() {
        cancelRecording(onComplete = null)
    }

    /** Asynchronously abandon any pending or active recording and notify [onComplete] on the main looper. */
    fun cancelRecording(onComplete: (() -> Unit)?) {
        sessionId.incrementAndGet()
        mainHandler.removeCallbacks(ticker)
        workerExecutor.execute {
            cancelRecordingOnWorker()
            if (onComplete != null) {
                postToMain { onComplete() }
            }
        }
    }

    private fun startRecordingOnWorker(
        mySession: Int,
        preview: Surface,
        onTick: (Long) -> Unit,
        onAutoStop: (VideoNoteRecording?) -> Unit,
    ): Boolean {
        if (recording || sessionId.get() != mySession) return false
        val cameraId = preferredCameraId() ?: return false
        val characteristics =
            try {
                cameraCharacteristicsProvider(cameraId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read camera characteristics: ${e.message}")
                return false
            }
        val side = chooseLength(characteristics)
        if (side == null) {
            Log.w(TAG, "camera offers no usable square video size")
            return false
        }
        orientationHint = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val handler = cameraHandlerProvider()
        val opened = openCamera(cameraId, mySession, handler)
        if (opened == null || sessionId.get() != mySession) {
            runCatching { opened?.close() }
            releaseAll(stopRecorder = false)
            return false
        }
        cameraDevice = opened
        return configureAndBeginOnWorker(mySession, opened, side, preview, onTick, onAutoStop)
    }

    private fun configureAndBeginOnWorker(
        mySession: Int,
        opened: CameraDevice,
        side: Int,
        preview: Surface,
        onTick: (Long) -> Unit,
        onAutoStop: (VideoNoteRecording?) -> Unit,
    ): Boolean =
        try {
            val began = beginRecording(mySession, opened, side, preview)
            if (!began || sessionId.get() != mySession) {
                cancelRecordingOnWorker()
                false
            } else {
                this.onTick = onTick
                this.onAutoStop = onAutoStop
                postToMain { mainHandler.post(ticker) }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start video note: ${e.message}")
            cancelRecordingOnWorker()
            false
        }

    private fun stopRecordingOnWorker(): VideoNoteRecording? {
        if (!recording) return null
        val duration = VideoNoteSpec.clampDurationSeconds(timeProvider() - startTimeMillis)
        val file = currentFile
        releaseAll(stopRecorder = true)
        val sendable = file != null && file.exists() && VideoNoteSpec.isSendable(duration, file.length())
        if (!sendable) file?.delete()
        return if (sendable && file != null) VideoNoteRecording(file, duration, length) else null
    }

    private fun cancelRecordingOnWorker() {
        val file = currentFile
        releaseAll(stopRecorder = recording)
        file?.delete()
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

    private fun openCamera(
        cameraId: String,
        mySession: Int,
        handler: Handler,
    ): CameraDevice? =
        cameraLifecycleHelper.openCamera(
            cameraId = cameraId,
            isSessionValid = { sessionId.get() == mySession },
            onAbandon = { sessionId.compareAndSet(mySession, mySession + 1) },
            onActiveDeviceLost = { camera ->
                if (cameraDevice === camera) {
                    workerExecutor.execute { cancelRecordingOnWorker() }
                }
            },
            cameraOpener = cameraOpener,
            handler = handler,
            tag = TAG,
        )

    internal fun preferredCameraId(): String? {
        val ids = runCatching { cameraIdListProvider() }.getOrNull() ?: return null
        var fallback: String? = null
        for (id in ids) {
            val facing =
                runCatching { cameraCharacteristicsProvider(id)?.get(CameraCharacteristics.LENS_FACING) }.getOrNull()
            if (facing == CameraCharacteristics.LENS_FACING_FRONT) return id
            if (fallback == null) fallback = id
        }
        return fallback
    }

    private fun chooseLength(characteristics: CameraCharacteristics?): Int? {
        val streamMap = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val sizes = streamMap.getOutputSizes(MediaRecorder::class.java) ?: return null
        return VideoNoteSpec.chooseSquareLength(sizes.map { it.width to it.height })
    }

    private fun beginRecording(
        mySession: Int,
        device: CameraDevice,
        side: Int,
        preview: Surface,
    ): Boolean {
        val dir = outputDirProvider()
        val file = File(dir, "videonote_${timeProvider()}.mp4")
        currentFile = file
        VideoNoteCachePruner.markActive(file)
        val mediaRecorder = mediaRecorderFactory()
        recorder = mediaRecorder
        configureAndPrepareMediaRecorder(mediaRecorder, side, file)
        if (sessionId.get() != mySession) return false

        val recorderSurface = mediaRecorder.surface
        this.recorderSurface = recorderSurface
        val handler = cameraHandlerProvider()
        val session = createCaptureSessionSync(mySession, device, listOf(preview, recorderSurface), handler)
        if (session == null || sessionId.get() != mySession) {
            runCatching { session?.close() }
            return false
        }
        captureSession = session
        recordRequestStarter(device, session, listOf(preview, recorderSurface), handler)
        if (sessionId.get() != mySession) return false

        mediaRecorder.start()
        length = side
        recording = true
        startTimeMillis = timeProvider()
        return true
    }

    private fun configureAndPrepareMediaRecorder(
        mediaRecorder: MediaRecorder,
        side: Int,
        file: File,
    ) {
        mediaRecorder.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setVideoSize(side, side)
            setVideoEncodingBitRate(VideoNoteSpec.VIDEO_BIT_RATE)
            setVideoFrameRate(VideoNoteSpec.VIDEO_FRAME_RATE)
            setAudioEncodingBitRate(AUDIO_BIT_RATE)
            setAudioSamplingRate(AUDIO_SAMPLE_RATE)
            setMaxDuration(VideoNoteSpec.MAX_DURATION_SECONDS * 1000)
            setOrientationHint(orientationHint)
            setOutputFile(file.absolutePath)
            prepare()
        }
    }

    private fun createCaptureSessionSync(
        mySession: Int,
        device: CameraDevice,
        surfaces: List<Surface>,
        handler: Handler,
    ): CameraCaptureSession? =
        cameraLifecycleHelper.createCaptureSession(
            device = device,
            surfaces = surfaces,
            isSessionValid = { sessionId.get() == mySession },
            onAbandon = { sessionId.compareAndSet(mySession, mySession + 1) },
            sessionCreator = captureSessionCreator,
            handler = handler,
            tag = TAG,
        )

    private fun releaseAll(stopRecorder: Boolean) {
        recording = false
        mainHandler.removeCallbacks(ticker)
        onTick = null
        onAutoStop = null
        val session = captureSession
        captureSession = null
        if (session != null) {
            runCatching { session.stopRepeating() }
            runCatching { session.close() }
        }
        val rec = recorder
        recorder = null
        if (rec != null) {
            if (stopRecorder) runCatching { rec.stop() }
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        val device = cameraDevice
        cameraDevice = null
        if (device != null) {
            runCatching { device.close() }
        }
        val surface = recorderSurface
        recorderSurface = null
        if (surface != null) {
            runCatching { surface.release() }
        }
        val file = currentFile
        currentFile = null
        if (file != null) {
            VideoNoteCachePruner.unmarkActive(file)
        }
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
            HandlerThread("VideoNoteRecorderCamera").apply {
                isDaemon = true
                start()
            }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler
        return handler
    }

    private fun createMediaRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            createLegacyMediaRecorder()
        }

    @Suppress("DEPRECATION")
    private fun createLegacyMediaRecorder(): MediaRecorder = MediaRecorder()

    companion object {
        private const val TAG = "VideoNoteRecorder"
        private const val TICK_MS = 250L
        private const val CAMERA_CALLBACK_TIMEOUT_MS = 5_000L
        private const val AUDIO_BIT_RATE = 32000
        private const val AUDIO_SAMPLE_RATE = 44100

        private val sharedWorkerExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("VideoNoteRecorderWorker")

        /** Runtime permissions the record dialog must hold first. */
        val requiredPermissions: Array<String> =
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

        fun hasPermissions(context: Context): Boolean =
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
    }
}
