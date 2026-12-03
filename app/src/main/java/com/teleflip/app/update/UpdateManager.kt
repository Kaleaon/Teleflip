package com.teleflip.app.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/*
 * Self-update orchestration (1.0.7, Phase 1.0.7 spec §2 / §4).
 *
 * Pure Kotlin + java.net/java.io only, except for two Android seams
 * passed in by the caller: the signer check (PackageManager) and the
 * install intent. That keeps the whole check → download → verify →
 * install flow plain-JUnit testable off-Gradle; the Android
 * implementations of the seams land with the dialog / wiring step.
 *
 * Flow: checkForUpdates() fetches update.json and compares
 * versionCode; downloadUpdate() pulls the APK (Range resume via
 * UpdateDownloader), then gates the install on BOTH the SHA-256
 * match and the signer match — either failing deletes the file and
 * reports plainly, never offers install. installUpdate() hands the
 * verified file to the system installer through the seam.
 *
 * Nothing here touches the UI or a thread: the caller (dialog or
 * worker) runs these on a background thread and renders the
 * UpdateState values. No auto-download, no auto-install — the user
 * always taps Download, then Install.
 */

/** Every state the update flow can be in; the dialog renders these. */
sealed interface UpdateState {
    /** Nothing started yet. */
    data object Idle : UpdateState

    /** update.json is being fetched. */
    data object Checking : UpdateState

    /** A newer version exists; the user may tap Download or Later. */
    data class UpdateAvailable(
        val info: UpdateInfo,
    ) : UpdateState

    /** The installed version is current. */
    data object UpToDate : UpdateState

    /** The APK is downloading; progress is the 1.0.6c shape. */
    data class Downloading(
        val progress: UpdateDownloadProgress,
    ) : UpdateState

    /** The download finished; SHA-256 / signer gates are running. */
    data object Verifying : UpdateState

    /** The APK passed both gates and is ready for the installer. */
    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkFile: File,
    ) : UpdateState

    /** The system installer was opened. */
    data object Installing : UpdateState

    /**
     * The download was cancelled (Back / Cancel in the dialog) before
     * it finished. The partial file is kept for Range resume, and no
     * verify gate ran on it — a cancelled download is never offered
     * for install and never reported as an error.
     */
    data object Cancelled : UpdateState

    /** Plain-language reason, safe to show Joe. Never a stack trace. */
    data class Error(
        val reason: String,
    ) : UpdateState
}

/**
 * Android seam: true when the APK file's signer matches the installed
 * app's signer (PackageManager). Implemented with the Android wiring;
 * a fake stands in for it in plain-JUnit tests.
 */
fun interface UpdateSignerChecker {
    fun signaturesMatch(apkFile: File): Boolean
}

/**
 * Android seam: opens the system installer for the APK file
 * (ACTION_VIEW + FileProvider URI); true when it launched.
 * Implemented with the Android wiring; a fake stands in for it
 * in plain-JUnit tests.
 */
fun interface UpdateInstaller {
    fun install(apkFile: File): Boolean
}

/**
 * Runs the self-update flow: check, download, verify, install.
 *
 * `fetcher`, `downloader` and `shaVerifier` default to the real
 * implementations and exist as parameters only so plain-JUnit tests
 * can substitute fakes — JVM-originated localhost TCP is intercepted
 * in this VM's sandbox, so tests cannot run against a live server.
 * `signerChecker` and `installer` have no pure default: they need
 * PackageManager / an Activity, so the Android caller supplies them.
 *
 * Cancellation: `downloadUpdate` takes `isCancelled`, checked before
 * the download starts, inside the downloader's copy loop, and again
 * between the two verify gates. A cancelled download returns
 * [UpdateState.Cancelled], keeps the partial file for Range resume,
 * and never runs a verify gate on a partial file.
 */
