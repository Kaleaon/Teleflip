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
import java.io.File
import java.io.FileOutputStream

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
 */
class PcmRecorder(private val context: Context) {
    private val tag = "PcmRecorder"
    private var recorder: AudioRecord? = null
    private var currentFile: File? = null
    private var startTimeMillis: Long = 0
    private var recording = false
    private var writerThread: Thread? = null

    private val handler = Handler(Looper.getMainLooper())
    private var onTickListener: ((Int) -> Unit)? = null

    private val tickerRunnable =
        object : Runnable {
            override fun run() {
                if (recording) {
                    val elapsed = ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt()
                    onTickListener?.invoke(elapsed)
                    handler.postDelayed(this, 500)
                }
            }
        }

    // RECORD_AUDIO is checked by the caller before startDictationFlow
    // reaches here, same contract as VoiceRecorder.
    @SuppressLint("MissingPermission")
    fun startRecording(onTick: (Int) -> Unit): Boolean {
        if (recording) return false
        val minBuffer =
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuffer <= 0) {
            Log.e(tag, "AudioRecord min buffer unavailable: $minBuffer")
            return false
        }
        return try {
            val audioDir = StorageManager.getCacheSubdirectory(context, "voice_recordings")
            val file = File(audioDir, "dictate_${System.currentTimeMillis()}.pcm")
            val record =
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, MIN_BUFFER_BYTES),
                )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                Log.e(tag, "AudioRecord failed to initialize")
                return false
            }
            currentFile = file
            recorder = record
            recording = true
            startTimeMillis = System.currentTimeMillis()
            onTickListener = onTick
            record.startRecording()
            writerThread =
                Thread({ writeLoop(record, file) }, "pcm-recorder").apply {
                    isDaemon = true
                    start()
                }
            handler.post(tickerRunnable)
            true
        } catch (e: Exception) {
            Log.e(tag, "Failed to start PCM recording: ${e.message}")
            cancelRecording()
            false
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

    fun stopRecording(): VoiceRecording? {
        if (!recording) return null
        val durationSec = maxOf(1, ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt())
        stopRecorder()
        val file = currentFile
        return if (file != null && file.exists() && file.length() > 0) {
            VoiceRecording(file, durationSec)
        } else {
            null
        }
    }

    fun cancelRecording() {
        stopRecorder()
        currentFile?.delete()
        currentFile = null
    }

    private fun stopRecorder() {
        recording = false
        handler.removeCallbacks(tickerRunnable)
        val record = recorder
        recorder = null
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
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        writerThread = null
        record?.release()
    }

    fun isRecording(): Boolean = recording

    companion object {
        const val SAMPLE_RATE = 16000
        private const val MIN_BUFFER_BYTES = 8192
        private const val CHUNK_BYTES = 4096
        private const val WRITER_JOIN_MS = 2000L
    }
}
