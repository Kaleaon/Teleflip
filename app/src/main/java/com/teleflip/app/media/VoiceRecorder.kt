package com.teleflip.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VoiceRecordingCachePruner
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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

    @Volatile internal var recorder: MediaRecorder? = null

    @Volatile internal var currentFile: File? = null

    private var startTimeMillis: Long = 0
    private var accumulatedDurationMillis: Long = 0

    @Volatile internal var isRecording = false

    @Volatile internal var isPaused = false

    private var starting = false
    private var recordingSessionId: Long = 0

    internal var mediaRecorderFactory: () -> MediaRecorder = { createMediaRecorder() }
    internal var outputDirProvider: () -> File = {
        StorageManager.getCacheSubdirectory(context, VoiceRecordingCachePruner.SUBDIR_NAME)
    }
    internal var clockMillis: () -> Long = { System.currentTimeMillis() }
    internal var workerExecutor: ExecutorService = sharedWorkerExecutor

    private val handler = Handler(Looper.getMainLooper())
    internal var mainPoster: (() -> Unit) -> Unit = { action -> handler.post(action) }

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
                handler.postDelayed(this, TICK_MS)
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

    private fun postToMain(action: () -> Unit) {
        mainPoster(action)
    }

    private fun handleRuntimeFailure(
        sessionId: Long,
        error: VoiceRecorderError,
        message: String,
    ) {
        val callback: ((VoiceRecorderError, String) -> Unit)?
        val rec: MediaRecorder?
        val file: File?
        val wasRecording: Boolean
        synchronized(stateLock) {
            if (!isRecording || sessionId != recordingSessionId) return
            callback = onErrorListener
            wasRecording = isRecording
            isRecording = false
            isPaused = false
            starting = false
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
        workerExecutor.execute {
            releaseRecorderOnWorker(rec, file, shouldStop = wasRecording, deleteFile = true)
        }
        if (callback != null) {
            postToMain { callback.invoke(error, message) }
        }
    }

    fun startRecording(
        onTick: (Int) -> Unit,
        onError: ((VoiceRecorderError, String) -> Unit)? = null,
        onStarted: (Boolean) -> Unit = {},
    ) {
        val sessionId: Long? =
            synchronized(stateLock) {
                if (isRecording || starting) {
                    null
                } else {
                    starting = true
                    ++recordingSessionId
                }
            }
        if (sessionId == null) {
            postToMain { onStarted(false) }
            return
        }
        workerExecutor.execute {
            val started = startRecordingOnWorker(sessionId, onTick, onError)
            postToMain { onStarted(started) }
        }
    }

    private fun startRecordingOnWorker(
        sessionId: Long,
        onTick: (Int) -> Unit,
        onError: ((VoiceRecorderError, String) -> Unit)?,
    ): Boolean {
        val stillValid = synchronized(stateLock) { sessionId == recordingSessionId }
        if (!stillValid) return false

        var createdFile: File? = null
        var createdRecorder: MediaRecorder? = null
        return try {
            val audioDir = outputDirProvider()
            val file = File(audioDir, "voice_${clockMillis()}.m4a")
            createdFile = file
            VoiceRecordingCachePruner.markActive(file)

            val mediaRecorder = mediaRecorderFactory()
            createdRecorder = mediaRecorder
            configureAndStartMediaRecorder(mediaRecorder, file, sessionId)

            val committed =
                synchronized(stateLock) {
                    if (sessionId != recordingSessionId) {
                        false
                    } else {
                        currentFile = file
                        recorder = mediaRecorder
                        isRecording = true
                        isPaused = false
                        starting = false
                        accumulatedDurationMillis = 0L
                        startTimeMillis = clockMillis()
                        onTickListener = onTick
                        onErrorListener = onError
                        true
                    }
                }
            if (!committed) {
                releaseRecorderOnWorker(mediaRecorder, file, shouldStop = true, deleteFile = true)
                false
            } else {
                postToMain { handler.post(tickerRunnable) }
                true
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to start recording: ${e.message}")
            val shouldReportError =
                synchronized(stateLock) {
                    val activeSession = sessionId == recordingSessionId
                    if (activeSession) {
                        starting = false
                        isRecording = false
                        isPaused = false
                        recordingSessionId++
                        onTickListener = null
                        onErrorListener = null
                    }
                    activeSession
                }
            releaseRecorderOnWorker(createdRecorder, createdFile, shouldStop = false, deleteFile = true)
            if (shouldReportError && onError != null) {
                val error = classifyException(e)
                val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                postToMain { onError.invoke(error, detail) }
            }
            false
        }
    }

    private fun configureAndStartMediaRecorder(
        mediaRecorder: MediaRecorder,
        file: File,
        sessionId: Long,
    ) {
        mediaRecorder.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(AUDIO_BIT_RATE)
            setAudioSamplingRate(AUDIO_SAMPLE_RATE)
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
                handleMediaRecorderInfo(sessionId, what, extra)
            }
            prepare()
            start()
        }
    }

    private fun handleMediaRecorderInfo(
        sessionId: Long,
        what: Int,
        extra: Int,
    ) {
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

    fun pauseRecording(onResult: (Boolean) -> Unit = {}) {
        workerExecutor.execute {
            val paused = pauseRecordingOnWorker()
            postToMain { onResult(paused) }
        }
    }

    private fun pauseRecordingOnWorker(): Boolean {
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
            handleRuntimeFailureOnWorker(sessionId, classifyException(e), detail)
            false
        }
    }

    fun resumeRecording(onResult: (Boolean) -> Unit = {}) {
        workerExecutor.execute {
            val resumed = resumeRecordingOnWorker()
            postToMain { onResult(resumed) }
        }
    }

    private fun resumeRecordingOnWorker(): Boolean {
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
            postToMain {
                handler.removeCallbacks(tickerRunnable)
                handler.post(tickerRunnable)
            }
            true
        } catch (e: RuntimeException) {
            Log.e(tag, "Failed to resume recording: ${e.message}")
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            handleRuntimeFailureOnWorker(sessionId, classifyException(e), detail)
            false
        }
    }

    private fun handleRuntimeFailureOnWorker(
        sessionId: Long,
        error: VoiceRecorderError,
        message: String,
    ) {
        val callback: ((VoiceRecorderError, String) -> Unit)?
        val rec: MediaRecorder?
        val file: File?
        val wasRecording: Boolean
        synchronized(stateLock) {
            if (!isRecording || sessionId != recordingSessionId) return
            callback = onErrorListener
            wasRecording = isRecording
            isRecording = false
            isPaused = false
            starting = false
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
        releaseRecorderOnWorker(rec, file, shouldStop = wasRecording, deleteFile = true)
        if (callback != null) {
            postToMain { callback.invoke(error, message) }
        }
    }

    fun stopRecording(onResult: (VoiceRecording?) -> Unit) {
        handler.removeCallbacks(tickerRunnable)
        workerExecutor.execute {
            val result = stopRecordingOnWorker()
            postToMain { onResult(result) }
        }
    }

    private fun stopRecordingOnWorker(): VoiceRecording? {
        val rec: MediaRecorder?
        val durationSec: Int
        val file: File?
        synchronized(stateLock) {
            if (!isRecording) return null
            durationSec = maxOf(1, (currentElapsedMillisLocked() / 1000L).toInt())
            isRecording = false
            isPaused = false
            starting = false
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
        releaseRecorderOnWorker(rec, file, shouldStop = true, deleteFile = false)

        return if (file != null && file.exists() && file.length() > 0L) {
            VoiceRecording(file, durationSec)
        } else {
            file?.delete()
            null
        }
    }

    fun cancelRecording() {
        cancelRecording(onComplete = null)
    }

    fun cancelRecording(onComplete: (() -> Unit)?) {
        val rec: MediaRecorder?
        val file: File?
        val wasRecording: Boolean
        synchronized(stateLock) {
            wasRecording = isRecording
            isRecording = false
            isPaused = false
            starting = false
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
        workerExecutor.execute {
            releaseRecorderOnWorker(rec, file, shouldStop = wasRecording, deleteFile = true)
            if (onComplete != null) {
                postToMain { onComplete() }
            }
        }
    }

    private fun releaseRecorderOnWorker(
        rec: MediaRecorder?,
        file: File?,
        shouldStop: Boolean,
        deleteFile: Boolean,
    ) {
        if (rec != null) {
            try {
                rec.setOnErrorListener(null)
                rec.setOnInfoListener(null)
                if (shouldStop) {
                    rec.stop()
                }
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
        if (file != null) {
            VoiceRecordingCachePruner.unmarkActive(file)
            if (deleteFile) {
                file.delete()
            }
        }
    }

    fun isRecording(): Boolean = isRecording

    fun isPaused(): Boolean = isPaused

    fun isStarting(): Boolean = synchronized(stateLock) { starting }

    companion object {
        private const val TICK_MS = 500L
        private const val AUDIO_BIT_RATE = 32000
        private const val AUDIO_SAMPLE_RATE = 44100

        private val sharedWorkerExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "VoiceRecorderWorker").apply {
                    isDaemon = true
                }
            }
    }
}
