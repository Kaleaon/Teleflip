package com.teleflip.app.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.VoiceRecordingCachePruner
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Records raw PCM for on-device dictation (B10 slice 3).
 *
 * Vosk accepts only 16 kHz 16-bit mono PCM, and the voice-note
 * recorder makes AAC/M4A at 44.1 kHz with no decode path in the
 * app — so the on-device path records what the recognizer eats,
 * directly. Same shape as [VoiceRecorder] (start/stop/cancel, tick
 * callback, [VoiceRecording] result) so the dictation screen does
 * not care which recorder ran. Raw PCM, no WAV header: Vosk takes
 * raw bytes and a header would be one more thing to get wrong.
 *
 * All AudioRecord lifecycle calls, writer-thread joins, and file I/O
 * execute on a dedicated single-threaded worker; callbacks are posted
 * to the main looper so keypad input stays responsive.
 */
class PcmRecorder(private val context: Context) {
    private val tag = "PcmRecorder"
    private val stateLock = Any()

    @Volatile internal var recorder: AudioRecord? = null

    @Volatile internal var currentFile: File? = null

    private var startTimeMillis: Long = 0

    @Volatile internal var recording = false

    private var starting = false
    private var recordingSessionId: Long = 0
    private var writerThread: Thread? = null

    internal var minBufferSizeProvider: () -> Int = {
        AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
    }

    @SuppressLint("MissingPermission")
    internal var audioRecordFactory: (Int) -> AudioRecord = { bufferSize ->
        AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
    }

    internal var outputDirProvider: () -> File = {
        StorageManager.getCacheSubdirectory(context, VoiceRecordingCachePruner.SUBDIR_NAME)
    }
    internal var clockMillis: () -> Long = { System.currentTimeMillis() }
    internal var workerExecutor: ExecutorService = sharedWorkerExecutor

    private val handler = Handler(Looper.getMainLooper())
    internal var mainPoster: (() -> Unit) -> Unit = { action -> handler.post(action) }

    private var onTickListener: ((Int) -> Unit)? = null

    private val tickerRunnable =
        object : Runnable {
            override fun run() {
                val elapsed: Int
                val listener: ((Int) -> Unit)?
                synchronized(stateLock) {
                    if (!recording) return
                    elapsed = ((clockMillis() - startTimeMillis) / 1000L).coerceAtLeast(0L).toInt()
                    listener = onTickListener
                }
                listener?.invoke(elapsed)
                handler.postDelayed(this, TICK_MS)
            }
        }

    private fun postToMain(action: () -> Unit) {
        mainPoster(action)
    }

    // RECORD_AUDIO is checked by the caller before startDictationFlow
    // reaches here, same contract as VoiceRecorder.
    fun startRecording(
        onTick: (Int) -> Unit,
        onStarted: (Boolean) -> Unit = {},
    ) {
        val mySession: Long? =
            synchronized(stateLock) {
                if (recording || starting) {
                    null
                } else {
                    starting = true
                    ++recordingSessionId
                }
            }
        if (mySession == null) {
            postToMain { onStarted(false) }
            return
        }
        workerExecutor.execute {
            val started = startRecordingOnWorker(mySession, onTick)
            postToMain { onStarted(started) }
        }
    }

