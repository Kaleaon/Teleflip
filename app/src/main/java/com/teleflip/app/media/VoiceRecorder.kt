package com.teleflip.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.IdleTimeoutExecutors
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VoiceRecordingCachePruner
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService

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
    val waveform: ByteArray = byteArrayOf(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoiceRecording) return false
        return file == other.file &&
            durationSeconds == other.durationSeconds &&
            waveform.contentEquals(other.waveform)
    }

    override fun hashCode(): Int {
        var result = file.hashCode()
        result = 31 * result + durationSeconds
        result = 31 * result + waveform.contentHashCode()
        return result
    }
}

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
    internal val amplitudeCollector = BoundedAmplitudeCollector()

    internal var mediaRecorderFactory: () -> MediaRecorder = { createMediaRecorder() }
    internal var outputDirProvider: () -> File = {
        StorageManager.getCacheSubdirectory(context, VoiceRecordingCachePruner.SUBDIR_NAME)
    }
    internal var clockMillis: () -> Long = { System.currentTimeMillis() }
    internal var workerExecutor: ExecutorService = sharedWorkerExecutor
    internal var amplitudePollIntervalMs: Long = AMPLITUDE_POLL_MS
    internal var maxAmplitudePollIntervalMs: Long = MAX_AMPLITUDE_POLL_MS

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

    private fun nextAmplitudePollDelayMsLocked(): Long {
        val baseInterval = amplitudePollIntervalMs.coerceAtLeast(1L)
        val pollWeight = amplitudeCollector.pollStride(baseInterval, maxAmplitudePollIntervalMs)
        return baseInterval * pollWeight
    }

    private val amplitudePollRunnable =
        object : Runnable {
            override fun run() {
                val sessionId: Long
                val pollWeight: Int
                val nextDelayMs: Long
                synchronized(stateLock) {
                    if (!isRecording || isPaused) return
                    sessionId = recordingSessionId
                    val baseInterval = amplitudePollIntervalMs.coerceAtLeast(1L)
                    pollWeight = amplitudeCollector.pollStride(baseInterval, maxAmplitudePollIntervalMs)
                    nextDelayMs = baseInterval * pollWeight
                }
                workerExecutor.execute {
                    sampleAmplitudeOnWorker(sessionId, pollWeight)
                }
                handler.postDelayed(this, nextDelayMs)
            }
        }

    private fun readAmplitudeSafely(rec: MediaRecorder): Int? =
        try {
            rec.maxAmplitude.coerceAtLeast(0)
        } catch (e: RuntimeException) {
            Log.w(tag, "Failed to sample max amplitude: ${e.message}")
            null
        }

    private fun sampleAmplitudeOnWorker(
        sessionId: Long,
        pollWeight: Int,
    ) {
        val rec =
            synchronized(stateLock) {
                if (!isRecording || isPaused || sessionId != recordingSessionId) return
                recorder
            } ?: return
        val amplitude = readAmplitudeSafely(rec) ?: return
        synchronized(stateLock) {
            if (isRecording && !isPaused && sessionId == recordingSessionId) {
                amplitudeCollector.add(amplitude, pollWeight)
            }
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
            amplitudeCollector.reset()
        }
        handler.removeCallbacks(tickerRunnable)
        handler.removeCallbacks(amplitudePollRunnable)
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

            val initialPollDelayMs: Long
            val committed =
                synchronized(stateLock) {
                    if (sessionId != recordingSessionId) {
                        initialPollDelayMs = amplitudePollIntervalMs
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
                        amplitudeCollector.reset()
                        initialPollDelayMs = nextAmplitudePollDelayMsLocked()
                        true
                    }
                }
            if (!committed) {
                releaseRecorderOnWorker(mediaRecorder, file, shouldStop = true, deleteFile = true)
                false
            } else {
                postToMain {
                    handler.post(tickerRunnable)
                    handler.removeCallbacks(amplitudePollRunnable)
                    handler.postDelayed(amplitudePollRunnable, initialPollDelayMs)
                }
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
                        amplitudeCollector.reset()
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
            val prePauseSample = readAmplitudeSafely(rec)
            rec.pause()
            synchronized(stateLock) {
                if (!isRecording || sessionId != recordingSessionId) return false
                if (prePauseSample != null) {
                    amplitudeCollector.add(prePauseSample, weight = 1)
                }
                accumulatedDurationMillis = currentElapsedMillisLocked()
                isPaused = true
            }
            handler.removeCallbacks(tickerRunnable)
            handler.removeCallbacks(amplitudePollRunnable)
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
            val resumePollDelayMs: Long
            synchronized(stateLock) {
                if (!isRecording || sessionId != recordingSessionId) return false
                startTimeMillis = clockMillis()
                isPaused = false
                resumePollDelayMs = nextAmplitudePollDelayMsLocked()
            }
            postToMain {
                handler.removeCallbacks(tickerRunnable)
                handler.post(tickerRunnable)
                handler.removeCallbacks(amplitudePollRunnable)
                handler.postDelayed(amplitudePollRunnable, resumePollDelayMs)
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
            amplitudeCollector.reset()
        }
        handler.removeCallbacks(tickerRunnable)
        handler.removeCallbacks(amplitudePollRunnable)
        releaseRecorderOnWorker(rec, file, shouldStop = wasRecording, deleteFile = true)
        if (callback != null) {
            postToMain { callback.invoke(error, message) }
        }
    }

    fun stopRecording(onResult: (VoiceRecording?) -> Unit) {
        handler.removeCallbacks(tickerRunnable)
        handler.removeCallbacks(amplitudePollRunnable)
        workerExecutor.execute {
            val result = stopRecordingOnWorker()
            postToMain { onResult(result) }
        }
    }

    private fun stopRecordingOnWorker(): VoiceRecording? {
        val preStopRec: MediaRecorder?
        val preStopWasPaused: Boolean
        val preStopSessionId: Long
        synchronized(stateLock) {
            if (!isRecording) return null
            preStopRec = recorder
            preStopWasPaused = isPaused
            preStopSessionId = recordingSessionId
        }
        val finalSample =
            if (preStopRec != null && !preStopWasPaused) {
                readAmplitudeSafely(preStopRec)
            } else {
                null
            }
        val rec: MediaRecorder?
        val durationSec: Int
        val file: File?
        val waveform: ByteArray
        synchronized(stateLock) {
            if (!isRecording || preStopSessionId != recordingSessionId) return null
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
            if (finalSample != null) {
                amplitudeCollector.add(finalSample, weight = 1)
            }
            waveform = amplitudeCollector.encodeAndReset()
        }
        handler.removeCallbacks(tickerRunnable)
        handler.removeCallbacks(amplitudePollRunnable)
        releaseRecorderOnWorker(rec, file, shouldStop = true, deleteFile = false)

        return if (file != null && file.exists() && file.length() > 0L) {
            VoiceRecording(file, durationSec, waveform)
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
            amplitudeCollector.reset()
        }
        handler.removeCallbacks(tickerRunnable)
        handler.removeCallbacks(amplitudePollRunnable)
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
        private const val AMPLITUDE_POLL_MS = 100L
        private const val MAX_AMPLITUDE_POLL_MS = 2_000L
        private const val AUDIO_BIT_RATE = 32000
        private const val AUDIO_SAMPLE_RATE = 44100

        private val sharedWorkerExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("VoiceRecorderWorker")
    }
}

