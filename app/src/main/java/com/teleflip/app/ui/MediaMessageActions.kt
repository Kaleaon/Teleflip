package com.teleflip.app.ui

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.model.ChatMediaPlaylistPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ChecklistPolicy
import com.teleflip.app.model.DocumentMediaPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PollAddOptionPolicy
import com.teleflip.app.model.PollDeleteOptionPolicy
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.PollOptionOrderPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.update.SystemUpdateInstaller
import com.teleflip.app.update.unknownAppSourcesIntent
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
@Suppress("LongParameterList")
class MediaMessageActions(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val saveMessageToDevice: (MessageModel) -> Unit,
    private val requestVideoNotePermissions: () -> Unit,
    private val showOptionsDialog: (String, List<MenuOption>, Int) -> Unit = { title, options, initialPage ->
        OptionsMenuDialog(activity, title, options, initialPage = initialPage).show()
    },
    private val activeReplyMessageId: () -> Long = { 0L },
    private val clearReplyOrEditMode: () -> Unit = {},
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
    private val isMediaSpoilerRevealed: (Long) -> Boolean = { false },
    private val showChatMediaOptions: ((MessageModel, () -> Unit) -> Unit)? = null,
    private val showChatMediaOptionsWithButtonMode: ((MessageModel, () -> Unit, Boolean, () -> Unit) -> Unit)? = null,
) {
    fun openChatMedia(msg: MessageModel) {
        if (msg.isExpiredMedia) return notify("This media has expired", false)
        if (msg.isViewOnce) return openViewOnceMediaViewer(msg).let {}
        if (msg.mediaType == MediaType.PAID_MEDIA) {
            if (msg.isPaidMediaLocked) {
                openMediaViewer(msg)
            } else {
                openViewerWithChatOptions(this, showChatMediaOptions, showChatMediaOptionsWithButtonMode, msg, emptyList(), 0)
            }
            return
        }
        val loaded = telegramManager.messages.value[msg.chatId].orEmpty()
        val result = ChatMediaPlaylistPolicy.build(loaded, msg, isMediaSpoilerRevealed)
        openViewerWithChatOptions(this, showChatMediaOptions, showChatMediaOptionsWithButtonMode, msg, result.items, result.initialIndex)
    }

    fun openViewOnceMediaViewer(msg: MessageModel): ViewOnceMediaDialog? {
        commitInputEngines()
        if (msg.isExpiredMedia) {
            notify("This media has expired", false)
            return null
        }
        val dialog =
            ViewOnceMediaDialog(
                context = activity,
                message = msg,
                onOpenContent = { chatId, messageId ->
                    telegramManager.openMessageContent(chatId, messageId)
                },
                onRequestDownload = { fileId ->
                    telegramManager.downloadFilePriority(fileId)
                    notify("Downloading view-once media…", false)
                },
                messageUpdates = telegramManager.messages,
                downloadProgress = telegramManager.downloadProgress,
                onRetryDownload = { fileId ->
                    telegramManager.retryDownload(fileId)
                },
            )
        dialog.show()
        return dialog
    }

    fun openMediaViewer(
        msg: MessageModel,
        playlist: List<MessageModel> = emptyList(),
        playlistPosition: Int = 0,
        onStepAdjacent: ((Int) -> Boolean)? = null,
        onOptions: (() -> Unit)? = null,
        titleProvider: ((MessageModel, Int, Int) -> String)? = null,
    ): MediaViewerDialog {
        commitInputEngines()
        val effectivePlaylist = if (playlist.isEmpty()) buildPaidMediaPlaylist(msg) else playlist
        val effectivePosition = if (playlist.isEmpty()) 0 else playlistPosition
        val dialog =
            MediaViewerDialog(
                context = activity,
                message = msg,
                messageUpdates = telegramManager.messages,
                playlist = effectivePlaylist,
                playlistPosition = effectivePosition,
                onStepAdjacent = onStepAdjacent,
                onOptions = onOptions,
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
                downloadProgress = telegramManager.downloadProgress,
                onRetryDownload = { fileId ->
                    telegramManager.retryDownload(fileId)
                },
            ).apply {
                this.titleProvider = titleProvider
            }
        dialog.show()
        return dialog
    }

    fun showPollVoteMenu(msg: MessageModel) {
        commitInputEngines()
        if (msg.pollIsClosed) {
            if (msg.pollIsAnonymous) {
                notify("This poll is closed", false)
            } else {
                showPollVotersOptionMenu(msg)
            }
            return
        }
        if (msg.pollAllowsMultipleAnswers && !msg.pollIsQuiz) {
            val initialSelection =
                msg.pollOptions.mapIndexedNotNull { idx, opt -> if (opt.isChosen) idx else null }.toMutableSet()
            showMultiChoicePollMenu(msg, initialSelection, initialPage = 0)
            return
        }
        showSingleChoicePollMenu(msg)
    }

    fun showChecklistMenu(msg: MessageModel): OptionsMenuDialog {
        commitInputEngines()
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = ChecklistPolicy.menuTitle(msg),
                options = buildChecklistMenuOptions(msg),
                centerSoftkeyLabel = "Select",
                dismissOnSelect = false,
            )
        val liveJob =
            activity.lifecycleScope?.launch {
                var lastSnapshot = checklistSnapshotKey(msg)
                telegramManager.messages.collect { chatMap ->
                    val updated = chatMap[msg.chatId]?.firstOrNull { it.id == msg.id } ?: return@collect
                    val snapshot = checklistSnapshotKey(updated)
                    if (snapshot != lastSnapshot) {
                        lastSnapshot = snapshot
                        dialog.updateOptions(
                            newOptions = buildChecklistMenuOptions(updated),
                            newTitle = ChecklistPolicy.menuTitle(updated),
                            preserveFocus = true,
                        )
                    }
                }
            }
        dialog.setOnDismissListener { liveJob?.cancel() }
        dialog.show()
        return dialog
    }

    private fun buildChecklistMenuOptions(msg: MessageModel): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        val canMark = ChecklistPolicy.canMarkTasksAsDone(msg)
        val taskSoftkeyLabel = if (canMark) "Toggle" else "Select"
        msg.checklistTasks.forEachIndexed { idx, task ->
            options.add(
                MenuOption(
                    id = idx + 1,
                    title = ChecklistPolicy.taskRowLabel(task),
                    centerSoftkeyLabel = taskSoftkeyLabel,
                ) {
                    if (!canMark) {
                        notify("Only the checklist creator can mark tasks done", false)
                    } else if (task.isDone) {
                        telegramManager.markChecklistTasksAsDone(
                            chatId = msg.chatId,
                            messageId = msg.id,
                            markedAsNotDoneTaskIds = intArrayOf(task.id),
                        )
                    } else {
                        telegramManager.markChecklistTasksAsDone(
                            chatId = msg.chatId,
                            messageId = msg.id,
                            markedAsDoneTaskIds = intArrayOf(task.id),
                        )
                    }
                },
            )
        }
        if (ChecklistPolicy.canAddTasks(msg)) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_media_message_actions_add_task),
                    centerSoftkeyLabel = "Add",
                ) {
                    showAddChecklistTaskDialog(msg)
                },
            )
        }
        return options
    }

    private fun showAddChecklistTaskDialog(msg: MessageModel) {
        KeypadTextDialog(
            context = activity,
            title = "Add Checklist Task",
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Add",
            hint = "Enter task...",
        ) { rawText ->
            val taskText = rawText.trim()
            if (taskText.isEmpty()) {
                notify("Task cannot be empty", false)
            } else {
                telegramManager.addChecklistTasks(
                    chatId = msg.chatId,
                    messageId = msg.id,
                    tasks = listOf(taskText),
                    nextTaskId = ChecklistPolicy.nextTaskId(msg.checklistTasks),
                )
                notify("Task added", false)
            }
        }.show()
    }

    private fun checklistSnapshotKey(msg: MessageModel): String =
        buildString {
            append(msg.checklistTitle)
            append('|')
            append(msg.checklistOthersCanAddTasks)
            append('|')
            append(msg.checklistCanAddTasks)
            append('|')
            append(msg.checklistOthersCanMarkTasksAsDone)
            append('|')
            append(msg.checklistCanMarkTasksAsDone)
            msg.checklistTasks.forEach { task ->
                append('|')
                append(task.id)
                append(':')
                append(task.isDone)
                append(':')
                append(task.text)
            }
        }

    private fun showSingleChoicePollMenu(msg: MessageModel) {
        val options = mutableListOf<MenuOption>()
        msg.pollOptions.forEachIndexed { idx, opt ->
            val mark = if (opt.isChosen) "✓ " else ""
            options.add(
                MenuOption(idx + 1, UiText.resource(R.string.menu_media_message_actions_vote, mark, opt.text, opt.votePercentage)) {
                    telegramManager.votePoll(msg.chatId, msg.id, PollOptionOrderPolicy.optionId(opt, idx))
                    notify("Voted for '${opt.text}'", false)
                },
            )
        }
        appendCommonPollActions(msg, options)
        showOptionsDialog(msg.pollQuestion.ifBlank { "Poll Options" }, options, 0)
    }

    private fun showMultiChoicePollMenu(
        msg: MessageModel,
        selectedIndices: MutableSet<Int>,
        initialPage: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        msg.pollOptions.forEachIndexed { idx, opt ->
            val mark = if (idx in selectedIndices) "☑ " else "☐ "
            options.add(
                MenuOption(idx + 1, UiText.resource(R.string.menu_media_message_actions_option, mark, opt.text, opt.votePercentage)) {
                    if (!selectedIndices.remove(idx)) {
                        selectedIndices.add(idx)
                    }
                    showMultiChoicePollMenu(msg, selectedIndices, initialPage = idx / POLL_MENU_PAGE_SIZE)
                },
            )
        }
        val submitIdx = options.size
        options.add(
            MenuOption(submitIdx + 1, UiText.resource(R.string.menu_media_message_actions_submit_vote_selected, selectedIndices.size)) {
                if (selectedIndices.isEmpty()) {
                    notify("Select at least one option", false)
                    showMultiChoicePollMenu(msg, selectedIndices, initialPage = submitIdx / POLL_MENU_PAGE_SIZE)
                } else {
                    val chosen = selectedIndices.map { PollOptionOrderPolicy.optionId(msg.pollOptions[it], it) }.sorted().toIntArray()
                    telegramManager.votePoll(msg.chatId, msg.id, chosen)
                    notify("Vote submitted (${chosen.size} selected)", false)
                }
            },
        )
        appendCommonPollActions(msg, options)
        showOptionsDialog(msg.pollQuestion.ifBlank { "Poll Options" }, options, initialPage)
    }

    private fun appendCommonPollActions(
        msg: MessageModel,
        options: MutableList<MenuOption>,
    ) {
        if (!msg.pollIsQuiz && msg.pollOptions.any { it.isChosen }) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_media_message_actions_retract_vote)) {
                    telegramManager.retractPollVote(msg.chatId, msg.id)
                    notify("Vote retracted", false)
                },
            )
        }
        if (!msg.pollIsAnonymous) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_media_message_actions_view_voters)) {
                    showPollVotersOptionMenu(msg)
                },
            )
        }
        if (PollAddOptionPolicy.canOffer(msg.pollIsQuiz, msg.pollIsClosed, msg.pollCanAddOption)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_media_message_actions_add_option)) {
                    showAddPollOptionDialog(msg)
                },
            )
        }
        val deletable =
            PollDeleteOptionPolicy.deletableOptions(
                msg.pollOptions,
                msg.pollIsQuiz,
                msg.pollIsClosed,
                telegramManager.currentUser.value?.userId,
            )
        if (deletable.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_media_message_actions_delete_my_option)) {
                    showDeletePollOptionMenu(msg, deletable)
                },
            )
        }
        if (msg.isOutbound) {
            options.add(
                closePollMenuOption(options.size + 1) {
                    telegramManager.stopPoll(msg.chatId, msg.id)
                    notify("Poll closed", false)
                },
            )
        }
    }

    private fun showAddPollOptionDialog(msg: MessageModel) {
        KeypadTextDialog(
            context = activity,
            title = "Add Poll Option",
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Add",
            hint = "Enter option...",
        ) { rawText ->
            val error = PollAddOptionPolicy.errorFor(rawText, msg.pollOptions.map { it.text })
            if (error != null) {
                notify(error, false)
            } else {
                val optionText = PollAddOptionPolicy.normalized(rawText)
                activity.lifecycleScope.launch {
                    val result = telegramManager.addPollOption(msg.chatId, msg.id, optionText)
                    if (activity.isFinishing || activity.isDestroyed) return@launch
                    result
                        .onSuccess { notify("Option added: $optionText", false) }
                        .onFailure { failure ->
                            notify(UserErrorFormatter.formatCallbackError(failure, "Could not add that option"), true)
                        }
                }
            }
        }.show()
    }

    private fun showDeletePollOptionMenu(
        msg: MessageModel,
        deletable: List<PollOption>,
    ) {
        val options =
            deletable.mapIndexed { idx, opt ->
                MenuOption(idx + 1, UiText.resource(R.string.menu_media_message_actions_option_2, opt.text)) {
                    confirmDeletePollOption(msg, opt)
                }
            }
        showOptionsDialog("Delete My Option", options, 0)
    }

    private fun confirmDeletePollOption(
        msg: MessageModel,
        option: PollOption,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_media_message_actions_delete, option.text)) {
                    activity.lifecycleScope.launch {
                        val result = telegramManager.deletePollOption(msg.chatId, msg.id, option.id)
                        if (activity.isFinishing || activity.isDestroyed) return@launch
                        result
                            .onSuccess { notify("Option deleted: ${option.text}", false) }
                            .onFailure { failure ->
                                notify(UserErrorFormatter.formatCallbackError(failure, "Could not delete that option"), true)
                            }
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_media_message_actions_cancel)) {},
            )
        showOptionsDialog("Delete this option?", options, 0)
    }

    private fun showPollVotersOptionMenu(msg: MessageModel) {
        if (msg.pollOptions.isEmpty()) {
            notify("No poll options available", false)
            return
        }
        val options =
            msg.pollOptions.mapIndexed { idx, opt ->
                val countLabel = if (opt.voterCount == 1) "1 voter" else "${opt.voterCount} voters"
                MenuOption(idx + 1, UiText.resource(R.string.menu_media_message_actions_option_3, opt.text, countLabel)) {
                    loadAndShowOptionVoters(msg, PollOptionOrderPolicy.optionId(opt, idx), opt)
                }
            }
        val title = "Voters: ${msg.pollQuestion.ifBlank { "Poll" }}"
        showOptionsDialog(title, options, 0)
    }

    private fun loadAndShowOptionVoters(
        msg: MessageModel,
        optionIndex: Int,
        option: PollOption,
    ) {
        notify("Loading voters…", false)
        activity.lifecycleScope.launch {
            val result = telegramManager.getPollVoters(msg.chatId, msg.id, optionIndex)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            result
                .onSuccess { voters ->
                    if (voters.isEmpty()) {
                        notify("No voters for '${option.text}'", false)
                    } else {
                        val voterOptions =
                            voters.mapIndexed { idx, name ->
                                MenuOption(idx + 1, name) {}
                            }
                        showOptionsDialog("Voters: ${option.text} (${voters.size})", voterOptions, 0)
                    }
                }.onFailure { error ->
                    notify(UserErrorFormatter.formatCallbackError(error, "Failed to load poll voters"), true)
                }
        }
    }

    fun handleTranscribeVoiceMessage(msg: MessageModel) {
        notify("Transcribing voice note...", false)
        telegramManager.recognizeSpeech(msg.chatId, msg.id) { success, errorMsg ->
            if (!success) {
                notify(UserErrorFormatter.formatCallbackError(errorMsg, "Speech recognition failed"), true)
            }
        }
    }

    private val pendingMediaActions = mutableSetOf<Pair<Long, Long>>()

    fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    ) {
        withDownloadedMediaOrFail(msg, onFailure = {}, onReady = onReady)
    }

    fun withDownloadedMediaOrFail(
        msg: MessageModel,
        onFailure: () -> Unit,
        onReady: (MessageModel) -> Unit,
    ) {
        downloadMediaForAction(
            activity = activity,
            telegramManager = telegramManager,
            pendingMediaActions = pendingMediaActions,
            notify = notify,
            msg = msg,
            onReady = onReady,
            onFailure = onFailure,
        )
    }

    fun openDocument(msg: MessageModel) {
        withDownloadedMedia(msg) { ready ->
            // A clip/GIF/photo sent as a document gets the in-app
            // viewer like every other media message, not a hand-off
            // to an external app that may not exist (Joe, Dec 17
            // 2026: WebM/video/GIF load+play+download in-app).
            val kind =
                DocumentMediaPolicy.classify(
                    ready.mediaMimeType,
                    ready.mediaFilePath ?: ready.text,
                )
            if (DocumentMediaPolicy.opensInApp(kind)) {
                openChatMedia(ready)
                return@withDownloadedMedia
            }
            if (kind == DocumentMediaPolicy.Kind.APK) {
                installApkDocument(ready)
                return@withDownloadedMedia
            }
            try {
                val file = File(requireNotNull(ready.mediaFilePath))
                val uri =
                    androidx.core.content.FileProvider
                        .getUriForFile(activity, "${activity.packageName}.files", file)
                val mimeType =
                    ready.mediaMimeType.ifBlank {
                        android.webkit.MimeTypeMap
                            .getSingleton()
                            .getMimeTypeFromExtension(file.extension.lowercase())
                            ?: "application/octet-stream"
                    }
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, mimeType)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            } catch (e: Exception) {
                notify("No app can open this attachment. Use Save to Device.", true)
            }
        }
    }

    // APK document: hand the downloaded file to the system
    // package installer (Joe, Dec 18 2026). The generic
    // ACTION_VIEW below carried TDLib's mime type, which for
    // APKs is often application/octet-stream — no app claims
    // that, so the open failed with "No app can open this
    // attachment" even though the installer was right there.
    // SystemUpdateInstaller already builds the FileProvider
    // intent with the package-archive mime type and the read
    // grant; it refuses when installs from TeleFlip are not
    // allowed yet, and then Joe gets the per-app unknown-
    // sources toggle (Android 8.1) instead of a dead end.
    private fun installApkDocument(msg: MessageModel) {
        val file = File(requireNotNull(msg.mediaFilePath))
        if (SystemUpdateInstaller(activity).install(file)) return
        if (!activity.packageManager.canRequestPackageInstalls()) {
            notify("Allow TeleFlip to install apps, then open the APK again.", false)
            try {
                activity.startActivity(unknownAppSourcesIntent(activity))
            } catch (e: Exception) {
                notify("No app can open this attachment. Use Save to Device.", true)
            }
        } else {
            notify("No app can open this attachment. Use Save to Device.", true)
        }
    }

    // Round video notes (parity A3 step 3): permission first, then the
    // D-pad record dialog; stop (or the 60 s auto-stop) sends.
    fun startVideoNoteFlow(chat: ChatModel) {
        if (!VideoNoteRecorder.hasPermissions(activity)) {
            requestVideoNotePermissions()
            return
        }
        val canSendViewOnce = chat.chatType == ChatType.DIRECT && !chat.isSecretChat
        VideoNoteRecordDialog(
            context = activity,
            chatTitle = chat.title,
            onSend = { recording ->
                val replyId = activeReplyMessageId()
                confirmPaidSend(chat) { paidStarCount ->
                    telegramManager.sendVideoNote(
                        chat.id,
                        recording.file.absolutePath,
                        recording.durationSeconds,
                        recording.length,
                        replyToMessageId = replyId,
                        isViewOnce = false,
                        paidMessageStarCount = paidStarCount,
                    )
                    if (replyId != 0L) clearReplyOrEditMode()
                    notify("Sending video note (${recording.durationSeconds}s)…", false)
                }
            },
            onStatus = { message, isError -> notify(message, isError) },
            onChatAction = { action -> telegramManager.sendChatAction(chat.id, action, chat.activeTopicId) },
            canSendViewOnce = canSendViewOnce,
            onSendViewOnce = { recording ->
                val replyId = activeReplyMessageId()
                confirmPaidSend(chat) { paidStarCount ->
                    telegramManager.sendVideoNote(
                        chat.id,
                        recording.file.absolutePath,
                        recording.durationSeconds,
                        recording.length,
                        replyToMessageId = replyId,
                        isViewOnce = true,
                        paidMessageStarCount = paidStarCount,
                    )
                    if (replyId != 0L) clearReplyOrEditMode()
                    notify("Sending view-once video note (${recording.durationSeconds}s)…", false)
                }
            },
        ).show()
    }

    private fun confirmPaidSend(
        chat: ChatModel,
        onConfirm: (Long) -> Unit,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(chat = chat, messageCount = 1, onConfirm = onConfirm)
        } else {
            onConfirm(0L)
        }
    }

    companion object {
        private const val POLL_MENU_PAGE_SIZE = 9
    }
}

