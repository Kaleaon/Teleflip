// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plain-JUnit tests for [UpdateDownloader] against stub connections.
 *
 * No live server is used: JVM-originated localhost TCP is intercepted
 * in this VM's sandbox (a plain `Socket("127.0.0.1", <dead port>)`
 * reports "connected", then reads reset or time out, while Python and
 * curl on the same ports behave normally), so a test HTTP server
 * cannot serve a JVM test client here. The stub stands in for the
 * server: canned status / length / body, with the Range header the
 * downloader sent readable back. The production path is unchanged —
 * the default `connectionFactory` is `URL.openConnection` — and
 * redirect-following itself stays the JDK's job; the redirect tests
 * assert on the post-redirect state (the final URL) the downloader
 * actually checks.
 */
class UpdateDownloaderTest {
    private lateinit var tempDir: File

    private val content = ByteArray(FILE_SIZE) { (it % 251).toByte() }

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("update-downloader-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun downloadsFullFile() {
        val target = File(tempDir, "update.apk")
        val progress = mutableListOf<UpdateDownloadProgress>()
        val result = download(target, progress)
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertEquals(FILE_SIZE.toLong(), success.totalBytes)
        assertTrue(content.contentEquals(target.readBytes()))
        assertTrue(progress.isNotEmpty())
        assertEquals(
            UpdateDownloadProgress(FILE_SIZE.toLong(), FILE_SIZE.toLong()),
            progress.last(),
        )
        assertTrue(progress.zipWithNext().all { (a, b) -> a.downloadedBytes <= b.downloadedBytes })
    }

