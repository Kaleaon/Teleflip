package com.teleflip.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.storage.StorageManager
import java.io.File
import java.io.IOException

enum class VoiceRecorderError {
    PERMISSION_DENIED,
    HARDWARE_UNAVAILABLE,
    ENCODER_FAILURE,
    STORAGE_ERROR,
    RUNTIME_ERROR,
    UNKNOWN,
}

data class VoiceRecording(
    val file: File,
    val durationSeconds: Int,
)

class VoiceRecorder(private val context: Context) {
    private val tag = "VoiceRecorder"
    private val stateLock = Any()
    internal var recorder: MediaRecorder? = null
    internal var currentFile: File? = null
    private var startTimeMillis: Long = 0
    private var accumulatedDurationMillis: Long = 0
    internal var isRecording = false
    internal var isPaused = false
    private var recordingSessionId: Long = 0

    internal var mediaRecorderFactory: () -> MediaRecorder = { createMediaRecorder() }
    internal var outputDirProvider: () -> File = { StorageManager.getCacheSubdirectory(context, "voice_recordings") }
    internal var clockMillis: () -> Long = { System.currentTimeMillis() }

    private val handler = Handler(Looper.getMainLooper())
    private var onTickListener: ((Int) -> Unit)? = null
    private var onErrorListener: ((VoiceRecorderError, String) -> Unit)? = null

    private fun currentElapsedMillisLocked(): Long {
        val activeSegment =
            if (isRecording && !isPaused && startTimeMillis > 0L) {
                (clockMillis() - startTimeMillis).coerceAtLeast(0L)
            } else {
                0L
            }
        return accumulatedDurationMillis + activeSegment
    }

    private val tickerRunnable =
        object : Runnable {
            override fun run() {
                val elapsed: Int
                val listener: ((Int) -> Unit)?
                synchronized(stateLock) {
                    if (!isRecording || isPaused) return
                    elapsed = (currentElapsedMillisLocked() / 1000L).toInt()
                    listener = onTickListener
                }
                listener?.invoke(elapsed)
                handler.postDelayed(this, 500)
            }
        }

    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    internal fun classifyException(e: Exception): VoiceRecorderError =
        when (e) {
            is SecurityException -> VoiceRecorderError.PERMISSION_DENIED
            is IOException -> VoiceRecorderError.STORAGE_ERROR
            is IllegalArgumentException -> VoiceRecorderError.ENCODER_FAILURE
            is IllegalStateException -> VoiceRecorderError.HARDWARE_UNAVAILABLE
            is RuntimeException -> VoiceRecorderError.RUNTIME_ERROR
            else -> VoiceRecorderError.UNKNOWN
        }

    private fun dispatchError(
        callback: ((VoiceRecorderError, String) -> Unit)?,
        error: VoiceRecorderError,
        message: String,
    ) {
        if (callback == null) return
        val mainLooper =
            try {
                Looper.getMainLooper()
            } catch (_: Throwable) {
                null
            }
        if (mainLooper != null && Looper.myLooper() != mainLooper) {
            handler.post { callback.invoke(error, message) }
        } else {
            callback.invoke(error, message)
        }
    }

    private fun handleRuntimeFailure(
        sessionId: Long,
        error: VoiceRecorderError,
        message: String,
    ) {
        val callback: ((VoiceRecorderError, String) -> Unit)?
        synchronized(stateLock) {
            if (!isRecording || sessionId != recordingSessionId) return
            callback = onErrorListener
        }
        cancelRecording()
        dispatchError(callback, error, message)
    }

    fun startRecording(onTick: (Int) -> Unit): Boolean = startRecording(onTick, null)

