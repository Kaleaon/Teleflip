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
import java.io.File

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
 * Needs CAMERA + RECORD_AUDIO at runtime; the dialog (step 3)
 * requests [requiredPermissions] before calling [startRecording].
 */
@Suppress("DEPRECATION")
class VideoNoteRecorder(private val context: Context) {
    internal var camera: Camera? = null
    internal var recorder: MediaRecorder? = null
    internal var currentFile: File? = null
    private var length: Int = 0
    private var orientationHint: Int = 0
    private var startTimeMillis: Long = 0
    private var recording = false
    private var onTick: ((Long) -> Unit)? = null
    private var onAutoStop: ((VideoNoteRecording?) -> Unit)? = null

    internal var cameraCountProvider: () -> Int = { Camera.getNumberOfCameras() }
    internal var cameraInfoProvider: (Int, Camera.CameraInfo) -> Unit = { id, info -> Camera.getCameraInfo(id, info) }
    internal var cameraOpener: (Int) -> Camera = { id -> Camera.open(id) }
    internal var mediaRecorderFactory: () -> MediaRecorder = { createMediaRecorder() }
    internal var outputDirProvider: () -> File = { StorageManager.getCacheSubdirectory(context, "video_notes") }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker =
        object : Runnable {
            override fun run() {
                if (!recording) return
                val elapsed = System.currentTimeMillis() - startTimeMillis
                onTick?.invoke(elapsed)
                if (VideoNoteSpec.shouldAutoStop(elapsed)) {
                    onAutoStop?.invoke(stopRecording())
                } else {
                    handler.postDelayed(this, TICK_MS)
                }
            }
        }

    fun isRecording(): Boolean = recording

    /**
     * Start recording into a cache file, previewing on [preview].
     * Returns false (nothing left running, no file kept) when the
     * camera is missing/busy or offers no usable square size.
     */
    fun startRecording(
        preview: Surface,
        onTick: (Long) -> Unit,
        onAutoStop: (VideoNoteRecording?) -> Unit,
    ): Boolean {
        if (recording) return false
        val opened = openCamera() ?: return false
        camera = opened
        return try {
            val side = chooseLength(opened)
            if (side == null) {
                Log.w(TAG, "camera offers no usable square video size")
                cancelRecording()
                false
            } else {
                beginRecording(opened, side, preview)
                this.onTick = onTick
                this.onAutoStop = onAutoStop
                handler.post(ticker)
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start video note: ${e.message}")
            cancelRecording()
            false
        }
    }

    /** Stop and return the note, or null if nothing sendable was kept. */
    fun stopRecording(): VideoNoteRecording? {
        if (!recording) return null
        val duration = VideoNoteSpec.clampDurationSeconds(System.currentTimeMillis() - startTimeMillis)
        val file = currentFile
        releaseAll(stopRecorder = true)
        val sendable = file != null && VideoNoteSpec.isSendable(duration, file.length())
        if (!sendable) file?.delete()
        return if (sendable && file != null) VideoNoteRecording(file, duration, length) else null
    }

    /** Abandon the recording: stop everything, delete the file. */
    fun cancelRecording() {
        val file = currentFile
        releaseAll(stopRecorder = recording)
        file?.delete()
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
        val sizes = cam.parameters.supportedVideoSizes ?: cam.parameters.supportedPreviewSizes
        return VideoNoteSpec.chooseSquareLength(sizes.map { it.width to it.height })
    }

    private fun beginRecording(
        cam: Camera,
        side: Int,
        preview: Surface,
    ) {
        val dir = outputDirProvider()
        val file = File(dir, "videonote_${System.currentTimeMillis()}.mp4")
        currentFile = file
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
        startTimeMillis = System.currentTimeMillis()
    }

    private fun releaseAll(stopRecorder: Boolean) {
        recording = false
        handler.removeCallbacks(ticker)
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
        currentFile = null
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

        /** Runtime permissions the record dialog must hold first. */
        val requiredPermissions: Array<String> =
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

        fun hasPermissions(context: Context): Boolean =
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
    }
}