    @Test
    fun cappedDownloadRejectsAdvertisedOversizeWithoutWriting() {
        val target = File(tempDir, "capped.bin")
        val connection =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/file.bin"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/file.bin",
                    targetFile = target,
                    urlValidator = { it.startsWith("$BASE_URL/") },
                    connectionFactory = { connection },
                    maxBytes = 100,
                ),
            )
        assertTrue(result is UpdateDownloadResult.Failed)
        assertTrue(!target.exists())
    }

    @Test
    fun cappedUnknownLengthNeverWritesPastBudget() {
        val target = File(tempDir, "capped.bin")
        val connection =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/file.bin"),
                code = HttpURLConnection.HTTP_OK,
                length = -1,
                body = content,
            )
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/file.bin",
                    targetFile = target,
                    urlValidator = { it.startsWith("$BASE_URL/") },
                    connectionFactory = { connection },
                    maxBytes = 100,
                ),
            )
        assertTrue(result is UpdateDownloadResult.Failed)
        assertTrue(target.length() <= 100)
    }

    @Test
    fun resumesPartialFile() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(content.copyOfRange(0, PARTIAL_SIZE))
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_PARTIAL,
                length = (FILE_SIZE - PARTIAL_SIZE).toLong(),
                body = content.copyOfRange(PARTIAL_SIZE, FILE_SIZE),
            )
        val result = download(target, connection = fake)
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertEquals("bytes=$PARTIAL_SIZE-", fake.getRequestProperty("Range"))
    }

    @Test
    fun restartsWhenServerIgnoresRange() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(ByteArray(PARTIAL_SIZE))
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake)
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertEquals("bytes=$PARTIAL_SIZE-", fake.getRequestProperty("Range"))
    }

    @Test
    fun reportsHttpErrors() {
        val target = File(tempDir, "update.apk")
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_NOT_FOUND,
                length = -1L,
                body = ByteArray(0),
            )
        val result = download(target, connection = fake)
        val failed = result as UpdateDownloadResult.Failed
        assertTrue(failed.reason.contains("404"))
        assertTrue(!target.exists())
    }

    @Test
    fun customLabelNamesTheFailure() {
        val target = File(tempDir, "file.bin")
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/file.bin",
                    targetFile = target,
                    urlValidator = { url -> url.startsWith("$BASE_URL/") },
                    connectionFactory = { throw IOException("boom") },
                    label = "Download",
                ),
            )
        val failed = result as UpdateDownloadResult.Failed
        assertTrue(failed.reason.startsWith("Download failed:"))
        assertTrue(!target.exists())
    }

    @Test
    fun defaultLabelKeepsUpdaterWording() {
        val target = File(tempDir, "file.bin")
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/file.bin"),
                code = HttpURLConnection.HTTP_NOT_FOUND,
                length = -1L,
                body = ByteArray(0),
            )
        val result = download(target, connection = fake)
        val failed = result as UpdateDownloadResult.Failed
        assertTrue(failed.reason.startsWith("Update download failed:"))
    }

    @Test
    fun customUserAgentIsSent() {
        val target = File(tempDir, "file.bin")
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/file.bin"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/file.bin",
                    targetFile = target,
                    urlValidator = { url -> url.startsWith("$BASE_URL/") },
                    connectionFactory = { fake },
                    userAgent = "TeleFlip browser",
                ),
            )
        assertTrue(result is UpdateDownloadResult.Success)
        assertEquals("TeleFlip browser", fake.getRequestProperty("User-Agent"))
    }

    @Test
    fun rejectsUntrustedUrlByDefault() {
        val target = File(tempDir, "update.apk")
        val factoryCalls = AtomicInteger(0)
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/apk",
                    targetFile = target,
                    onProgress = {},
                    connectionFactory = {
                        factoryCalls.incrementAndGet()
                        FakeHttpURLConnection(it, 200, 0L, ByteArray(0))
                    },
                ),
            )
        val failed = result as UpdateDownloadResult.Failed
        assertTrue(failed.reason.contains("trusted host"))
        assertEquals(0, factoryCalls.get())
        assertTrue(!target.exists())
    }

    @Test
    fun downloadsWithUnknownTotal() {
        val target = File(tempDir, "update.apk")
        val progress = mutableListOf<UpdateDownloadProgress>()
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = -1L,
                body = content,
            )
        val result = download(target, progress, connection = fake)
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertEquals(0L, success.totalBytes)
        assertTrue(content.contentEquals(target.readBytes()))
        assertTrue(progress.isNotEmpty())
        assertTrue(progress.all { it.totalBytes == 0L })
    }

    @Test
    fun treatsRangeNotSatisfiableAsComplete() {
        val target = File(tempDir, "update.apk")
        val oversized = content + ByteArray(EXTRA_BYTES)
        target.writeBytes(oversized)
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = 416,
                length = -1L,
                body = ByteArray(0),
            )
        val result = download(target, connection = fake)
        val success = result as UpdateDownloadResult.Success
        assertEquals(oversized.size.toLong(), success.bytesDownloaded)
        assertEquals(oversized.size.toLong(), success.totalBytes)
    }

    @Test
    fun followsRedirectToSameHost() {
        val target = File(tempDir, "update.apk")
        // The stub's URL is the post-redirect URL: same test host.
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake)
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
    }

    @Test
    fun rejectsRedirectToUntrustedHost() {
        val target = File(tempDir, "update.apk")
        // The stub's URL is the post-redirect URL: an untrusted host.
        val fake =
            FakeHttpURLConnection(
                url = URL("https://evil.example/x.apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake)
        val failed = result as UpdateDownloadResult.Failed
        assertTrue(failed.reason.contains("untrusted host"))
        assertTrue(!target.exists())
    }

    @Test
    fun acceptsRedirectToReleaseAssetsHost() {
        val target = File(tempDir, "update.apk")
        // The stub's URL is the post-redirect URL: GitHub's
        // releases/download link 302-redirects to this host, so the
        // default trust rule must accept it or no real release asset
        // could ever download.
        val fake =
            FakeHttpURLConnection(
                url = URL("https://release-assets.githubusercontent.com/abc/TeleFlip-1.0.8.apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.8/TeleFlip-1.0.8.apk",
                    targetFile = target,
                    onProgress = {},
                    connectionFactory = { fake },
                ),
            )
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
    }

    @Test
    fun shortStreamReturnsIncompleteAndKeepsPartial() {
        val target = File(tempDir, "update.apk")
        // The server advertises the full length, then the stream ends
        // early: a truncated download must never look like a success
        // the SHA-256 gate would then delete.
        val shortBody = content.copyOfRange(0, PARTIAL_SIZE)
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = shortBody,
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        val incomplete = result as UpdateDownloadResult.Incomplete
        assertTrue(incomplete.reason.contains("stopped short"))
        assertEquals(PARTIAL_SIZE.toLong(), target.length())
        assertTrue(shortBody.contentEquals(target.readBytes()))
        // The identity record was written when the download started,
        // so the next attempt can resume this partial.
        assertTrue(UpdateDownloader.identityFileFor(target).exists())
    }

    @Test
    fun stalePartialWithoutIdentityIsDiscarded() {
        val target = File(tempDir, "update.apk")
        // A partial left by an older build carries no identity
        // record: resuming it would splice old bytes onto the new
        // APK, so it is discarded and the download starts from zero.
        target.writeBytes(content.copyOfRange(0, PARTIAL_SIZE))
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertNull(fake.getRequestProperty("Range"))
        assertEquals(
            "$BASE_URL/apk\n$SHA_HEX\n$FILE_SIZE",
            UpdateDownloader.identityFileFor(target).readText(),
        )
    }

    @Test
    fun partialWithMismatchedIdentityIsDiscarded() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(content.copyOfRange(0, PARTIAL_SIZE))
        UpdateDownloader.identityFileFor(target).writeText(
            "$BASE_URL/apk\n${"0".repeat(64)}\n$FILE_SIZE",
        )
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertNull(fake.getRequestProperty("Range"))
    }

    @Test
    fun partialWithMatchingIdentityResumes() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(content.copyOfRange(0, PARTIAL_SIZE))
        UpdateDownloader.identityFileFor(target).writeText(
            "$BASE_URL/apk\n$SHA_HEX\n$FILE_SIZE",
        )
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_PARTIAL,
                length = (FILE_SIZE - PARTIAL_SIZE).toLong(),
                body = content.copyOfRange(PARTIAL_SIZE, FILE_SIZE),
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertEquals("bytes=$PARTIAL_SIZE-", fake.getRequestProperty("Range"))
    }

    @Test
    fun oversizedPartialIsDiscarded() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(content + ByteArray(EXTRA_BYTES))
        UpdateDownloader.identityFileFor(target).writeText(
            "$BASE_URL/apk\n$SHA_HEX\n$FILE_SIZE",
        )
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        val success = result as UpdateDownloadResult.Success
        assertEquals(FILE_SIZE.toLong(), success.bytesDownloaded)
        assertTrue(content.contentEquals(target.readBytes()))
        assertNull(fake.getRequestProperty("Range"))
    }

    @Test
    fun rangeNotSatisfiableShortOfExpectedSizeIsIncomplete() {
        val target = File(tempDir, "update.apk")
        target.writeBytes(content.copyOfRange(0, PARTIAL_SIZE))
        UpdateDownloader.identityFileFor(target).writeText(
            "$BASE_URL/apk\n$SHA_HEX\n$FILE_SIZE",
        )
        val fake =
            FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = 416,
                length = -1L,
                body = ByteArray(0),
            )
        val result = download(target, connection = fake, expected = expectedInfo())
        assertTrue(result is UpdateDownloadResult.Incomplete)
        assertEquals(PARTIAL_SIZE.toLong(), target.length())
    }

    @Test
    fun cancelledBeforeStartWritesNothing() {
        val target = File(tempDir, "update.apk")
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/apk",
                    targetFile = target,
                    onProgress = {},
                    isCancelled = { true },
                    urlValidator = { url -> url.startsWith("$BASE_URL/") },
                    connectionFactory = {
                        FakeHttpURLConnection(it, 200, FILE_SIZE.toLong(), content)
                    },
                ),
            )
        assertTrue(result is UpdateDownloadResult.Cancelled)
        assertTrue(!target.exists())
    }

    @Test
    fun cancelledMidStreamKeepsPartialFile() {
        val target = File(tempDir, "update.apk")
        // Cancel the moment the first progress emission lands: the
        // copy loop stops at its next check, so exactly one 8 KB
        // chunk is on disk — the partial a later attempt resumes.
        val cancel = AtomicBoolean(false)
        val progress = mutableListOf<UpdateDownloadProgress>()
        val result =
            UpdateDownloader.download(
                DownloadRequest(
                    url = "$BASE_URL/apk",
                    targetFile = target,
                    onProgress = {
                        progress.add(it)
                        cancel.set(true)
                    },
                    isCancelled = { cancel.get() },
                    urlValidator = { url -> url.startsWith("$BASE_URL/") },
                    connectionFactory = {
                        FakeHttpURLConnection(it, 200, FILE_SIZE.toLong(), content)
                    },
                ),
            )
        assertTrue(result is UpdateDownloadResult.Cancelled)
        assertTrue(target.exists())
        assertEquals(8192L, target.length())
        assertTrue(content.copyOfRange(0, 8192).contentEquals(target.readBytes()))
        assertTrue(progress.isNotEmpty())
        // No terminal 100% emission: the dialog is already gone.
        assertTrue(progress.none { it.downloadedBytes == FILE_SIZE.toLong() })
    }

    private fun expectedInfo(): UpdateInfo =
        UpdateInfo(
            versionCode = 8,
            versionName = "1.0.8",
            apkUrl = "$BASE_URL/apk",
            sha256 = SHA_HEX,
            sizeBytes = FILE_SIZE.toLong(),
        )

    private fun download(
        target: File,
        progress: MutableList<UpdateDownloadProgress> = mutableListOf(),
        connection: FakeHttpURLConnection? = null,
        expected: UpdateInfo? = null,
    ): UpdateDownloadResult {
        val fake =
            connection ?: FakeHttpURLConnection(
                url = URL("$BASE_URL/apk"),
                code = HttpURLConnection.HTTP_OK,
                length = FILE_SIZE.toLong(),
                body = content,
            )
        return UpdateDownloader.download(
            DownloadRequest(
                url = "$BASE_URL/apk",
                targetFile = target,
                onProgress = { progress.add(it) },
                urlValidator = { url -> url.startsWith("$BASE_URL/") },
                connectionFactory = { fake },
                expected = expected,
            ),
        )
    }

    /**
     * Canned connection: status, length and body are fixed; [connect]
     * and [disconnect] are no-ops. The URL given is the post-redirect
     * URL, which is what the downloader's final-host check reads.
     */
    private class FakeHttpURLConnection(
        url: URL,
        private val code: Int,
        private val length: Long,
        private val body: ByteArray,
    ) : HttpURLConnection(url) {
        override fun connect() = Unit

        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int = code

        override fun getContentLengthLong(): Long = length

        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
    }

    private companion object {
        /** Opaque test URL base; no connection is ever opened to it. */
        const val BASE_URL = "http://127.0.0.1:18772"
        const val FILE_SIZE = 100_000
        const val PARTIAL_SIZE = 40_000
        const val EXTRA_BYTES = 100
        const val SHA_HEX = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2"
    }
}
