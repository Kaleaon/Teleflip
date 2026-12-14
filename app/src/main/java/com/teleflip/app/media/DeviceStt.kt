package com.teleflip.app.media

import android.util.Log
import com.teleflip.app.model.VoskResultParser
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileInputStream

internal interface SttRecognizer : AutoCloseable {
    fun acceptWaveForm(
        data: ByteArray,
        length: Int,
    ): Boolean

    fun result(): String

    fun finalResult(): String
}

internal interface SttModel : AutoCloseable {
    fun createRecognizer(sampleRate: Float): SttRecognizer
}

private class VoskRecognizerAdapter(
    private val recognizer: Recognizer,
) : SttRecognizer {
    override fun acceptWaveForm(
        data: ByteArray,
        length: Int,
    ): Boolean = recognizer.acceptWaveForm(data, length)

    override fun result(): String = recognizer.result

    override fun finalResult(): String = recognizer.finalResult

    override fun close() {
        recognizer.close()
    }
}

private class VoskModelAdapter(
    private val model: Model,
) : SttModel {
    override fun createRecognizer(sampleRate: Float): SttRecognizer = VoskRecognizerAdapter(Recognizer(model, sampleRate))

    override fun close() {
        model.close()
    }
}

/**
 * On-device speech recognition via Vosk (B10 slice 3).
 *
 * The model (downloaded on demand in slice 2, never bundled) loads
 * lazily on first use and is held until [shutdown] — loading takes
 * seconds and the small model needs roughly 300 MB at runtime, so
 * it never loads in onCreate and never loads twice while retained. A
 * fresh [Recognizer] per clip is cheap; the model is not.
 *
 * Teardown is safe across threads: if [shutdown] runs while
 * [transcribePcmFile] is active (or still loading the model), release
 * is deferred until [Recognizer.close] finishes so the native model is
 * never freed underneath a live recognizer.
 *
 * Every failure — missing/corrupt model, native load failure, out
 * of memory on a Go handset — surfaces as null, never a crash: the
 * caller tells the user dictation failed and the server path stays
 * available. Call [transcribePcmFile] off the main thread.
 */
class DeviceStt internal constructor(
    private val modelDir: File,
    private val modelLoader: (File) -> SttModel,
) {
    constructor(modelDir: File) : this(
        modelDir = modelDir,
        modelLoader = { dir -> VoskModelAdapter(Model(dir.absolutePath)) },
    )

    private val tag = "DeviceStt"
    private val lock = Any()
    private var model: SttModel? = null
    private var activeTranscriptions: Int = 0
    private var releasePending: Boolean = false
    private var shutdownEpoch: Int = 0

    private fun acquireModel(): SttModel? {
        val startEpoch =
            synchronized(lock) {
                model?.let { existing ->
                    releasePending = false
                    activeTranscriptions += 1
                    return existing
                }
                shutdownEpoch
            }
        val loaded =
            try {
                modelLoader(modelDir)
            } catch (t: Throwable) {
                // IOException for a bad model path, UnsatisfiedLinkError /
                // OutOfMemoryError on constrained hardware — all mean
                // "on-device dictation cannot run", not "crash the app".
                Log.e(tag, "Vosk model load failed: ${t.message}")
                return null
            }
        var duplicateToClose: SttModel? = null
        val acquired =
            synchronized(lock) {
                val existing = model
                val shutdownDuringLoad = shutdownEpoch != startEpoch
                if (existing != null) {
                    duplicateToClose = loaded
                    releasePending = shutdownDuringLoad
                    activeTranscriptions += 1
                    existing
                } else {
                    model = loaded
                    releasePending = shutdownDuringLoad
                    activeTranscriptions += 1
                    loaded
                }
            }
        duplicateToClose?.let { closeModelSafely(it) }
        return acquired
    }

    private fun releaseTranscription() {
        val modelToClose =
            synchronized(lock) {
                activeTranscriptions = (activeTranscriptions - 1).coerceAtLeast(0)
                if (activeTranscriptions == 0 && releasePending) {
                    releasePending = false
                    val current = model
                    model = null
                    current
                } else {
                    null
                }
            }
        modelToClose?.let { closeModelSafely(it) }
    }

    private fun closeModelSafely(target: SttModel) {
        try {
            target.close()
        } catch (t: Throwable) {
            Log.e(tag, "Vosk model close failed: ${t.message}")
        }
    }

    /**
     * Transcribes a raw 16 kHz 16-bit mono PCM file (see
     * [PcmRecorder]). Returns the transcript (possibly empty when
     * nothing was heard), or null when recognition could not run.
     */
    fun transcribePcmFile(file: File): String? {
        val loadedModel = acquireModel() ?: return null
        var recognizer: SttRecognizer? = null
        return try {
            recognizer = loadedModel.createRecognizer(PcmRecorder.SAMPLE_RATE.toFloat())
            val segments = mutableListOf<String>()
            FileInputStream(file).use { input ->
                val buffer = ByteArray(CHUNK_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0 && recognizer.acceptWaveForm(buffer, read)) {
                        segments += VoskResultParser.parseFinalResult(recognizer.result())
                    }
                }
            }
            segments += VoskResultParser.parseFinalResult(recognizer.finalResult())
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
            releaseTranscription()
        }
    }

    /**
     * Releases the model and its memory. Closes immediately when idle,
     * or defers closure to [transcribePcmFile] once active recognizers
     * finish. Safe to call repeatedly from any thread.
     */
    fun shutdown() {
        val modelToClose =
            synchronized(lock) {
                shutdownEpoch += 1
                if (activeTranscriptions > 0) {
                    releasePending = true
                    null
                } else {
                    releasePending = false
                    val current = model
                    model = null
                    current
                }
            }
        modelToClose?.let { closeModelSafely(it) }
    }

    private companion object {
        const val CHUNK_BYTES = 4096
    }
}
