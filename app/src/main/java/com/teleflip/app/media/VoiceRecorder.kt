package com.teleflip.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.storage.StorageManager
import java.io.File

data class VoiceRecording(
    val file: File,
    val durationSeconds: Int,
)

class VoiceRecorder(private val context: Context) {
    private val tag = "VoiceRecorder"
    internal var recorder: MediaRecorder? = null
    internal var currentFile: File? = null
    private var startTimeMillis: Long = 0
    internal var isRecording = false

    private val handler = Handler(Looper.getMainLooper())
    private var onTickListener: ((Int) -> Unit)? = null

    private val tickerRunnable =
        object : Runnable {
            override fun run() {
                if (isRecording) {
                    val elapsed = ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt()
                    onTickListener?.invoke(elapsed)
                    handler.postDelayed(this, 500)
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

    fun startRecording(onTick: (Int) -> Unit): Boolean {
        if (isRecording) return false

        try {
            val audioDir = StorageManager.getCacheSubdirectory(context, "voice_recordings")

            val file = File(audioDir, "voice_${System.currentTimeMillis()}.m4a")
            currentFile = file

            recorder =
                createMediaRecorder().apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(32000)
                    setAudioSamplingRate(44100)
                    setOutputFile(file.absolutePath)
                    prepare()
                    start()
                }

            isRecording = true
            startTimeMillis = System.currentTimeMillis()
            onTickListener = onTick
            handler.post(tickerRunnable)
            return true
        } catch (e: Exception) {
            Log.e(tag, "Failed to start recording: ${e.message}")
            cancelRecording()
            return false
        }
    }

    fun stopRecording(): VoiceRecording? {
        if (!isRecording) return null

        val durationSec = Math.max(1, ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt())
        isRecording = false
        handler.removeCallbacks(tickerRunnable)

        val rec = recorder
        recorder = null

        if (rec != null) {
            try {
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

        val file = currentFile
        return if (file != null && file.exists() && file.length() > 0) {
            VoiceRecording(file, durationSec)
        } else {
            null
        }
    }

    fun cancelRecording() {
        isRecording = false
        handler.removeCallbacks(tickerRunnable)

        val rec = recorder
        recorder = null

        if (rec != null) {
            try {
                rec.stop()
            } catch (e: Exception) {
                // ignore on cancel
            } finally {
                try {
                    rec.release()
                } catch (e: Exception) {
                    // ignore on cancel
                }
            }
        }
        currentFile?.delete()
        currentFile = null
    }

    fun isRecording(): Boolean = isRecording
}
