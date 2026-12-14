// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plain-JUnit tests for [UpdateManager] with faked seams.
 *
 * The fetcher, downloader and SHA verifier are substituted because
 * JVM-originated localhost TCP is intercepted in this VM's sandbox,
 * so no test can fetch from a live server here; the signer checker
 * and installer are Android seams with no pure implementation yet,
 * so fakes stand in for them too. The production defaults are the
 * real UpdateCheck / UpdateDownloader / UpdateVerifier code, and the
 * Android wiring supplies the real seams in a later step.
 */
class UpdateManagerTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("update-manager-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun manager(
        currentVersionCode: Int = CURRENT_VERSION,
        json: String = UPDATE_JSON_NEWER,
        fetcherThrows: Boolean = false,
        downloader: (
            UpdateInfo,
            File,
            (UpdateDownloadProgress) -> Unit,
            () -> Boolean,
        ) -> UpdateDownloadResult =
            fakeDownloaderSuccess,
        gates: GateResults = GateResults(),
        probe: GateProbe = GateProbe(),
        retrySleeper: (Long) -> Unit = {},
    ): UpdateManager {
        val fetcher: (String) -> String = { url ->
            assertEquals(UpdateCheck.UPDATE_JSON_URL, url)
            if (fetcherThrows) throw IOException("no connection")
            json
        }
        return UpdateManager(
            currentVersionCode = currentVersionCode,
            signerChecker =
                UpdateSignerChecker {
                    probe.signerCalls.incrementAndGet()
                    gates.signerOk
                },
            installer = UpdateInstaller { gates.installerOk },
            fetcher = fetcher,
            downloader = downloader,
            shaVerifier = { _, _ ->
                probe.shaCalls.incrementAndGet()
                probe.onShaVerify?.invoke()
                gates.shaOk
            },
            retrySleeper = retrySleeper,
        )
    }

    /** One switch per verify/install gate the fake seams can fail. */
    private data class GateResults(
        val shaOk: Boolean = true,
        val signerOk: Boolean = true,
        val installerOk: Boolean = true,
    )

    /**
     * Counts how often each verify gate ran, with a hook that fires
     * when the SHA gate runs — the cancel tests use it to flip the
     * cancellation flag between the two gates.
     */
    private class GateProbe {
        val shaCalls = AtomicInteger(0)
        val signerCalls = AtomicInteger(0)
        var onShaVerify: (() -> Unit)? = null
    }

    private val fakeDownloaderSuccess:
        (
            UpdateInfo,
            File,
            (UpdateDownloadProgress) -> Unit,
            () -> Boolean,
        ) -> UpdateDownloadResult =
        { info, target, onProgress, _ ->
            assertTrue(UpdateCheck.isAllowedApkUrl(info.apkUrl))
            target.parentFile?.mkdirs()
            target.writeBytes(APK_BYTES)
            onProgress(UpdateDownloadProgress(APK_BYTES.size.toLong(), APK_BYTES.size.toLong()))
            UpdateDownloadResult.Success(APK_BYTES.size.toLong(), APK_BYTES.size.toLong())
        }

    private fun fakeDownloaderFailed(reason: String): (
        UpdateInfo,
        File,
        (UpdateDownloadProgress) -> Unit,
        () -> Boolean,
    ) -> UpdateDownloadResult =
        { _, target, _, _ ->
            target.parentFile?.mkdirs()
            target.writeBytes(PARTIAL_BYTES)
            UpdateDownloadResult.Failed(reason)
        }

    private fun fakeDownloaderCancelled(): (
        UpdateInfo,
        File,
        (UpdateDownloadProgress) -> Unit,
        () -> Boolean,
    ) -> UpdateDownloadResult =
        { _, target, _, _ ->
            target.parentFile?.mkdirs()
            target.writeBytes(PARTIAL_BYTES)
            UpdateDownloadResult.Cancelled
        }

    /**
     * Fails `failures` times with the given transient result, then
     * downloads the full APK: the retry loop's happy path.
     */
    private fun fakeDownloaderFlaky(
        failures: Int,
        calls: AtomicInteger,
        transient: (String) -> UpdateDownloadResult,
    ): (
        UpdateInfo,
        File,
        (UpdateDownloadProgress) -> Unit,
        () -> Boolean,
    ) -> UpdateDownloadResult =
        { info, target, onProgress, _ ->
            assertTrue(UpdateCheck.isAllowedApkUrl(info.apkUrl))
            calls.incrementAndGet()
            target.parentFile?.mkdirs()
            if (calls.get() <= failures) {
                target.writeBytes(PARTIAL_BYTES)
                transient("flaky connection")
            } else {
                target.writeBytes(APK_BYTES)
                onProgress(UpdateDownloadProgress(APK_BYTES.size.toLong(), APK_BYTES.size.toLong()))
                UpdateDownloadResult.Success(APK_BYTES.size.toLong(), APK_BYTES.size.toLong())
            }
        }

    @Test
    fun checkReturnsAvailableWhenNewer() {
        val state = manager().checkForUpdates()
        val available = state as UpdateState.UpdateAvailable
        assertEquals(NEWER_VERSION, available.info.versionCode)
        assertEquals("1.0.7", available.info.versionName)
    }

    @Test
    fun checkReturnsUpToDateWhenEqual() {
        val state = manager(currentVersionCode = NEWER_VERSION).checkForUpdates()
        assertEquals(UpdateState.UpToDate, state)
    }

    @Test
    fun checkReturnsUpToDateWhenOlder() {
        val state = manager(currentVersionCode = NEWER_VERSION + 1).checkForUpdates()
        assertEquals(UpdateState.UpToDate, state)
    }

    @Test
    fun checkReturnsErrorOnMalformedJson() {
        val state = manager(json = "{not json").checkForUpdates()
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("update list was unreadable"))
        assertNull(error.info)
    }

    @Test
    fun checkReturnsErrorOnNetworkFailure() {
        val state = manager(fetcherThrows = true).checkForUpdates()
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("no connection"))
        assertNull(error.info)
    }

    @Test
    fun downloadReturnsReadyToInstall() {
        val states = mutableListOf<UpdateState>()
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state = manager().downloadUpdate(info, target) { states.add(it) }
        val ready = state as UpdateState.ReadyToInstall
        assertEquals(info, ready.info)
        assertEquals(target, ready.apkFile)
        assertTrue(target.exists())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
        assertTrue(states.any { it is UpdateState.Downloading })
        assertTrue(states.contains(UpdateState.Verifying))
    }

    @Test
    fun downloadDeletesFileOnShaMismatch() {
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state = manager(gates = GateResults(shaOk = false)).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("checksum"))
        assertNull(error.info)
        assertFalse(target.exists())
    }

    @Test
    fun downloadDeletesFileOnSignerMismatch() {
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state = manager(gates = GateResults(signerOk = false)).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("not signed by TeleFlip"))
        assertNull(error.info)
        assertFalse(target.exists())
    }

    @Test
    fun downloadKeepsPartialFileOnDownloadFailure() {
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(downloader = fakeDownloaderFailed("Update download failed: network error"))
                .downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("network error"))
        assertEquals(info, error.info)
        assertTrue(target.exists())
        assertTrue(PARTIAL_BYTES.contentEquals(target.readBytes()))
    }

    @Test
    fun downloadRetriesFailedAttemptsThenSucceeds() {
        val calls = AtomicInteger(0)
        val sleeps = AtomicInteger(0)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader =
                    fakeDownloaderFlaky(
                        failures = 2,
                        calls = calls,
                        transient = { reason -> UpdateDownloadResult.Failed("Update download failed: $reason") },
                    ),
                retrySleeper = { sleeps.incrementAndGet() },
            ).downloadUpdate(info, target)
        assertTrue(state is UpdateState.ReadyToInstall)
        assertEquals(3, calls.get())
        assertEquals(2, sleeps.get())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
    }

    @Test
    fun downloadRetriesIncompleteAttemptsThenSucceeds() {
        val calls = AtomicInteger(0)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader =
                    fakeDownloaderFlaky(
                        failures = 2,
                        calls = calls,
                        transient = { reason -> UpdateDownloadResult.Incomplete(reason) },
                    ),
            ).downloadUpdate(info, target)
        assertTrue(state is UpdateState.ReadyToInstall)
        assertEquals(3, calls.get())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
    }

    @Test
    fun downloadReturnsErrorAfterRetriesExhaustedAndKeepsPartial() {
        val calls = AtomicInteger(0)
        val sleeps = AtomicInteger(0)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader =
                    fakeDownloaderFlaky(
                        failures = 99,
                        calls = calls,
                        transient = { reason -> UpdateDownloadResult.Failed("Update download failed: $reason") },
                    ),
                retrySleeper = { sleeps.incrementAndGet() },
            ).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("flaky connection"))
        assertEquals(info, error.info)
        assertEquals(UpdateManager.MAX_DOWNLOAD_ATTEMPTS, calls.get())
        assertEquals(UpdateManager.MAX_DOWNLOAD_ATTEMPTS - 1, sleeps.get())
        // The partial is kept: the next tap resumes it instead of
        // starting over.
        assertTrue(target.exists())
        assertTrue(PARTIAL_BYTES.contentEquals(target.readBytes()))
    }

    @Test
    fun downloadReturnsIncompleteErrorAfterRetriesExhausted() {
        val calls = AtomicInteger(0)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader =
                    fakeDownloaderFlaky(
                        failures = 99,
                        calls = calls,
                        transient = { reason -> UpdateDownloadResult.Incomplete(reason) },
                    ),
            ).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("did not finish"))
        assertTrue(error.reason.contains("Retry"))
        assertEquals(info, error.info)
        assertEquals(UpdateManager.MAX_DOWNLOAD_ATTEMPTS, calls.get())
        assertTrue(target.exists())
        assertTrue(PARTIAL_BYTES.contentEquals(target.readBytes()))
    }

    @Test
    fun downloadDoesNotRetryCancelled() {
        val calls = AtomicInteger(0)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader = { _, file, _, _ ->
                    calls.incrementAndGet()
                    file.parentFile?.mkdirs()
                    file.writeBytes(PARTIAL_BYTES)
                    UpdateDownloadResult.Cancelled
                },
            ).downloadUpdate(info, target)
        assertEquals(UpdateState.Cancelled(info), state)
        assertEquals(1, calls.get())
        assertTrue(target.exists())
    }

    @Test
    fun downloadKeepsShortFileOnShaMismatch() {
        val probe = GateProbe()
        val target = File(tempDir, "teleflip-update.apk")
        // update.json says 2048 bytes; the downloader delivered only
        // 1024. The file is short, not wrong: it must be kept for
        // resume, never deleted for failing a hash it could not pass.
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER_SHORT)
        val state =
            manager(
                gates = GateResults(shaOk = false),
                probe = probe,
            ).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("did not finish"))
        assertTrue(error.reason.contains("Retry"))
        assertEquals(info, error.info)
        assertTrue(target.exists())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
        assertEquals(0, probe.shaCalls.get())
    }

    @Test
    fun downloadDeletesFileOnShaMismatchWhenSizeMatches() {
        val probe = GateProbe()
        val target = File(tempDir, "teleflip-update.apk")
        // The full 1024 bytes arrived and still fail the hash: the
        // bytes are genuinely wrong, so the file is deleted.
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER_SIZED)
        val state =
            manager(
                gates = GateResults(shaOk = false),
                probe = probe,
            ).downloadUpdate(info, target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("checksum"))
        assertNull(error.info)
        assertFalse(target.exists())
        assertEquals(1, probe.shaCalls.get())
    }

    @Test
    fun downloadReturnsCancelledAndSkipsGates() {
        val probe = GateProbe()
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(
                downloader = fakeDownloaderCancelled(),
                probe = probe,
            ).downloadUpdate(info, target)
        assertEquals(UpdateState.Cancelled(info), state)
        // The partial file is kept for Range resume, and neither gate
        // ran on it — a cancelled download is never verified.
        assertTrue(target.exists())
        assertTrue(PARTIAL_BYTES.contentEquals(target.readBytes()))
        assertEquals(0, probe.shaCalls.get())
        assertEquals(0, probe.signerCalls.get())
    }

    @Test
    fun downloadReturnsCancelledWhenCancelledAfterDownload() {
        val probe = GateProbe()
        val cancel = AtomicBoolean(true)
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(probe = probe)
                .downloadUpdate(info, target, isCancelled = { cancel.get() })
        assertEquals(UpdateState.Cancelled(info), state)
        // The full file stays (resume finds it complete); the gates
        // never ran because Joe had already walked away.
        assertTrue(target.exists())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
        assertEquals(0, probe.shaCalls.get())
        assertEquals(0, probe.signerCalls.get())
    }

    @Test
    fun downloadReturnsCancelledBetweenShaAndSignerGates() {
        val probe = GateProbe()
        val cancel = AtomicBoolean(false)
        probe.onShaVerify = { cancel.set(true) }
        val target = File(tempDir, "teleflip-update.apk")
        val info = UpdateCheck.parseUpdateJson(UPDATE_JSON_NEWER)
        val state =
            manager(probe = probe)
                .downloadUpdate(info, target, isCancelled = { cancel.get() })
        assertEquals(UpdateState.Cancelled(info), state)
        // SHA passed, so the file is complete and is NOT deleted; the
        // signer gate never ran.
        assertTrue(target.exists())
        assertTrue(APK_BYTES.contentEquals(target.readBytes()))
        assertEquals(0, probe.signerCalls.get())
    }

    @Test
    fun installReturnsInstallingWhenLaunched() {
        val target = File(tempDir, "teleflip-update.apk")
        val state = manager().installUpdate(target)
        assertEquals(UpdateState.Installing, state)
    }

    @Test
    fun installReturnsErrorWhenNotLaunched() {
        val target = File(tempDir, "teleflip-update.apk")
        val state = manager(gates = GateResults(installerOk = false)).installUpdate(target)
        val error = state as UpdateState.Error
        assertTrue(error.reason.contains("Could not open the installer"))
        assertNull(error.info)
    }

    @Test
    fun targetFileLivesUnderFilesDirUpdate() {
        val filesDir = File(tempDir, "files")
        assertEquals(
            File(filesDir, "update/teleflip-update.apk"),
            UpdateManager.targetFile(filesDir),
        )
    }

    @Test
    fun deleteStaleUpdateRemovesDownloadedApk() {
        val filesDir = File(tempDir, "files")
        val target = UpdateManager.targetFile(filesDir)
        target.parentFile?.mkdirs()
        target.writeBytes(APK_BYTES)
        UpdateManager.deleteStaleUpdate(filesDir)
        assertFalse(target.exists())
    }

    companion object {
        private const val CURRENT_VERSION = 7
        private const val NEWER_VERSION = 8
        private const val SHA_HEX = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2"
        private const val UPDATE_JSON_NEWER =
            "{\"versionCode\": 8, \"versionName\": \"1.0.7\", " +
                "\"apkUrl\": \"https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk\", " +
                "\"sha256\": \"$SHA_HEX\"}"
        private const val UPDATE_JSON_NEWER_SIZED =
            "{\"versionCode\": 8, \"versionName\": \"1.0.7\", " +
                "\"apkUrl\": \"https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk\", " +
                "\"sha256\": \"$SHA_HEX\", \"sizeBytes\": 1024}"
        private const val UPDATE_JSON_NEWER_SHORT =
            "{\"versionCode\": 8, \"versionName\": \"1.0.7\", " +
                "\"apkUrl\": \"https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk\", " +
                "\"sha256\": \"$SHA_HEX\", \"sizeBytes\": 2048}"
        private val APK_BYTES = ByteArray(1024) { (it % 251).toByte() }
        private val PARTIAL_BYTES = ByteArray(256) { (it % 251).toByte() }
    }
}