class UpdateManager(
    private val currentVersionCode: Int,
    private val signerChecker: UpdateSignerChecker,
    private val installer: UpdateInstaller,
    private val updateJsonUrl: String = UpdateCheck.UPDATE_JSON_URL,
    private val fetcher: (String) -> String = ::fetchUpdateJsonText,
    private val downloader: (
        String,
        File,
        (UpdateDownloadProgress) -> Unit,
        () -> Boolean,
    ) -> UpdateDownloadResult =
        { url, file, onProgress, isCancelled ->
            UpdateDownloader.download(url, file, onProgress, isCancelled = isCancelled)
        },
    private val shaVerifier: (File, String) -> Boolean = UpdateVerifier::verifySha256,
) {
    /**
     * Fetches update.json and compares its versionCode with the
     * installed one. Returns [UpdateState.UpdateAvailable],
     * [UpdateState.UpToDate], or [UpdateState.Error] on a network
     * failure or an unreadable update list.
     */
    fun checkForUpdates(): UpdateState {
        val json =
            try {
                fetcher(updateJsonUrl)
            } catch (e: IOException) {
                return UpdateState.Error(NO_CONNECTION_ERROR)
            }
        val info =
            try {
                UpdateCheck.parseUpdateJson(json)
            } catch (e: UpdateCheckException) {
                return UpdateState.Error("Could not check for updates — the update list was unreadable")
            }
        return if (UpdateCheck.isUpdateAvailable(info, currentVersionCode)) {
            UpdateState.UpdateAvailable(info)
        } else {
            UpdateState.UpToDate
        }
    }

    /**
     * Downloads `info`'s APK into `targetFile`, then runs both gates.
     * Progress is reported through `onState` as
     * [UpdateState.Downloading], then [UpdateState.Verifying].
     * A download failure keeps the partial file for the next attempt
     * (Range resume); a SHA-256 or signer failure deletes the file
     * and returns [UpdateState.Error] — never an install offer.
     * A cancelled download returns [UpdateState.Cancelled]: the
     * partial file is kept for resume and neither gate runs on it.
     */
    fun downloadUpdate(
        info: UpdateInfo,
        targetFile: File,
        isCancelled: () -> Boolean = { false },
        onState: (UpdateState) -> Unit = {},
    ): UpdateState {
        val result =
            downloader(info.apkUrl, targetFile, { progress ->
                onState(UpdateState.Downloading(progress))
            }, isCancelled)
        if (result is UpdateDownloadResult.Cancelled) {
            return UpdateState.Cancelled
        }
        val failure = result as? UpdateDownloadResult.Failed
        if (failure != null) {
            return UpdateState.Error(failure.reason)
        }
        // Cancelled after the last byte landed but before verify: do
        // not spend the gates on a file Joe has already walked away
        // from — the partial stays, resume picks it up next time.
        if (isCancelled()) {
            return UpdateState.Cancelled
        }
        onState(UpdateState.Verifying)
        if (!shaVerifier(targetFile, info.sha256)) {
            targetFile.delete()
            return UpdateState.Error("The downloaded update did not match its checksum, so it was deleted")
        }
        if (isCancelled()) {
            return UpdateState.Cancelled
        }
        if (!signerChecker.signaturesMatch(targetFile)) {
            targetFile.delete()
            return UpdateState.Error("The downloaded update is not signed by TeleFlip, so it was deleted")
        }
        return UpdateState.ReadyToInstall(info, targetFile)
    }

    /**
     * Opens the system installer for a verified APK file. Returns
     * [UpdateState.Installing] when the installer launched, or
     * [UpdateState.Error] when it could not be opened.
     */
    fun installUpdate(apkFile: File): UpdateState =
        if (installer.install(apkFile)) {
            UpdateState.Installing
        } else {
            UpdateState.Error("Could not open the installer")
        }

    companion object {
        /**
         * Reason for a check that failed before any response arrived
         * (transient: worth retrying). The daily worker retries on
         * exactly this reason ([UpdateCheckPolicy]).
         */
        const val NO_CONNECTION_ERROR = "Could not check for updates — no connection"

        /** File name of the downloaded update APK under filesDir/update/. */
        const val UPDATE_FILE_NAME = "teleflip-update.apk"

        /** Where a downloaded update APK lives (FileProvider can share it). */
        fun targetFile(filesDir: File): File = File(filesDir, "update/$UPDATE_FILE_NAME")

        /** Deletes any stale downloaded update (BootReceiver calls this on MY_PACKAGE_REPLACED). */
        fun deleteStaleUpdate(filesDir: File) {
            targetFile(filesDir).delete()
        }
    }
}

/**
 * Plain-HTTPS GET of update.json. Same timeouts as the downloader
 * (spec §2); a non-200 response is an [IOException] the manager
 * turns into a plain-language error.
 */
internal fun fetchUpdateJsonText(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = UpdateDownloader.CONNECT_TIMEOUT_MS
    connection.readTimeout = UpdateDownloader.READ_TIMEOUT_MS
    connection.requestMethod = "GET"
    connection.setRequestProperty("User-Agent", "TeleFlip self-update")
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("Update server returned HTTP ${connection.responseCode}")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
