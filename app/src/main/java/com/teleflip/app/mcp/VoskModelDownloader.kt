package com.teleflip.app.mcp

import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.model.VoskModelPolicy
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Downloads and unzips the on-device Vosk voice model (B10 slice 2)
 * into filesDir/vosk/<model>, the folder [DictationEnginePolicy]
 * already checks for readiness markers. Blocking IO — callers run it
 * off the UI thread. The download lands in a `.part` file and the
 * unzip in a staging folder; the live model folder is swapped only
 * after every readiness marker is present, so a cancelled, truncated,
 * or corrupted download never destroys a working model and never
 * reads as ready.
 */
object VoskModelDownloader {
    // Zip plus unzipped model plus headroom; refuse up front rather
    // than filling the flip phone's storage mid-download.
    private const val REQUIRED_FREE_BYTES = 150L * 1024L * 1024L

    // Zip-bomb guards: the real model is about 40 MB zipped and well
    // under this unzipped, with a few dozen entries.
    private const val MAX_EXTRACTED_BYTES = 250L * 1024L * 1024L
    private const val MAX_ENTRIES = 10_000
    private const val BUFFER_BYTES = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 60_000

    sealed class Outcome {
        object Success : Outcome()

        object Cancelled : Outcome()

        data class Failure(
            val message: String,
        ) : Outcome()
    }

    /** The folder the model unzips into, under the app's filesDir. */
    fun modelDir(filesDir: File): File = File(filesDir, "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}")

    /** True only when every readiness marker is on disk. */
    fun isModelReady(filesDir: File): Boolean {
        val dir = modelDir(filesDir)
        return DictationEnginePolicy.modelReady(
            DictationEnginePolicy.MODEL_MARKERS
                .filter { File(dir, it).isFile }
                .toSet(),
        )
    }

    /** Deletes the downloaded model, freeing its storage. */
    fun deleteModel(filesDir: File) {
        modelDir(filesDir).deleteRecursively()
    }

    fun download(
        filesDir: File,
        onProgress: (Int?) -> Unit,
        isCancelled: () -> Boolean,
    ): Outcome {
        val voskDir = File(filesDir, DictationEnginePolicy.MODEL_DIR)
        if (!voskDir.exists() && !voskDir.mkdirs()) {
            return Outcome.Failure("Could not create the voice model folder")
        }
        if (voskDir.usableSpace in 1 until REQUIRED_FREE_BYTES) {
            return Outcome.Failure("Not enough free storage for the voice model")
        }
        val partFile = File(voskDir, "${DictationEnginePolicy.MODEL_NAME}.zip.part")
        val stagingDir = File(voskDir, ".staging-${DictationEnginePolicy.MODEL_NAME}")
        return try {
            when (val fetched = fetchZip(partFile, onProgress, isCancelled)) {
                is Outcome.Success -> installZip(partFile, stagingDir, voskDir, isCancelled)
                else -> fetched
            }
        } catch (e: IOException) {
            Outcome.Failure("Voice model download failed: ${e.message ?: "network error"}")
        } finally {
            partFile.delete()
            stagingDir.deleteRecursively()
        }
    }

    private fun fetchZip(
        partFile: File,
        onProgress: (Int?) -> Unit,
        isCancelled: () -> Boolean,
    ): Outcome {
        val connection = URL(DictationEnginePolicy.MODEL_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return Outcome.Failure("Voice model download failed (HTTP ${connection.responseCode})")
            }
            val total = connection.contentLengthLong
            val downloaded =
                connection.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        copyWithProgress(input, output, total, onProgress, isCancelled)
                    }
                } ?: return Outcome.Cancelled
            if (total > 0 && downloaded != total) {
                return Outcome.Failure("Voice model download was incomplete — try again")
            }
            return Outcome.Success
        } finally {
            connection.disconnect()
        }
    }

    private fun installZip(
        zipFile: File,
        stagingDir: File,
        voskDir: File,
        isCancelled: () -> Boolean,
    ): Outcome {
        stagingDir.deleteRecursively()
        if (!stagingDir.mkdirs()) {
            return Outcome.Failure("Could not create the voice model folder")
        }
        val extracted = extractZip(zipFile, stagingDir, isCancelled)
        if (extracted != null) return extracted
        val stagedModel = File(stagingDir, DictationEnginePolicy.MODEL_NAME)
        val markersReady =
            DictationEnginePolicy.modelReady(
                DictationEnginePolicy.MODEL_MARKERS
                    .filter { File(stagedModel, it).isFile }
                    .toSet(),
            )
        if (!markersReady) {
            return Outcome.Failure("Voice model download was incomplete — try again")
        }
        // Swap only now: the old model survives every failure above.
        val liveModel = File(voskDir, DictationEnginePolicy.MODEL_NAME)
        liveModel.deleteRecursively()
        if (!stagedModel.renameTo(liveModel)) {
            return Outcome.Failure("Could not install the voice model")
        }
        return Outcome.Success
    }

    /** Null on success; the refusal outcome otherwise. */
    private fun extractZip(
        zipFile: File,
        stagingDir: File,
        isCancelled: () -> Boolean,
    ): Outcome? {
        var entries = 0
        var extractedBytes = 0L
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                if (isCancelled()) return Outcome.Cancelled
                val entry = zip.nextEntry ?: break
                entries++
                if (entries > MAX_ENTRIES) {
                    return Outcome.Failure("Voice model archive looks wrong — download refused")
                }
                val relative =
                    VoskModelPolicy.safeEntryPath(entry.name)
                        ?: return Outcome.Failure("Voice model archive looks wrong — download refused")
                val target = File(stagingDir, relative)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    val written = writeEntry(zip, target, MAX_EXTRACTED_BYTES - extractedBytes)
                    if (written < 0) {
                        return Outcome.Failure("Voice model archive looks wrong — download refused")
                    }
                    extractedBytes += written
                }
                zip.closeEntry()
            }
        }
        return null
    }

    /** Bytes copied, or null when cancelled mid-stream. */
    private fun copyWithProgress(
        input: java.io.InputStream,
        output: FileOutputStream,
        total: Long,
        onProgress: (Int?) -> Unit,
        isCancelled: () -> Boolean,
    ): Long? {
        var downloaded = 0L
        var lastPercent: Int? = -1
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            if (isCancelled()) return null
            val read = input.read(buffer)
            if (read < 0) return downloaded
            output.write(buffer, 0, read)
            downloaded += read
            val percent = VoskModelPolicy.progressPercent(downloaded, total)
            if (percent != lastPercent) {
                lastPercent = percent
                onProgress(percent)
            }
        }
    }

    /** Bytes written, or -1 when the entry exceeds its byte budget. */
    private fun writeEntry(
        zip: ZipInputStream,
        target: File,
        byteBudget: Long,
    ): Long {
        var written = 0L
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = zip.read(buffer)
                if (read < 0) return written
                written += read
                if (written > byteBudget) return -1L
                output.write(buffer, 0, read)
            }
        }
    }
}
