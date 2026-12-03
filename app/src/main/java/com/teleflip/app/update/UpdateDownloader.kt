package com.teleflip.app.update

import com.teleflip.app.telegram.DownloadProgressFormatter
import com.teleflip.app.telegram.shouldEmitProgress
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/*
 * Plain-HTTP APK download for self-update (1.0.7, Phase 1.0.7 spec §2
 * step 4 / §4).
 *
 * Pure Kotlin + java.net/java.io only: no Android imports, so this file
 * is plain-JUnit testable off-Gradle against a local HTTP server. It
 * owns the GET, the Range-resume of a partial file, and the throttled
 * progress emissions that reuse the 1.0.6c download-progress shape
 * (bar + "X of Y · Z%" label, 250 ms throttle). It does NOT verify the
 * file — the caller runs UpdateVerifier.verifySha256 (and, on Android,
 * the signer match) before offering any install. A failed download
 * keeps the partial file so the next attempt resumes it instead of
 * re-pulling the whole APK.
 */

/** One progress snapshot while an update APK downloads. `totalBytes` 0 = unknown. */
data class UpdateDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
)

/** Outcome of one [UpdateDownloader.download] attempt. */
sealed interface UpdateDownloadResult {
    /** The file at the target path holds `bytesDownloaded` bytes. */
    data class Success(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : UpdateDownloadResult

    /**
     * The download was cancelled (Back / Cancel in the dialog) before
     * it finished. The partial file is kept, exactly as on a failure,
     * so the next attempt resumes it with Range instead of starting
     * over — a cancelled download never deletes progress.
     */
    data object Cancelled : UpdateDownloadResult

    /** Plain-language reason, safe to show Joe. Never a stack trace. */
    data class Failed(
        val reason: String,
    ) : UpdateDownloadResult
}

/** Downloads an update APK over plain HTTPS, resuming partial files. */
object UpdateDownloader {
    /** Connect timeout for the update download (spec §2). */
    const val CONNECT_TIMEOUT_MS = 10_000

    /** Read timeout per socket read while streaming the APK. */
    const val READ_TIMEOUT_MS = 15_000

    private const val BUFFER_SIZE = 8192
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416

