package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSelectPolicy
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.storage.DownloadDirectory
import com.teleflip.app.storage.MediaSaveTarget
import com.teleflip.app.storage.MediaStoreSaver
import com.teleflip.app.storage.SdPublicDownloads
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Host seams for [ForwardSaveDialogs] that stay in MainActivity. */
interface ForwardSaveHost {
    fun showChatPickerDialog(config: ChatPickerConfig)

    fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    )

    fun activeChatTitle(): String
}

/**
 * Forward-message flow (chat picker + customization) and
 * save-message-to-device (media via MediaStore/public folders,
 * text notes).
 *
 * CODE-01 slice 12 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the chat
 * picker / media download / active-chat title through [host].
 * Behaviour unchanged: the same menus, storage routes and
 * `TelegramManager` calls.
 */
class ForwardSaveDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val host: ForwardSaveHost,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val pendingSaves = mutableSetOf<Pair<Long, Long>>()

    private data class SaveOutcome(
        val message: String,
        val isError: Boolean,
        val scanPath: String? = null,
        val logScannedMedia: Boolean = false,
    )

    fun showForwardDialog(msg: MessageModel) {
        val targetChats = telegramManager.chats.value.filter { it.id != msg.chatId }
        if (targetChats.isEmpty()) {
            notify("No other chats available to forward to", false)
            return
        }
        host.showChatPickerDialog(
            ChatPickerConfig(
                title = "Forward Message To...",
                chats = targetChats,
                confirmLabel = "Next",
                excludeChatId = msg.chatId,
                onChatsChosen = { selected -> showForwardCustomizationDialog(msg, selected) },
            ),
        )
    }

    private fun showForwardCustomizationDialog(
        msg: MessageModel,
        targetChats: List<ChatModel>,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
    ) {
        val hasCaption = msg.mediaType != MediaType.NONE && msg.mediaCaption.isNotBlank()
        ForwardComposeDialog(
            context = activity,
            config =
                ForwardComposeConfig(
                    targetChats = targetChats,
                    payloadSummary = "1 message",
                    showSenderToggle = true,
                    showCaptionToggle = hasCaption,
                    initialSendCopy = sendCopy,
                    initialRemoveCaption = removeCaption,
                    onSend = { result ->
                        fanOutSingleForward(
                            msg = msg,
                            targetChats = targetChats,
                            sendCopy = result.sendCopy,
                            removeCaption = result.removeCaption,
                            comment = result.comment,
                        )
                    },
                ),
        ).show()
    }

    private fun fanOutSingleForward(
        msg: MessageModel,
        targetChats: List<ChatModel>,
        sendCopy: Boolean,
        removeCaption: Boolean,
        comment: String = "",
    ) {
        val trimmedComment = ForwardComposeDialog.normalizeComment(comment)
        val remaining = AtomicInteger(targetChats.size)
        val succeeded = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val commentFailed = AtomicInteger(0)
        targetChats.forEach { targetChat ->
            val dispatchForward = {
                telegramManager.forwardMessage(
                    fromChatId = msg.chatId,
                    toChatId = targetChat.id,
                    messageId = msg.id,
                    sendCopy = sendCopy,
                    removeCaption = removeCaption,
                ) { success ->
                    if (success) succeeded.incrementAndGet() else failed.incrementAndGet()
                    if (remaining.decrementAndGet() == 0) {
                        activity.runOnUiThread {
                            if (!isActivityInactive()) {
                                val (label, isError) =
                                    ChatPickerPolicy.formatForwardSummary(
                                        messageCount = 1,
                                        targetChats = targetChats,
                                        succeeded = succeeded.get(),
                                        failed = failed.get(),
                                        commentFailed = commentFailed.get(),
                                    )
                                notify(label, isError)
                            }
                        }
                    }
                }
            }
            if (trimmedComment.isNotEmpty()) {
                telegramManager.sendForwardComment(targetChat.id, trimmedComment) { commentOk, _ ->
                    if (!commentOk) commentFailed.incrementAndGet()
                    dispatchForward()
                }
            } else {
                dispatchForward()
            }
        }
    }

    fun showBatchForwardDialog(
        fromChatId: Long,
        messages: List<MessageModel>,
    ) {
        val forwardable = MessageSelectPolicy.filterForwardable(messages)
        if (forwardable.isEmpty()) {
            notify("Selected messages cannot be forwarded", true)
            return
        }
        val targetChats = telegramManager.chats.value.filter { !it.isSecretChat && it.id != fromChatId }
        if (targetChats.isEmpty()) {
            notify("No other chats available to forward to", false)
            return
        }
        host.showChatPickerDialog(
            ChatPickerConfig(
                title = "Forward ${forwardable.size} Messages To...",
                chats = targetChats,
                confirmLabel = "Next",
                excludeChatId = fromChatId,
                excludeSecretChats = true,
                onChatsChosen = { selected ->
                    showBatchForwardCustomizationDialog(fromChatId, forwardable, selected)
                },
            ),
        )
    }

    private fun showBatchForwardCustomizationDialog(
        fromChatId: Long,
        messages: List<MessageModel>,
        targetChats: List<ChatModel>,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
    ) {
        val hasCaption = MessageSelectPolicy.hasAnyCaption(messages)
        val payloadSummary = if (messages.size == 1) "1 message" else "${messages.size} messages"
        ForwardComposeDialog(
            context = activity,
            config =
                ForwardComposeConfig(
                    targetChats = targetChats,
                    payloadSummary = payloadSummary,
                    showSenderToggle = true,
                    showCaptionToggle = hasCaption,
                    initialSendCopy = sendCopy,
                    initialRemoveCaption = removeCaption,
                    onSend = { result ->
                        fanOutBatchForward(
                            fromChatId = fromChatId,
                            messages = messages,
                            targetChats = targetChats,
                            sendCopy = result.sendCopy,
                            removeCaption = result.removeCaption,
                            comment = result.comment,
                        )
                    },
                ),
        ).show()
    }

    private fun fanOutBatchForward(
        fromChatId: Long,
        messages: List<MessageModel>,
        targetChats: List<ChatModel>,
        sendCopy: Boolean,
        removeCaption: Boolean,
        comment: String = "",
    ) {
        val trimmedComment = ForwardComposeDialog.normalizeComment(comment)
        val sortedIds = messages.map { it.id }.sorted().toLongArray()
        val remaining = AtomicInteger(targetChats.size)
        val succeeded = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val commentFailed = AtomicInteger(0)
        var lastSingleError: String? = null
        var singleAcceptedCount = sortedIds.size
        targetChats.forEach { targetChat ->
            val dispatchForward = {
                telegramManager.features.forward(
                    fromChatId = fromChatId,
                    destinationId = targetChat.id,
                    ids = sortedIds,
                    sendCopy = sendCopy,
                    removeCaption = removeCaption,
                ) { result ->
                    result.fold(
                        onSuccess = { accepted ->
                            succeeded.incrementAndGet()
                            singleAcceptedCount = accepted.messages.filterNotNull().size.coerceAtLeast(sortedIds.size)
                        },
                        onFailure = { err ->
                            failed.incrementAndGet()
                            lastSingleError = UserErrorFormatter.formatCallbackError(err, "Could not forward messages")
                        },
                    )
                    if (remaining.decrementAndGet() == 0) {
                        activity.runOnUiThread {
                            if (!isActivityInactive()) {
                                val (label, isError) =
                                    if (targetChats.size == 1 && failed.get() > 0 && lastSingleError != null) {
                                        appendForwardCommentFailureNote(
                                            baseLabel = lastSingleError!!,
                                            baseIsError = true,
                                            targetCount = 1,
                                            forwardFailed = failed.get(),
                                            commentFailed = commentFailed.get(),
                                        )
                                    } else {
                                        ChatPickerPolicy.formatForwardSummary(
                                            messageCount = if (targetChats.size == 1) singleAcceptedCount else sortedIds.size,
                                            targetChats = targetChats,
                                            succeeded = succeeded.get(),
                                            failed = failed.get(),
                                            commentFailed = commentFailed.get(),
                                        )
                                    }
                                notify(label, isError)
                            }
                        }
                    }
                }
            }
            if (trimmedComment.isNotEmpty()) {
                telegramManager.sendForwardComment(targetChat.id, trimmedComment) { commentOk, _ ->
                    if (!commentOk) commentFailed.incrementAndGet()
                    dispatchForward()
                }
            } else {
                dispatchForward()
            }
        }
    }

    fun saveMessageToDevice(msg: MessageModel) {
        if (!ensurePublicDownloadsPermission()) return
        val key = msg.chatId to msg.id
        if (!pendingSaves.add(key)) return
        val chatTitle = if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) host.activeChatTitle() else ""
        activity.lifecycleScope.launch {
            var needsDownload = false
            try {
                needsDownload = executeSave(msg, chatTitle)
            } finally {
                pendingSaves.remove(key)
            }
            if (needsDownload && !isActivityInactive()) {
                host.withDownloadedMedia(msg) { saveMessageToDevice(it) }
            }
        }
    }

    private suspend fun executeSave(
        msg: MessageModel,
        chatTitle: String,
    ): Boolean {
        val existingFile = resolveExistingMediaFile(msg)
        return if (existingFile != null) {
            saveMediaMessageToDevice(msg, existingFile)
            false
        } else if (msg.mediaFileId != 0) {
            true
        } else if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) {
            saveTextNoteToDevice(msg, chatTitle)
            false
        } else {
            if (!isActivityInactive()) {
                notify("Nothing to save in this message", false)
            }
            false
        }
    }

    private suspend fun resolveExistingMediaFile(msg: MessageModel): File? {
        val path = msg.mediaFilePath
        if (msg.mediaType == MediaType.NONE || path.isNullOrBlank()) return null
        return withContext(ioDispatcher) {
            File(path).takeIf { it.exists() }
        }
    }

    private fun isActivityInactive(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun deliverSaveOutcome(outcome: SaveOutcome) {
        if (isActivityInactive()) return
        outcome.scanPath?.let { path ->
            val listener =
                if (outcome.logScannedMedia) {
                    MediaScannerConnection.OnScanCompletedListener { scannedPath, _ ->
                        Log.i("TeleFlip", "Media indexed: $scannedPath")
                    }
                } else {
                    null
                }
            MediaScannerConnection.scanFile(activity, arrayOf(path), null, listener)
        }
        notify(outcome.message, outcome.isError)
    }

    /**
     * Joe, Dec 12, 2026: Save to Device must land in the SD card's
     * Downloads folder. On Android 8.1 Go that needs the
     * WRITE_EXTERNAL_STORAGE grant; without it the save silently fell
     * back to the app-private TeleFlip folder. Ask at save time and
     * stop this save (nothing lands in the wrong folder); Joe saves
     * again once granted. API 29+ MediaStore saves need no grant, but
     * the SD-card File path does at every level the manifest allows
     * (maxSdk 28), so the ask is capped there. The request code
     * mirrors MainActivity's REQ_STORAGE_PERM, which toasts the
     * outcome.
     */
    private fun ensurePublicDownloadsPermission(): Boolean {
        if (StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD) return true
        val granted =
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        if (!DownloadDirectory.needsStoragePermissionAsk(Build.VERSION.SDK_INT, granted)) {
            return true
        }
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            STORAGE_PERMISSION_REQUEST_CODE,
        )
        notify("Allow storage permission so saves go to the Downloads folder, then save again", true)
        return false
    }

    // MAN-02 split: the media half of saveMessageToDevice, kept apart
    // so the dispatcher stays under the LongMethod gate.
    private suspend fun saveMediaMessageToDevice(
        msg: MessageModel,
        sourceFile: File,
    ) {
        val outcome =
            try {
                withContext(ioDispatcher) {
                    performMediaSave(msg, sourceFile)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TeleFlip", "Failed to save file: ${e.message}", e)
                SaveOutcome(
                    if (StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD) {
                        if (e.message.orEmpty().contains("space", ignoreCase = true) || e.message.orEmpty().contains("ENOSPC", ignoreCase = true)) {
                            "SD card is full. Free space on SD and try again."
                        } else {
                            "Could not save to SD Downloads. Check free space or grant access in Storage Location."
                        }
                    } else {
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not save file. Check storage and try again.",
                            logError = false,
                        )
                    },
                    isError = true,
                )
            }
        deliverSaveOutcome(outcome)
    }

    private fun performMediaSave(
        msg: MessageModel,
        sourceFile: File,
    ): SaveOutcome {
        val displayName = mediaSaveDisplayName(msg, sourceFile)
        val useSdCard = StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD
        if (useSdCard) {
            val mime = MediaSaveTarget.mimeTypeFor(sourceFile.extension, "application/octet-stream")
            val saved = SdPublicDownloads.saveFile(activity, sourceFile, displayName, mime)
            return SaveOutcome("Saved to SD Downloads/${saved.displayName}", false, saved.file?.absolutePath)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // MAN-02: on Android 10+ the raw File write to a public
            // folder is scoped-storage blocked, so save through
            // MediaStore instead — same folders as the legacy path
            // (Pictures/TeleFlip, Music/TeleFlip, ...), already
            // indexed, no storage permission needed. The SD-card
            // branch and API 28 and below keep the File path.
            val target =
                MediaSaveTarget.forMedia(
                    MediaSaveTarget.kindFor(msg.mediaType.name),
                    sourceFile.extension,
                    Build.VERSION.SDK_INT,
                )
            val uri =
                target?.let {
                    MediaStoreSaver.saveFile(activity, sourceFile, displayName, it)
                }
            if (uri != null && target != null) {
                SaveOutcome("Saved to ${target.relativePath}/$displayName", isError = false)
            } else {
                SaveOutcome("Failed to save file", isError = true)
            }
        } else {
            val publicDir = legacyMediaSaveDir(msg, useSdCard)
            if (!publicDir.exists()) {
                publicDir.mkdirs()
            }
            val saved = SdPublicDownloads.saveRaw(publicDir, displayName, sourceFile.length()) { sourceFile.inputStream() }
            val destFile = requireNotNull(saved.file)
            SaveOutcome(
                message = "Saved to ${publicDir.name}/${destFile.name}",
                isError = false,
                scanPath = destFile.absolutePath,
                logScannedMedia = true,
            )
        }
    }

    private fun mediaSaveDisplayName(
        msg: MessageModel,
        sourceFile: File,
    ): String {
        val extension =
            sourceFile.extension.ifBlank {
                when (msg.mediaType) {
                    MediaType.PHOTO -> "jpg"
                    MediaType.STICKER -> "webp"
                    MediaType.ANIMATION -> "gif"
                    MediaType.VOICE, MediaType.AUDIO -> "m4a"
                    MediaType.VIDEO -> "mp4"
                    else -> "bin"
                }
            }
        val baseName =
            if (msg.mediaCaption.isNotBlank() && !msg.mediaCaption.contains("\n")) {
                msg.mediaCaption.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(30)
            } else {
                "TeleFlip_${msg.id}"
            }
        return "$baseName.$extension"
    }

    private fun legacyMediaSaveDir(
        msg: MessageModel,
        useSdCard: Boolean,
    ): File {
        if (useSdCard) {
            return StorageManager.getDownloadDirectory(activity)
        }
        val targetDirType =
            when (msg.mediaType) {
                MediaType.PHOTO, MediaType.STICKER, MediaType.ANIMATION -> Environment.DIRECTORY_PICTURES
                MediaType.VOICE, MediaType.AUDIO -> Environment.DIRECTORY_MUSIC
                MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
        return File(com.teleflip.app.storage.LegacyPublicStorage.publicDirectory(targetDirType), "TeleFlip")
    }

    // MAN-02 split: the text-note half of saveMessageToDevice.
    private suspend fun saveTextNoteToDevice(
        msg: MessageModel,
        chatTitle: String,
    ) {
        val outcome =
            try {
                withContext(ioDispatcher) {
                    performTextNoteSave(msg, chatTitle)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TeleFlip", "Failed to save note: ${e.message}", e)
                SaveOutcome(
                    if (StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD) {
                        if (e.message.orEmpty().contains("space", ignoreCase = true) || e.message.orEmpty().contains("ENOSPC", ignoreCase = true)) {
                            "SD card is full. Free space on SD and try again."
                        } else {
                            "Could not save to SD Downloads. Check free space or grant access in Storage Location."
                        }
                    } else {
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not save note. Check storage and try again.",
                            logError = false,
                        )
                    },
                    isError = true,
                )
            }
        deliverSaveOutcome(outcome)
    }

    private fun performTextNoteSave(
        msg: MessageModel,
        chatTitle: String,
    ): SaveOutcome {
        val noteName = "TeleFlip_Note_${msg.id}.txt"
        val noteContent = "Chat: $chatTitle\nSender: ${msg.senderName}\nTime: ${msg.time}\n\n${msg.text}\n"
        val useSdCard = StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD
        if (useSdCard) {
            val saved = SdPublicDownloads.saveText(activity, noteName, noteContent)
            return SaveOutcome("Saved note to SD Downloads/${saved.displayName}", false, saved.file?.absolutePath)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // MAN-02: same MediaStore route as the media branch
            // above — the note lands in the public Downloads folder
            // on Android 10+, where the File path is blocked.
            val target = MediaSaveTarget.forTextNote(Build.VERSION.SDK_INT)
            val uri =
                target?.let {
                    MediaStoreSaver.writeText(activity, noteName, it, noteContent)
                }
            if (uri != null && target != null) {
                SaveOutcome("Saved note to ${target.relativePath}/$noteName", isError = false)
            } else {
                SaveOutcome("Failed to save note", isError = true)
            }
        } else {
            val publicDir = StorageManager.getDownloadDirectory(activity)
            if (!publicDir.exists()) {
                publicDir.mkdirs()
            }
            val bytes = noteContent.toByteArray(Charsets.UTF_8)
            val saved = SdPublicDownloads.saveRaw(publicDir, noteName, bytes.size.toLong()) { bytes.inputStream() }
            val destFile = requireNotNull(saved.file)
            SaveOutcome(
                message = "Saved note to ${publicDir.name}/${destFile.name}",
                isError = false,
                scanPath = destFile.absolutePath,
            )
        }
    }

    private companion object {
        // Mirrors MainActivity.REQ_STORAGE_PERM (outcome toast there).
        const val STORAGE_PERMISSION_REQUEST_CODE = 1004
    }
}
