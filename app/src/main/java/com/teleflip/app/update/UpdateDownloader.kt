// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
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
 * Plain-HTTP download with Range resume (1.0.7, Phase 1.0.7 spec §2
 * step 4 / §4), built for the self-update APK and reused by the
 * in-app browser's downloads (standards gap WEB-01).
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
 *
 * `label` names the download in plain-language reasons ("Update
 * download" for the updater, "Download" for the browser) and
 * `userAgent` is the User-Agent sent; both default to the updater's
 * values. With the defaults every updater reason reads exactly as
 * before, except the HTTP-error reason, which now shares the other
 * failures' shape ("Update download failed: server returned HTTP …"
 * instead of "Update server returned HTTP …").
 *
 * Resume is only ever trusted for a partial that belongs to the exact
 * update being downloaded: the caller passes the parsed update.json
 * entry as `expected`, and the downloader records it in a sidecar
 * file next to the APK. A partial with no sidecar, a mismatching
 * sidecar, or more bytes than the update has is discarded and the
 * download starts from zero — otherwise a stale partial from an older
 * version would resume into a hybrid file of the right length but
 * wrong bytes, and the SHA-256 gate would delete every attempt
 * (1.0.7 bug (h)). A stream that ends short of the advertised length
 * is reported as [UpdateDownloadResult.Incomplete], never as a
 * success: the caller retries it and the partial is kept.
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

    /**
     * The download stopped short of the full file: the stream ended
     * before the advertised length arrived, or the file is shorter
     * than update.json's sizeBytes. The partial file is kept, so the
     * next attempt resumes it with Range — an incomplete download is
     * never verified and never deleted.
     */
    data class Incomplete(
        val reason: String,
    ) : UpdateDownloadResult
}

/**
 * Everything one download needs, carried as a single value so the
 * download pipeline ([UpdateDownloader.download] and its private
 * stages) stays under detekt's parameter limit. The defaults are
 * the updater's values: a caller that passes only `url` and
 * `targetFile` gets exactly the self-update behaviour, and the
 * browser overrides only `urlValidator`, `userAgent` and `label`.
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
 * [UpdateDownloadResult.Cancelled] is returned.
 *
 * `expected` is the update.json entry being downloaded. When it
 * is given, a partial file resumes only when its identity sidecar
 * matches this exact update (same URL, checksum and size); any
 * other partial is discarded and the download starts from zero.
 * A stream that ends short of the advertised length — or of
 * `expected.sizeBytes` when stated — returns
 * [UpdateDownloadResult.Incomplete] with the partial kept, never
 * a success the caller's SHA-256 gate would then delete.
 * Callers without an `expected` entry (browser downloads) own the
 * resume decision themselves — see
 * [com.teleflip.app.browser.BrowserDownload] — and the downloader
 * resumes whatever partial sits at the target path.
 */
data class DownloadRequest(
    val url: String,
    val targetFile: File,
    val onProgress: (UpdateDownloadProgress) -> Unit = {},
    val isCancelled: () -> Boolean = { false },
    val urlValidator: (String) -> Boolean = UpdateCheck::isAllowedApkUrl,
    val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    val expected: UpdateInfo? = null,
    val userAgent: String = "TeleFlip self-update",
    val label: String = "Update download",
    val maxBytes: Long = Long.MAX_VALUE,
)

/** Downloads an update APK over plain HTTPS, resuming partial files. */
object UpdateDownloader {
    /** Connect timeout for the update download (spec §2). */
    const val CONNECT_TIMEOUT_MS = 10_000

    /** Read timeout per socket read while streaming the APK. */
    const val READ_TIMEOUT_MS = 15_000

    private const val BUFFER_SIZE = 8192
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416