internal fun buildPaidMediaPlaylist(msg: MessageModel): List<MessageModel> {
    if (msg.mediaType != MediaType.PAID_MEDIA || msg.isPaidMediaLocked || msg.paidMediaItems.size <= 1) {
        return emptyList()
    }
    return msg.paidMediaItems.map { item ->
        msg.copy(
            mediaFileId = item.fileId,
            mediaFilePath = item.filePath,
            mediaMimeType = item.mimeType,
            durationSeconds = item.durationSeconds,
        )
    }
}

private fun openViewerWithChatOptions(
    actions: MediaMessageActions,
    showChatMediaOptions: ((MessageModel, () -> Unit) -> Unit)?,
    showChatMediaOptionsWithButtonMode: ((MessageModel, () -> Unit, Boolean, () -> Unit) -> Unit)?,
    msg: MessageModel,
    playlist: List<MessageModel>,
    playlistPosition: Int,
): MediaViewerDialog {
    var viewer: MediaViewerDialog? = null
    val onOptions: (() -> Unit)? =
        when {
            showChatMediaOptionsWithButtonMode != null -> {
                {
                    val activeViewer = viewer
                    val activeMsg = activeViewer?.currentMessage ?: msg
                    showChatMediaOptionsWithButtonMode(
                        activeMsg,
                        { activeViewer?.dismiss() },
                        activeViewer?.isButtonMode == true,
                        { activeViewer?.toggleButtonMode?.invoke() },
                    )
                }
            }
            showChatMediaOptions != null -> {
                {
                    val activeMsg = viewer?.currentMessage ?: msg
                    showChatMediaOptions(activeMsg) { viewer?.dismiss() }
                }
            }
            else -> null
        }
    return actions.openMediaViewer(
        msg = msg,
        playlist = playlist,
        playlistPosition = playlistPosition,
        onOptions = onOptions,
    ).also { viewer = it }
}

