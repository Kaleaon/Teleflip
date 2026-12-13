// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import com.teleflip.app.telegram.DownloadProgressFormatter

/*
 * Self-update dialog copy (1.0.7, Phase 1.0.7 spec §2 / §4).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit testable
 * off-Gradle. It maps every UpdateState the UpdateManager can report —
 * plus the install-not-allowed prompt — to the title, message, detail
 * line, progress and softkey labels the UpdateDialog renders. The
 * dialog itself (ui/UpdateDialog.kt) owns the Android half: the views,
 * the softkey wiring and the PackageManager check. All copy is plain
 * language, never a stack trace; the size and progress labels reuse
 * the 1.0.6c DownloadProgressFormatter shape ("X of Y · Z%") so the
 * dialog matches the download rows Joe already sees.
 */

/** Everything the UpdateDialog renders for one flow state. */
data class UpdateDialogContent(
    val title: String,
    val message: String,
    val detail: String? = null,
    val progressPercent: Int? = null,
    val showProgressBar: Boolean = false,
    val leftLabel: String = "",
    val centerLabel: String = "",
    val rightLabel: String = "Close",
)

/**
 * Plain-language copy for the self-update dialog, one entry per
 * [UpdateState] the manager reports.
 *
 * The prompt shows the version and the download size when update.json
 * states one; the progress state reuses the 1.0.6c "X of Y · Z%" label
 * (bytes only while the total is unknown); errors show the manager's
 * plain-language reason verbatim. The install-not-allowed prompt is a
 * separate entry because it is not a manager state — the dialog shows
 * it when the system reports installs are not allowed yet, and the
 * left key deep-links Joe once to the per-app unknown-sources toggle.
 */
object UpdateDialogText {
    /** Copy for one manager state. */
    fun forState(state: UpdateState): UpdateDialogContent =
        when (state) {
            UpdateState.Idle, UpdateState.Checking ->
                UpdateDialogContent(
                    title = "Checking for updates",
                    message = "Contacting the update server…",
                    showProgressBar = true,
                    rightLabel = "Later",
                )
            is UpdateState.UpdateAvailable ->
                UpdateDialogContent(
                    title = "Update available",
                    message = "TeleFlip ${state.info.versionName} is ready to download.",
                    detail =
                        state.info.sizeBytes?.let { size ->
                            "Download size: ${DownloadProgressFormatter.formatBytes(size)}"
                        },
                    leftLabel = "Download",
                    centerLabel = "Download",
                    rightLabel = "Later",
                )
            UpdateState.UpToDate ->
                UpdateDialogContent(
                    title = "You're up to date",
                    message = "TeleFlip is on the latest version.",
                )
            is UpdateState.Downloading ->
                UpdateDialogContent(
                    title = "Downloading update",
                    message =
                        DownloadProgressFormatter.formatDownloadLabel(
                            state.progress.downloadedBytes,
                            state.progress.totalBytes,
                        ),
                    progressPercent =
                        DownloadProgressFormatter.percentOf(
                            state.progress.downloadedBytes,
                            state.progress.totalBytes,
                        ),
                    showProgressBar = true,
                    // RSK / Back cancels the download (1.0.7 bug (c)):
                    // the partial file is kept, so tapping Download
                    // again resumes it instead of starting over.
                    rightLabel = "Cancel",
                )
            UpdateState.Verifying ->
                UpdateDialogContent(
                    title = "Checking update",
                    message = "Verifying the download…",
                    showProgressBar = true,
                    rightLabel = "Cancel",
                )
            is UpdateState.ReadyToInstall ->
                UpdateDialogContent(
                    title = "Update ready",
                    message = "TeleFlip ${state.info.versionName} downloaded and verified. Install now?",
                    leftLabel = "Install",
                    centerLabel = "Install",
                    rightLabel = "Later",
                )
            UpdateState.Installing ->
                UpdateDialogContent(
                    title = "Installing update",
                    message = "The installer is open — follow the prompts to finish.",
                )
            is UpdateState.Cancelled -> forCancelled(state)
            is UpdateState.Error -> forError(state)
        }

    private fun forCancelled(state: UpdateState.Cancelled): UpdateDialogContent {
        val label = if (state.info != null) "Resume" else ""
        val message =
            if (state.info != null) {
                "The download was cancelled. What already downloaded is kept — tap Resume to resume the download."
            } else {
                "The download was cancelled. What already downloaded is kept — check for updates again to resume it."
            }
        return UpdateDialogContent(
            title = "Download cancelled",
            message = message,
            leftLabel = label,
            centerLabel = label,
        )
    }

    private fun forError(state: UpdateState.Error): UpdateDialogContent {
        val label = if (state.info != null) "Retry" else ""
        return UpdateDialogContent(
            title = "Update failed",
            message = state.reason,
            leftLabel = label,
            centerLabel = label,
        )
    }

    /** Copy for the one-time unknown-sources prompt (not a manager state). */
    fun forInstallNotAllowed(): UpdateDialogContent =
        UpdateDialogContent(
            title = "Allow installs",
            message = "TeleFlip needs permission to install updates. Open settings once to allow it.",
            leftLabel = "Open settings",
            rightLabel = "Later",
        )
}