internal class BoundedAmplitudeCollector(
    val capacity: Int = 2 * VoiceWaveformEncoder.MAX_BARS,
) {
    init {
        require(capacity >= 2 && capacity % 2 == 0) {
            "Collector capacity must be an even integer >= 2, got $capacity"
        }
    }

    internal val buffer = IntArray(capacity)

    var count: Int = 0
        private set

    var stride: Int = 1
        private set

    internal var pendingTicks: Int = 0
        private set

    private var pendingMax: Int = 0

    fun add(
        sample: Int,
        weight: Int = 1,
    ) {
        val clamped = sample.coerceAtLeast(0)
        val effectiveWeight = weight.coerceAtLeast(1)
        if (stride == 1 && pendingTicks == 0) {
            appendSlot(clamped)
            return
        }
        if (pendingTicks == 0 || clamped > pendingMax) {
            pendingMax = clamped
        }
        pendingTicks += effectiveWeight
        if (pendingTicks >= stride) {
            val bucketPeak = pendingMax
            pendingMax = 0
            pendingTicks = 0
            appendSlot(bucketPeak)
        }
    }

    fun pollStride(
        baseIntervalMs: Long,
        maxIntervalMs: Long,
    ): Int {
        val safeBase = baseIntervalMs.coerceAtLeast(1L)
        val safeMax = maxIntervalMs.coerceAtLeast(safeBase)
        var effective = 1
        while (effective < stride && effective <= Int.MAX_VALUE / 2 && safeBase <= safeMax / (effective * 2L)) {
            effective *= 2
        }
        return effective
    }

    fun encodeAndReset(): ByteArray {
        if (pendingTicks > 0) {
            buffer[count++] = pendingMax
            pendingMax = 0
            pendingTicks = 0
        }
        val waveform = VoiceWaveformEncoder.encode(buffer, count)
        reset()
        return waveform
    }

    fun reset() {
        count = 0
        stride = 1
        pendingMax = 0
        pendingTicks = 0
    }

    private fun appendSlot(value: Int) {
        buffer[count++] = value
        if (count == capacity) {
            foldInPlace()
        }
    }

    private fun foldInPlace() {
        val half = capacity / 2
        for (i in 0 until half) {
            buffer[i] = maxOf(buffer[i * 2], buffer[i * 2 + 1])
        }
        count = half
        if (stride <= Int.MAX_VALUE / 2) {
            stride *= 2
        }
    }
}