private fun downloadMediaForAction(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    pendingMediaActions: MutableSet<Pair<Long, Long>>,
    notify: (String, Boolean) -> Unit,
    msg: MessageModel,
    onReady: (MessageModel) -> Unit,
    onFailure: () -> Unit,
) {
    val existing = msg.mediaFilePath
    if (!existing.isNullOrBlank() && File(existing).isFile) {
        onReady(msg)
        return
    }
    if (msg.mediaFileId <= 0) {
        notify("This attachment has no downloadable file", true)
        onFailure()
        return
    }
    val key = msg.chatId to msg.id
    if (!pendingMediaActions.add(key)) {
        onFailure()
        return
    }
    notify("Downloading attachment…", false)
    activity.lifecycleScope.launch {
        try {
            val path = telegramManager.downloadFileSuspending(msg.mediaFileId)
            if (path != null) {
                onReady(msg.copy(mediaFilePath = path))
            } else {
                notify("Download failed. Retry from Settings → Downloads.", true)
                onFailure()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = e.message?.trim().orEmpty()
            val text =
                if (reason.isNotEmpty()) {
                    "Download failed ($reason). Retry from Settings → Downloads."
                } else {
                    "Download failed. Retry from Settings → Downloads."
                }
            notify(text, true)
            onFailure()
        } finally {
            pendingMediaActions.remove(key)
        }
    }
}

private fun closePollMenuOption(
    id: Int,
    onConfirm: () -> Unit,
): MenuOption =
    MenuOption(
        id = id,
        title = UiText.resource(R.string.menu_media_message_actions_close_stop_poll),
        isDestructive = true,
        requiresConfirmation = true,
        confirmTitle = "Close Poll?",
        confirmMessage = "Once closed, no one can vote or change their vote in this poll.",
        confirmLabel = "Close Poll",
        action = onConfirm,
    )
