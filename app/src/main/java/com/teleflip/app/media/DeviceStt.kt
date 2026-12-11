package com.teleflip.app.media

import android.util.Log
import com.teleflip.app.model.VoskResultParser
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileInputStream

/**
 * On-device speech recognition via Vosk (B10 slice 3).
 *
 * The model (downloaded on demand in slice 2, never bundled) loads
 * lazily on first use and is held until [shutdown] — loading takes
 * seconds and the small model needs roughly 300 MB at runtime, so
 * it never loads in onCreate and never loads twice. A fresh
 * [Recognizer] per clip is cheap; the model is not.
 *
 * Every failure — missing/corrupt model, native load failure, out
 * of memory on a Go handset — surfaces as null, never a crash: the
 * caller tells the user dictation failed and the server path stays
 * available. Call [transcribePcmFile] off the main thread.
 */
class DeviceStt(private val modelDir: File) {
    private val tag = "DeviceStt"
    private var model: Model? = null

    @Synchronized
    private fun ensureModel(): Model? {
        model?.let { return it }
        return try {
            val loaded = Model(modelDir.absolutePath)
            model = loaded
            loaded
        } catch (t: Throwable) {
            // IOException for a bad model path, UnsatisfiedLinkError /
            // OutOfMemoryError on constrained hardware — all mean
            // "on-device dictation cannot run", not "crash the app".
            Log.e(tag, "Vosk model load failed: ${t.message}")
            null
        }
    }

    /**
     * Transcribes a raw 16 kHz 16-bit mono PCM file (see
     * [PcmRecorder]). Returns the transcript (possibly empty when
     * nothing was heard), or null when recognition could not run.
     */
    fun transcribePcmFile(file: File): String? {
        val loadedModel = ensureModel() ?: return null
        var recognizer: Recognizer? = null
        return try {
            recognizer = Recognizer(loadedModel, PcmRecorder.SAMPLE_RATE.toFloat())
            val segments = mutableListOf<String>()
            FileInputStream(file).use { input ->
                val buffer = ByteArray(CHUNK_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0 && recognizer.acceptWaveForm(buffer, read)) {
                        segments += VoskResultParser.parseFinalResult(recognizer.result)
                    }
                }
            }
            segments += VoskResultParser.parseFinalResult(recognizer.finalResult)
            VoskResultParser.joinSegments(segments)
        } catch (t: Throwable) {
            Log.e(tag, "Vosk recognition failed: ${t.message}")
            null
        } finally {
            try {
                recognizer?.close()
            } catch (t: Throwable) {
                Log.e(tag, "Vosk recognizer close failed: ${t.message}")
            }
        }
    }

    /** Releases the model and its memory. Safe to call repeatedly. */
    @Synchronized
    fun shutdown() {
        try {
            model?.close()
        } catch (t: Throwable) {
            Log.e(tag, "Vosk model close failed: ${t.message}")
        }
        model = null
    }

    private companion object {
        const val CHUNK_BYTES = 4096
    }
}
