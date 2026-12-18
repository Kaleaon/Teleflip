// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Camera
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VideoNoteCachePruner
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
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
 * Legacy Camera API on purpose: Joe's phone is Android 8.1 Go, the
 * preview surface comes from the step 3 D-pad dialog, and the old
 * API records square MPEG-4/H.264 + AAC through MediaRecorder with
 * far less machinery than Camera2. Front camera preferred (video
 * notes are selfies), back camera as fallback. The square side is
 * [VideoNoteSpec.chooseSquareLength] over the camera's supported
 * video sizes — no usable square means a plain failure, never a
 * guessed size. Recording auto-stops at the one-minute cap;
 * cancel deletes the file.
 *
 * All Camera HAL, MediaRecorder, and File I/O operations execute on
 * a dedicated single-threaded background worker; callbacks are posted
 * to the main looper so D-pad input stays responsive.
 *
 * Needs CAMERA + RECORD_AUDIO at runtime; the dialog (step 3)
 * requests [requiredPermissions] before calling [startRecording].
 */
@Suppress("DEPRECATION")
class VideoNoteRecorder(private val context: Context) {
    @Volatile internal var camera: Camera? = null

    @Volatile internal var recorder: MediaRecorder? = null

    @Volatile internal var currentFile: File? = null

    private var length: Int = 0
    private var orientationHint: Int = 0

    @Volatile private var startTimeMillis: Long = 0

    @Volatile private var recording = false

    @Volatile private var onTick: ((Long) -> Unit)? = null

    @Volatile private var onAutoStop: ((VideoNoteRecording?) -> Unit)? = null

    private val sessionId = AtomicInteger(0)
    private val autoStopDispatched = AtomicBoolean(false)

    internal var cameraCountProvider: () -> Int = { Camera.getNumberOfCameras() }
    internal var cameraInfoProvider: (Int, Camera.CameraInfo) -> Unit = { id, info -> Camera.getCameraInfo(id, info) }
    internal var cameraOpener: (Int) -> Camera = { id -> Camera.open(id) }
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
     * All Camera HAL, MediaRecorder, and File I/O run on [workerExecutor];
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
        var started = false
        if (!recording && sessionId.get() == mySession) {
            val opened = openCamera()
            if (opened != null) {
                camera = opened
                started = configureAndBeginOnWorker(mySession, opened, preview, onTick, onAutoStop)
            }
        }
        return started
    }

    private fun configureAndBeginOnWorker(
        mySession: Int,
        opened: Camera,
        preview: Surface,
        onTick: (Long) -> Unit,
        onAutoStop: (VideoNoteRecording?) -> Unit,
    ): Boolean {
        return try {
            val side = if (sessionId.get() == mySession) chooseLength(opened) else null
            if (side == null) {
                if (sessionId.get() == mySession) {
                    Log.w(TAG, "camera offers no usable square video size")
                }
                cancelRecordingOnWorker()
                false
            } else {
                beginRecording(opened, side, preview)
                if (sessionId.get() != mySession) {
                    cancelRecordingOnWorker()
                    false
                } else {
                    this.onTick = onTick
                    this.onAutoStop = onAutoStop
                    postToMain { mainHandler.post(ticker) }
                    true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start video note: ${e.message}")
            cancelRecordingOnWorker()
            false
        }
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

    private fun openCamera(): Camera? {
        val id = preferredCameraId()
        if (id < 0) return null
        var cam: Camera? = null
        return try {
            cam = cameraOpener(id)
            val info = Camera.CameraInfo()
            cameraInfoProvider(id, info)
            cam.setDisplayOrientation(info.orientation)
            orientationHint = info.orientation
            cam
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera: ${e.message}")
            runCatching { cam?.release() }
            null
        }
    }

    private fun preferredCameraId(): Int {
        var back = -1
        val info = Camera.CameraInfo()
        for (id in 0 until cameraCountProvider()) {
            cameraInfoProvider(id, info)
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return id
            if (back < 0) back = id
        }
        return back
    }

    private fun chooseLength(cam: Camera): Int? {
        val params = cam.parameters
        val sizes = params.supportedVideoSizes ?: params.supportedPreviewSizes
        return VideoNoteSpec.chooseSquareLength(sizes.map { it.width to it.height })
    }

    private fun beginRecording(
        cam: Camera,
        side: Int,
        preview: Surface,
    ) {
        val dir = outputDirProvider()
        val file = File(dir, "videonote_${timeProvider()}.mp4")
        currentFile = file
        VideoNoteCachePruner.markActive(file)
        cam.unlock()
        val mediaRecorder = mediaRecorderFactory()
        recorder = mediaRecorder
        mediaRecorder.apply {
            setCamera(cam)
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setVideoSource(MediaRecorder.VideoSource.CAMERA)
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
            setPreviewDisplay(preview)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        length = side
        recording = true
        startTimeMillis = timeProvider()
    }

    private fun releaseAll(stopRecorder: Boolean) {
        recording = false
        mainHandler.removeCallbacks(ticker)
        onTick = null
        onAutoStop = null
        val rec = recorder
        recorder = null
        if (rec != null) {
            if (stopRecorder) runCatching { rec.stop() }
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        val cam = camera
        camera = null
        if (cam != null) {
            runCatching { cam.lock() }
            runCatching { cam.release() }
        }
        val file = currentFile
        currentFile = null
        if (file != null) {
            VideoNoteCachePruner.unmarkActive(file)
        }
    }

    private fun createMediaRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }

    companion object {
        private const val TAG = "VideoNoteRecorder"
        private const val TICK_MS = 250L
        private const val AUDIO_BIT_RATE = 32000
        private const val AUDIO_SAMPLE_RATE = 44100

        private val sharedWorkerExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "VideoNoteRecorderWorker").apply {
                    isDaemon = true
                }
            }

        /** Runtime permissions the record dialog must hold first. */
        val requiredPermissions: Array<String> =
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

        fun hasPermissions(context: Context): Boolean =
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
    }
}