    /**
     * Downloads [request.url] into [request.targetFile], resuming a
     * partial file when the server honours Range. Returns
     * [UpdateDownloadResult.Failed] on any error; the partial file
     * is kept for the next attempt.
     */
    fun download(request: DownloadRequest): UpdateDownloadResult {
        val expected = request.expected
        if (!request.urlValidator(request.url)) {
            return UpdateDownloadResult.Failed("${request.label} URL is not a trusted host")
        }
        if (request.isCancelled()) {
            return UpdateDownloadResult.Cancelled
        }
        var existingBytes = if (request.targetFile.exists()) request.targetFile.length() else 0L
        if (expected != null) {
            if (existingBytes > 0 && !canResume(request.targetFile, expected, existingBytes)) {
                request.targetFile.delete()
                identityFileFor(request.targetFile).delete()
                existingBytes = 0L
            }
            writeIdentity(request.targetFile, expected)
        }
        return try {
            val connection = openConnection(request.url, existingBytes, request.connectionFactory, request.userAgent)
            try {
                downloadFromConnection(
                    connection,
                    request,
                    existingBytes,
                )
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            UpdateDownloadResult.Failed(
                "${request.label} failed: ${e.message ?: "network error"}",
            )
        }
    }

    /**
     * The sidecar that records which update a partial download
     * belongs to: `<apk file name>.identity`, three lines — apkUrl,
     * sha256, sizeBytes (-1 when unstated). Written when a download
     * starts; read before any resume.
     */
    fun identityFileFor(targetFile: File): File = File(targetFile.parentFile, "${targetFile.name}.identity")

    /** Deletes a downloaded APK and its identity record. */
    fun deleteDownload(targetFile: File) {
        targetFile.delete()
        identityFileFor(targetFile).delete()
    }

    private fun writeIdentity(
        targetFile: File,
        expected: UpdateInfo,
    ) {
        targetFile.parentFile?.mkdirs()
        identityFileFor(targetFile).writeText(
            "${expected.apkUrl}\n${expected.sha256}\n${expected.sizeBytes ?: -1L}",
        )
    }

    /**
     * True only when the partial file may be resumed for `expected`:
     * its identity sidecar exists and names the same URL, checksum
     * and size, and it holds no more bytes than this update has.
     * Anything else is a stale partial from another update — or a
     * file no update produced — and must start from zero.
     */
    private fun canResume(
        targetFile: File,
        expected: UpdateInfo,
        existingBytes: Long,
    ): Boolean {
        if (expected.sizeBytes != null && existingBytes > expected.sizeBytes) return false
        val identity = identityFileFor(targetFile)
        if (!identity.exists()) return false
        val lines =
            try {
                identity.readLines()
            } catch (e: IOException) {
                return false
            }
        if (lines.size < 3) return false
        return lines[0] == expected.apkUrl &&
            lines[1] == expected.sha256 &&
            (lines[2].toLongOrNull() ?: -1L) == (expected.sizeBytes ?: -1L)
    }

    private fun openConnection(
        apkUrl: String,
        resumeFromBytes: Long,
        connectionFactory: (URL) -> HttpURLConnection,
        userAgent: String,
    ): HttpURLConnection {
        val connection = connectionFactory(URL(apkUrl))
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", userAgent)
        if (resumeFromBytes > 0) {
            connection.setRequestProperty("Range", "bytes=$resumeFromBytes-")
        }
        connection.connect()
        return connection
    }

    private fun downloadFromConnection(
        connection: HttpURLConnection,
        request: DownloadRequest,
        existingBytes: Long,
    ): UpdateDownloadResult {
        val expected = request.expected
        if (!request.urlValidator(connection.url.toString())) {
            return UpdateDownloadResult.Failed(
                "${request.label} redirected to an untrusted host",
            )
        }
        if (request.isCancelled()) {
            return UpdateDownloadResult.Cancelled
        }
        return when (connection.responseCode) {
            // Server ignored Range (or there was no partial): start over.
            HttpURLConnection.HTTP_OK ->
                streamBody(
                    connection,
                    request,
                    append = false,
                    startBytes = 0L,
                )
            // Server honours Range: append to the partial file.
            HttpURLConnection.HTTP_PARTIAL ->
                streamBody(
                    connection,
                    request,
                    append = true,
                    startBytes = existingBytes,
                )
            // The partial file already covers the remote content; the
            // caller's SHA-256 gate decides whether it is the real
            // APK — unless the partial is shorter than the update
            // states, in which case the remote file changed under
            // it and the download is incomplete, not complete.
            HTTP_RANGE_NOT_SATISFIABLE ->
                if (request.maxBytes != Long.MAX_VALUE && existingBytes == 0L) {
                    UpdateDownloadResult.Failed("${request.label} failed: unexpected HTTP 416")
                } else if (expected?.sizeBytes != null && existingBytes != expected.sizeBytes) {
                    UpdateDownloadResult.Incomplete("${request.label} stopped short of the full file")
                } else {
                    UpdateDownloadResult.Success(existingBytes, existingBytes)
                }
            else ->
                UpdateDownloadResult.Failed(
                    "${request.label} failed: server returned HTTP ${connection.responseCode}",
                )
        }
    }

    private fun streamBody(
        connection: HttpURLConnection,
        request: DownloadRequest,
        append: Boolean,
        startBytes: Long,
    ): UpdateDownloadResult {
        val remaining = connection.contentLengthLong // -1 = unknown
        val totalBytes =
            when {
                remaining < 0 -> 0L
                append -> startBytes + remaining
                else -> remaining
            }
        if (startBytes > request.maxBytes || totalBytes > request.maxBytes) {
            return UpdateDownloadResult.Failed("${request.label} exceeds the available staging space")
        }
        request.targetFile.parentFile?.mkdirs()
        val downloaded =
            try {
                connection.inputStream.use { input ->
                    FileOutputStream(request.targetFile, append).use { output ->
                        copyStream(input, output, startBytes, totalBytes, request.onProgress, request.isCancelled, request.maxBytes)
                    }
                }
            } catch (e: IOException) {
                return UpdateDownloadResult.Failed(
                    "${request.label} failed: ${e.message ?: "network error"}",
                )
            }
        // A cancelled stream returns null instead of a byte count: the
        // partial file stays, no terminal progress is emitted (the
        // dialog is already gone), and the caller must not verify it.
        if (downloaded == null) {
            return UpdateDownloadResult.Cancelled
        }
        // A stream that ended early is incomplete, never a success:
        // a short file would fail the SHA-256 gate and be deleted,
        // destroying the partial the next attempt could have resumed.
        if (isShortDownload(downloaded, totalBytes, request.expected)) {
            return UpdateDownloadResult.Incomplete("${request.label} stopped short of the full file")
        }
        // Always emit the terminal state so the UI lands on the final
        // byte count (100% when the total is known).
        request.onProgress(UpdateDownloadProgress(downloaded, totalBytes))
        return UpdateDownloadResult.Success(downloaded, totalBytes)
    }

    /**
     * True when the stream delivered fewer bytes than the download
     * advertised — either the Content-Length total or update.json's
     * sizeBytes, whichever the download actually knows.
     */
    private fun isShortDownload(
        downloaded: Long,
        totalBytes: Long,
        expected: UpdateInfo?,
    ): Boolean {
        if (totalBytes > 0 && downloaded != totalBytes) return true
        return expected?.sizeBytes != null && downloaded != expected.sizeBytes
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
        maxBytes: Long,
    ): Long? {
        var downloaded = startBytes
        var lastEmitMs: Long? = null
        var lastPercent: Int? = null
        val buffer = ByteArray(BUFFER_SIZE)
        while (!isCancelled()) {
            val read = input.read(buffer)
            if (read == -1) break
            if (read.toLong() > maxBytes - downloaded) throw IOException("available staging space exceeded")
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
