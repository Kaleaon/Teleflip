package com.teleflip.app.ui

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.launch
import java.io.File

/**
 * Actions on a focused media/poll/voice message: the media
 * viewer (with save-to-device and download-priority wiring),
 * poll voting, voice-note transcription, the
 * download-then-open path for documents, and round video-note
 * recording. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 40); delegating stubs there keep the call
 * sites unchanged. Toasts go through [notify]; the
 * video-note permission request stays in `MainActivity`
 * behind [requestVideoNotePermissions] (it owns the request
 * code and the permission-result handling).
 */
class MediaMessageActions(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val saveMessageToDevice: (MessageModel) -> Unit,
    private val requestVideoNotePermissions: () -> Unit,
) {
    fun openMediaViewer(
        msg: MessageModel,
        playlist: List<MessageModel> = emptyList(),
        playlistPosition: Int = 0,
        onStepAdjacent: ((Int) -> Boolean)? = null,
    ): MediaViewerDialog {
        commitInputEngines()
        val dialog =
            MediaViewerDialog(
                context = activity,
                message = msg,
                messageUpdates = telegramManager.messages,
                playlist = playlist,
                playlistPosition = playlistPosition,
                onStepAdjacent = onStepAdjacent,
                onSaveMedia = { targetMsg ->
                    if (targetMsg.mediaType == MediaType.STICKER) {
                        telegramManager.saveSticker(
                            fileId = targetMsg.mediaFileId,
                            emoji = targetMsg.stickerEmoji,
                            filePath = targetMsg.mediaFilePath,
                        )
                    } else if (targetMsg.mediaType == MediaType.ANIMATION) {
                        telegramManager.saveGif(
                            fileId = targetMsg.mediaFileId,
                            duration = targetMsg.durationSeconds,
                            caption = targetMsg.mediaCaption.ifBlank { targetMsg.text },
                            filePath = targetMsg.mediaFilePath,
                        )
                    }
                    saveMessageToDevice(targetMsg)
                },
                onRequestDownload = { fileId ->
                    telegramManager.downloadFilePriority(fileId)
                    notify("Prioritizing media download...", false)
                },
            )
        dialog.show()
        return dialog
    }

    fun showPollVoteMenu(msg: MessageModel) {
        commitInputEngines()
        if (msg.pollIsClosed) {
            notify("This poll is closed", false)
            return
        }
        val options = mutableListOf<MenuOption>()
        msg.pollOptions.forEachIndexed { idx, opt ->
            val mark = if (opt.isChosen) "✓ " else ""
            options.add(
                MenuOption(idx + 1, "${mark}Vote: ${opt.text} (${opt.votePercentage}%)") {
                    telegramManager.votePoll(msg.chatId, msg.id, idx)
                    notify("Voted for '${opt.text}'", false)
                },
            )
        }
        if (msg.isOutbound) {
            options.add(
                MenuOption(options.size + 1, "🛑 Close / Stop Poll") {
                    telegramManager.stopPoll(msg.chatId, msg.id)
                    notify("Poll closed", false)
                },
            )
        }
        OptionsMenuDialog(activity, msg.pollQuestion.ifBlank { "Poll Options" }, options).show()
    }

    fun handleTranscribeVoiceMessage(msg: MessageModel) {
        notify("Transcribing voice note...", false)
        telegramManager.recognizeSpeech(msg.chatId, msg.id) { success, errorMsg ->
            if (!success) {
                notify(errorMsg ?: "Speech recognition failed", true)
            }
        }
    }

    private val pendingMediaActions = mutableSetOf<Pair<Long, Long>>()

    fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    ) {
        val existing = msg.mediaFilePath
        if (!existing.isNullOrBlank() && File(existing).isFile) {
            onReady(msg)
            return
        }
        if (msg.mediaFileId <= 0) {
            notify("This attachment has no downloadable file", true)
            return
        }
        val key = msg.chatId to msg.id
        if (!pendingMediaActions.add(key)) return
        notify("Downloading attachment…", false)
        activity.lifecycleScope.launch {
            try {
                val path = telegramManager.downloadFileSuspending(msg.mediaFileId)
                if (path != null) onReady(msg.copy(mediaFilePath = path)) else notify("Download did not complete. Try again.", true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.message ?: "Media download failed", true)
            } finally {
                pendingMediaActions.remove(key)
            }
        }
    }

    fun openDocument(msg: MessageModel) {
        withDownloadedMedia(msg) { ready ->
            // A GIF sent as a document gets the in-app popup viewer like every
            // other GIF, not a hand-off to an external app that may not exist.
            val readyPath = ready.mediaFilePath
            if (ready.mediaMimeType.equals("image/gif", ignoreCase = true) ||
                (readyPath != null && File(readyPath).extension.equals("gif", ignoreCase = true))
            ) {
                openMediaViewer(ready)
                return@withDownloadedMedia
            }
            try {
                val file = File(requireNotNull(ready.mediaFilePath))
                val uri = androidx.core.content.FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
                val mimeType =
                    ready.mediaMimeType.ifBlank {
                        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
                    }
                activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) {
                notify("No app can open this attachment. Use Save to Device.", true)
            }
        }
    }

    // Round video notes (parity A3 step 3): permission first, then the
    // D-pad record dialog; stop (or the 60 s auto-stop) sends.
    fun startVideoNoteFlow(chat: ChatModel) {
        if (!VideoNoteRecorder.hasPermissions(activity)) {
            requestVideoNotePermissions()
            return
        }
        VideoNoteRecordDialog(
            context = activity,
            chatTitle = chat.title,
            onSend = { recording ->
                telegramManager.sendVideoNote(chat.id, recording.file.absolutePath, recording.durationSeconds, recording.length)
                notify("Sending video note (${recording.durationSeconds}s)…", false)
            },
            onStatus = { message, isError -> notify(message, isError) },
            onChatAction = { action -> telegramManager.sendChatAction(chat.id, action, chat.activeTopicId) },
        ).show()
    }
}