    /**
     * Downloads `apkUrl` into `targetFile`, resuming a partial file when
     * the server honours Range.
     *
     * `urlValidator` defaults to the spec §2 trust rule (HTTPS on
     * github.com / release-assets.githubusercontent.com /
     * objects.githubusercontent.com) and is re-checked on the final
     * URL after redirects, so a redirect can never smuggle in another
     * host. `connectionFactory` defaults to `URL.openConnection`
     * and exists only so plain-JUnit tests can substitute a stub
     * connection — JVM-originated localhost TCP is intercepted in this
     * VM's sandbox, so tests cannot run against a live local server.
     * `isCancelled` is checked before every socket read (and once
     * before connecting): when it turns true mid-download the streams
     * close cleanly, the partial file is kept for Range resume, and
     * [UpdateDownloadResult.Cancelled] is returned. Returns
     * [UpdateDownloadResult.Failed] on any error; the partial
     * file is kept for the next attempt.
     */
    fun download(
        apkUrl: String,
        targetFile: File,
        onProgress: (UpdateDownloadProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        urlValidator: (String) -> Boolean = UpdateCheck::isAllowedApkUrl,
        connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    ): UpdateDownloadResult {
        if (!urlValidator(apkUrl)) {
            return UpdateDownloadResult.Failed("Update download URL is not a trusted host")
        }
        if (isCancelled()) {
            return UpdateDownloadResult.Cancelled
        }
        val existingBytes = if (targetFile.exists()) targetFile.length() else 0L
        return try {
            val connection = openConnection(apkUrl, existingBytes, connectionFactory)
            try {
                downloadFromConnection(
                    connection,
                    targetFile,
                    existingBytes,
                    onProgress,
                    isCancelled,
                    urlValidator,
                )
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            UpdateDownloadResult.Failed(
                "Update download failed: ${e.message ?: "network error"}",
            )
        }
    }

    private fun openConnection(
        apkUrl: String,
        resumeFromBytes: Long,
        connectionFactory: (URL) -> HttpURLConnection,
    ): HttpURLConnection {
        val connection = connectionFactory(URL(apkUrl))
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "TeleFlip self-update")
        if (resumeFromBytes > 0) {
            connection.setRequestProperty("Range", "bytes=$resumeFromBytes-")
        }
        connection.connect()
        return connection
    }

    private fun downloadFromConnection(
        connection: HttpURLConnection,
        targetFile: File,
        existingBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
        isCancelled: () -> Boolean,
        urlValidator: (String) -> Boolean,
    ): UpdateDownloadResult {
        if (!urlValidator(connection.url.toString())) {
            return UpdateDownloadResult.Failed(
                "Update download redirected to an untrusted host",
            )
        }
        if (isCancelled()) {
            return UpdateDownloadResult.Cancelled
        }
        return when (connection.responseCode) {
            // Server ignored Range (or there was no partial): start over.
            HttpURLConnection.HTTP_OK ->
                streamBody(
                    connection,
                    targetFile,
                    append = false,
                    startBytes = 0L,
                    onProgress,
                    isCancelled,
                )
            // Server honours Range: append to the partial file.
            HttpURLConnection.HTTP_PARTIAL ->
                streamBody(
                    connection,
                    targetFile,
                    append = true,
                    startBytes = existingBytes,
                    onProgress,
                    isCancelled,
                )
            // The partial file already covers the remote content; the
            // caller's SHA-256 gate decides whether it is the real APK.
            HTTP_RANGE_NOT_SATISFIABLE ->
                UpdateDownloadResult.Success(existingBytes, existingBytes)
            else ->
                UpdateDownloadResult.Failed(
                    "Update server returned HTTP ${connection.responseCode}",
                )
        }
    }

    private fun streamBody(
        connection: HttpURLConnection,
        targetFile: File,
        append: Boolean,
        startBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
        isCancelled: () -> Boolean,
    ): UpdateDownloadResult {
        val remaining = connection.contentLengthLong // -1 = unknown
        val totalBytes =
            when {
                remaining < 0 -> 0L
                append -> startBytes + remaining
                else -> remaining
            }
        targetFile.parentFile?.mkdirs()
        val downloaded =
            try {
                connection.inputStream.use { input ->
                    FileOutputStream(targetFile, append).use { output ->
                        copyStream(input, output, startBytes, totalBytes, onProgress, isCancelled)
                    }
                }
            } catch (e: IOException) {
                return UpdateDownloadResult.Failed(
                    "Update download failed: ${e.message ?: "network error"}",
                )
            }
        // A cancelled stream returns null instead of a byte count: the
        // partial file stays, no terminal progress is emitted (the
        // dialog is already gone), and the caller must not verify it.
        if (downloaded == null) {
            return UpdateDownloadResult.Cancelled
        }
        // Always emit the terminal state so the UI lands on the final
        // byte count (100% when the total is known).
        onProgress(UpdateDownloadProgress(downloaded, totalBytes))
        return UpdateDownloadResult.Success(downloaded, totalBytes)
    }

    /**
     * Streams `input` into `output`, emitting throttled progress.
     * Returns the total bytes in the file after this stream, or null
     * when `isCancelled` turned true mid-stream: the streams are
     * closed by the caller's `use` blocks and the partial file is
     * left exactly where the last completed write ended.
     */
    private fun copyStream(
        input: InputStream,
        output: FileOutputStream,
        startBytes: Long,
        totalBytes: Long,
        onProgress: (UpdateDownloadProgress) -> Unit,
        isCancelled: () -> Boolean,
    ): Long? {
        var downloaded = startBytes
        var lastEmitMs: Long? = null
        var lastPercent: Int? = null
        val buffer = ByteArray(BUFFER_SIZE)
        while (!isCancelled()) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            downloaded += read
            val now = System.currentTimeMillis()
            val percent = DownloadProgressFormatter.percentOf(downloaded, totalBytes)
            if (shouldEmitProgress(now, lastEmitMs, lastPercent, percent)) {
                onProgress(UpdateDownloadProgress(downloaded, totalBytes))
                lastEmitMs = now
                lastPercent = percent
            }
        }
        if (isCancelled()) return null
        return downloaded
    }
}