    private fun startRecordingOnWorker(
        mySession: Long,
        onTick: (Int) -> Unit,
    ): Boolean {
        if (synchronized(stateLock) { mySession != recordingSessionId }) return false

        val minBuffer = minBufferSizeProvider()
        if (minBuffer <= 0) {
            Log.e(tag, "AudioRecord min buffer unavailable: $minBuffer")
            clearStartingIfSession(mySession)
            return false
        }

        var createdFile: File? = null
        var createdRecord: AudioRecord? = null
        return try {
            val audioDir = outputDirProvider()
            val file = File(audioDir, "dictate_${clockMillis()}.pcm")
            createdFile = file
            VoiceRecordingCachePruner.markActive(file)

            val record = audioRecordFactory(maxOf(minBuffer, MIN_BUFFER_BYTES))
            createdRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(tag, "AudioRecord failed to initialize")
                clearStartingIfSession(mySession)
                releaseSetupFailureOnWorker(record, file)
                return false
            }

            if (synchronized(stateLock) { mySession != recordingSessionId }) {
                releaseSetupFailureOnWorker(record, file)
                return false
            }

            synchronized(stateLock) {
                currentFile = file
                recorder = record
                recording = true
                starting = false
                startTimeMillis = clockMillis()
                onTickListener = onTick
            }
            record.startRecording()
            writerThread =
                Thread({ writeLoop(record, file) }, "pcm-recorder").apply {
                    isDaemon = true
                    start()
                }

            if (synchronized(stateLock) { mySession != recordingSessionId }) {
                cancelRecordingOnWorker()
                return false
            }
            postToMain { handler.post(tickerRunnable) }
            true
        } catch (e: Exception) {
            Log.e(tag, "Failed to start PCM recording: ${e.message}")
            clearStartingIfSession(mySession)
            if (recorder != null || writerThread != null) {
                cancelRecordingOnWorker()
            } else {
                releaseSetupFailureOnWorker(createdRecord, createdFile)
            }
            false
        }
    }

    private fun clearStartingIfSession(mySession: Long) {
        synchronized(stateLock) {
            if (mySession == recordingSessionId) {
                starting = false
            }
        }
    }

    private fun releaseSetupFailureOnWorker(
        record: AudioRecord?,
        file: File?,
    ) {
        if (record != null) {
            runCatching { record.release() }
        }
        if (file != null) {
            VoiceRecordingCachePruner.unmarkActive(file)
            file.delete()
        }
    }

    private fun writeLoop(
        record: AudioRecord,
        file: File,
    ) {
        val buffer = ByteArray(CHUNK_BYTES)
        try {
            FileOutputStream(file).use { out ->
                while (recording) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        out.write(buffer, 0, read)
                    } else if (read < 0) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "PCM write failed: ${e.message}")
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
        val durationSec: Int
        synchronized(stateLock) {
            if (!recording && recorder == null) return null
            durationSec = maxOf(1, ((clockMillis() - startTimeMillis) / 1000L).toInt())
            recordingSessionId++
            starting = false
            onTickListener = null
        }
        stopRecorderOnWorker()
        val file =
            synchronized(stateLock) {
                val f = currentFile
                currentFile = null
                f
            }
        if (file != null) {
            VoiceRecordingCachePruner.unmarkActive(file)
        }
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
        handler.removeCallbacks(tickerRunnable)
        synchronized(stateLock) {
            recordingSessionId++
            starting = false
            recording = false
            onTickListener = null
        }
        workerExecutor.execute {
            cancelRecordingOnWorker()
            if (onComplete != null) {
                postToMain { onComplete() }
            }
        }
    }

    private fun cancelRecordingOnWorker() {
        stopRecorderOnWorker()
        val file =
            synchronized(stateLock) {
                val f = currentFile
                currentFile = null
                f
            }
        if (file != null) {
            VoiceRecordingCachePruner.unmarkActive(file)
            file.delete()
        }
    }

    private fun stopRecorderOnWorker() {
        recording = false
        handler.removeCallbacks(tickerRunnable)
        val record =
            synchronized(stateLock) {
                val r = recorder
                recorder = null
                r
            }
        if (record != null) {
            try {
                record.stop()
            } catch (e: Exception) {
                Log.e(tag, "Error stopping PCM recorder: ${e.message}")
            }
        }
        // The writer thread exits when recording flips false or the
        // stopped AudioRecord errors its read; join briefly so the
        // file is complete before the recognizer opens it.
        try {
            writerThread?.join(WRITER_JOIN_MS)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        writerThread = null
        record?.release()
    }

    fun isRecording(): Boolean = recording

    fun isStarting(): Boolean = synchronized(stateLock) { starting }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val MIN_BUFFER_BYTES = 8192
        private const val CHUNK_BYTES = 4096
        private const val WRITER_JOIN_MS = 2000L
        private const val TICK_MS = 500L

        private val sharedWorkerExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "PcmRecorderWorker").apply {
                    isDaemon = true
                }
            }
    }
}
