// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.DownloadManagerPolicy
import com.teleflip.app.telegram.TelegramManager

/**
 * Download manager (parity queue B8, Dec 10 2026): every active
 * download in one D-pad list, reachable from Settings, instead of
 * progress that only showed on the message row that started it.
 * Selecting a row offers pause/resume and cancel; the list also
 * carries cancel-all. Names come from the loaded messages that
 * reference each file, falling back to "File #id".
 */
class DownloadManagerDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
) {
    fun showDownloadManager() {
        val rows = currentRows()
        if (rows.isEmpty()) {
            notify("No active downloads", false)
            return
        }
        val options = mutableListOf<MenuOption>()
        rows.forEach { row ->
            options.add(
                MenuOption(options.size + 1, row.label()) {
                    showDownloadActions(row)
                },
            )
        }
        val activeRows = rows.filter { !it.isFailed }
        val failedRows = rows.filter { it.isFailed }
        if (failedRows.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_retry_all_failed)) {
                    telegramManager.retryAllFailedDownloads()
                    val noun = if (failedRows.size == 1) "download" else "downloads"
                    notify("Retrying ${failedRows.size} failed $noun", false)
                    showDownloadManager()
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_clear_failed)) {
                    telegramManager.clearFailedDownloads()
                    val noun = if (failedRows.size == 1) "download" else "downloads"
                    notify("Cleared ${failedRows.size} failed $noun", false)
                    if (activeRows.isNotEmpty()) showDownloadManager()
                },
            )
        }
        if (activeRows.size > 1) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_cancel_all_downloads)) {
                    telegramManager.cancelAllDownloads()
                    notify("Cancelling ${activeRows.size} downloads", false)
                },
            )
        }
        OptionsMenuDialog(
            activity,
            "⬇ Downloads — ${DownloadManagerPolicy.summary(rows)}",
            options,
        ).show()
    }

    private fun showDownloadActions(row: DownloadManagerPolicy.Row) {
        val options = mutableListOf<MenuOption>()
        if (row.isFailed) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_retry_download)) {
                    telegramManager.retryDownload(row.fileId)
                    notify("Retrying ${row.name}", false)
                    showDownloadManager()
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_dismiss)) {
                    telegramManager.dismissFailedDownload(row.fileId)
                    notify("Dismissed ${row.name}", false)
                    showDownloadManager()
                },
            )
        } else {
            if (row.isPaused) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_resume_download)) {
                        telegramManager.setDownloadPaused(row.fileId, false)
                        notify("Resuming ${row.name}", false)
                        showDownloadManager()
                    },
                )
            } else {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_pause_download)) {
                        telegramManager.setDownloadPaused(row.fileId, true)
                        notify("Paused ${row.name}", false)
                        showDownloadManager()
                    },
                )
            }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_cancel_download)) {
                    telegramManager.cancelDownload(row.fileId)
                    notify("Cancelled ${row.name}", false)
                    showDownloadManager()
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_download_manager_dialogs_back_to_downloads)) {
                showDownloadManager()
            },
        )
        OptionsMenuDialog(
            activity,
            row.label().replace("\n   ", " · "),
            options,
            onCancel = { showDownloadManager() },
        ).show()
    }

    private fun currentRows(): List<DownloadManagerPolicy.Row> {
        val progress = telegramManager.downloadProgress.value
        if (progress.isEmpty()) return emptyList()
        val names = mutableMapOf<Int, String>()
        telegramManager.messages.value.values.forEach { messages ->
            messages.forEach { message ->
                if (message.mediaFileId in progress && message.mediaFileId !in names) {
                    names[message.mediaFileId] = nameFor(message)
                }
            }
        }
        return DownloadManagerPolicy.rows(progress.values, names)
    }

    private fun nameFor(message: com.teleflip.app.model.MessageModel): String {
        val kind =
            when (message.mediaType) {
                MediaType.PHOTO -> "Photo"
                MediaType.VIDEO -> "Video"
                MediaType.VOICE -> "Voice message"
                MediaType.AUDIO -> "Audio"
                MediaType.DOCUMENT -> "Document"
                MediaType.ANIMATION -> "GIF"
                MediaType.STICKER -> "Sticker"
                else -> "File"
            }
        val detail =
            message.mediaCaption.ifBlank { message.text }.trim()
        val from = message.senderName.trim()
        return when {
            detail.isNotEmpty() -> "$kind: $detail"
            from.isNotEmpty() -> "$kind from $from"
            else -> kind
        }
    }
}