    fun startRecording(
        onTick: (Int) -> Unit,
        onError: ((VoiceRecorderError, String) -> Unit)?,
    ): Boolean {
        val sessionId: Long
        synchronized(stateLock) {
            if (isRecording) return false
            sessionId = ++recordingSessionId
        }

        try {
            val audioDir = outputDirProvider()

            val file = File(audioDir, "voice_${System.currentTimeMillis()}.m4a")
            currentFile = file

            val mediaRecorder = mediaRecorderFactory()
            recorder = mediaRecorder
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(32000)
                setAudioSamplingRate(44100)
                setOutputFile(file.absolutePath)
                setOnErrorListener { _, what, extra ->
                    Log.e(tag, "MediaRecorder runtime error: what=$what, extra=$extra")
                    val error =
                        if (what == MediaRecorder.MEDIA_ERROR_SERVER_DIED) {
                            VoiceRecorderError.HARDWARE_UNAVAILABLE
                        } else {
                            VoiceRecorderError.RUNTIME_ERROR
                        }
                    handleRuntimeFailure(sessionId, error, "MediaRecorder error (what=$what, extra=$extra)")
                }
                setOnInfoListener { _, what, extra ->
                    when (what) {
                        MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED -> {
                            Log.e(tag, "MediaRecorder max file size reached: extra=$extra")
                            handleRuntimeFailure(
                                sessionId,
                                VoiceRecorderError.STORAGE_ERROR,
                                "Maximum recording file size reached",
                            )
                        }
                        MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED -> {
                            Log.e(tag, "MediaRecorder max duration reached: extra=$extra")
                            handleRuntimeFailure(
                                sessionId,
                                VoiceRecorderError.RUNTIME_ERROR,
                                "Maximum recording duration reached",
                            )
                        }
                        else -> {
                            Log.w(tag, "MediaRecorder info: what=$what, extra=$extra")
                        }
                    }
                }
                prepare()
                start()
            }

            synchronized(stateLock) {
                isRecording = true
                isPaused = false
                accumulatedDurationMillis = 0L
                startTimeMillis = clockMillis()
                onTickListener = onTick
                onErrorListener = onError
            }
            handler.post(tickerRunnable)
            return true
        } catch (e: Exception) {
            Log.e(tag, "Failed to start recording: ${e.message}")
            val error = classifyException(e)
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            dispatchError(onError, error, detail)
            cancelRecording()
            return false
        }
    }

    fun pauseRecording(): Boolean {
        val rec: MediaRecorder?
        val sessionId: Long
        synchronized(stateLock) {
            if (!isRecording || isPaused) return false
            rec = recorder
            sessionId = recordingSessionId
        }
        if (rec == null) return false
        return try {
            rec.pause()
            synchronized(stateLock) {
                if (!isRecording || sessionId != recordingSessionId) return false
                accumulatedDurationMillis = currentElapsedMillisLocked()
                isPaused = true
            }
            handler.removeCallbacks(tickerRunnable)
            true
        } catch (e: RuntimeException) {
            Log.e(tag, "Failed to pause recording: ${e.message}")
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            handleRuntimeFailure(sessionId, classifyException(e), detail)
            false
        }
    }

    fun resumeRecording(): Boolean {
        val rec: MediaRecorder?
        val sessionId: Long
        synchronized(stateLock) {
            if (!isRecording || !isPaused) return false
            rec = recorder
            sessionId = recordingSessionId
        }
        if (rec == null) return false
        return try {
            rec.resume()
            synchronized(stateLock) {
                if (!isRecording || sessionId != recordingSessionId) return false
                startTimeMillis = clockMillis()
                isPaused = false
            }
            handler.removeCallbacks(tickerRunnable)
            handler.post(tickerRunnable)
            true
        } catch (e: RuntimeException) {
            Log.e(tag, "Failed to resume recording: ${e.message}")
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            handleRuntimeFailure(sessionId, classifyException(e), detail)
            false
        }
    }

    fun stopRecording(): VoiceRecording? {
        val rec: MediaRecorder?
        val durationSec: Int
        val file: File?
        synchronized(stateLock) {
            if (!isRecording) return null
            durationSec = Math.max(1, (currentElapsedMillisLocked() / 1000L).toInt())
            isRecording = false
            isPaused = false
            accumulatedDurationMillis = 0L
            startTimeMillis = 0L
            recordingSessionId++
            onTickListener = null
            onErrorListener = null
            rec = recorder
            recorder = null
            file = currentFile
        }
        handler.removeCallbacks(tickerRunnable)

        if (rec != null) {
            try {
                rec.setOnErrorListener(null)
                rec.setOnInfoListener(null)
                rec.stop()
            } catch (e: Exception) {
                Log.e(tag, "Error stopping recorder: ${e.message}")
            } finally {
                try {
                    rec.release()
                } catch (e: Exception) {
                    Log.e(tag, "Error releasing recorder: ${e.message}")
                }
            }
        }

        return if (file != null && file.exists() && file.length() > 0) {
            VoiceRecording(file, durationSec)
        } else {
            null
        }
    }

    fun cancelRecording() {
        val rec: MediaRecorder?
        val file: File?
        synchronized(stateLock) {
            isRecording = false
            isPaused = false
            accumulatedDurationMillis = 0L
            startTimeMillis = 0L
            recordingSessionId++
            onTickListener = null
            onErrorListener = null
            rec = recorder
            recorder = null
            file = currentFile
            currentFile = null
        }
        handler.removeCallbacks(tickerRunnable)

        if (rec != null) {
            try {
                rec.setOnErrorListener(null)
                rec.setOnInfoListener(null)
                rec.stop()
            } catch (_: Exception) {
                // ignore on cancel
            } finally {
                try {
                    rec.release()
                } catch (_: Exception) {
                    // ignore on cancel
                }
            }
        }
        file?.delete()
    }

    fun isRecording(): Boolean = isRecording

    fun isPaused(): Boolean = isPaused
}
