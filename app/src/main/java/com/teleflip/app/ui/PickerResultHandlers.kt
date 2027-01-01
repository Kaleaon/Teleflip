package com.teleflip.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.EditText
import androidx.activity.result.ActivityResult
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.AlbumMediaItem
import com.teleflip.app.telegram.MarkdownEntitySerializer
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Host seams back into `MainActivity` for [PickerResultHandlers]. */
interface PickerResultHost {
    fun activeChat(): ChatModel?

    fun composeInput(): EditText?

    fun activeReplyMessageId(): Long

    fun commitInputEngines()

    fun launchAlbumPicker()

    fun launchReplaceMediaPicker(mimeType: String) = Unit

    fun takePickerUriPermission(uri: Uri): Boolean

    fun clearReplyOrEditMode()
}

/**
 * System-picker result handling: attach photo/video/file/sticker,
 * group/channel and own-profile photo changes, and the multi-photo
 * album send. Every route copies the picked URI into the cache
 * through the SAF grant (no storage permission) and hands the
 * local file to `TelegramManager`.
 *
 * CODE-01 slice 22 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the active
 * chat / compose box / launchers through [host]. Behaviour
 * unchanged; the pending group-photo and album state lives here
 * now. The `ActivityResultLauncher`s stay in `MainActivity`
 * (registration must happen before the activity starts).
 */
class PickerResultHandlers(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val host: PickerResultHost,
    private val sendOptionsDialogs: (() -> SendOptionsDialogs)? = null,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
) {
    // C1 slice 2: the group-photo target chat is held here
    // because the edit menu is not the active chat flow.
    private var pendingGroupPhotoChatId: Long = 0L
    private var pendingAlbumChat: ChatModel? = null
    private var pendingAlbumReplyId: Long = 0
    private var pendingAlbumCaption: String = ""
    private var pendingReplaceMediaMessage: MessageModel? = null
    private var pendingReplaceMediaType: MediaType? = null

    /** Remember which chat the group-photo picker is editing. */
    fun setPendingGroupPhotoChatId(chatId: Long) {
        pendingGroupPhotoChatId = chatId
    }

    /** Drop the group-photo target (picker launch failed). */
    fun clearPendingGroupPhotoChatId() {
        pendingGroupPhotoChatId = 0L
    }

    /** Drop any pending replace-media target state. */
    fun clearPendingReplaceMedia() {
        pendingReplaceMediaMessage = null
        pendingReplaceMediaType = null
    }

    /** Open the compact picker-type menu for replacing an existing media message in place. */
    fun startReplacingMedia(msg: MessageModel) {
        if (msg.isViewOnce || msg.isExpiredMedia) return
        host.commitInputEngines()
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_picker_result_handlers_choose_photo)) {
                    launchReplaceMediaPicker(msg, MediaType.PHOTO, "image/*")
                },
                MenuOption(2, UiText.resource(R.string.menu_picker_result_handlers_choose_video)) {
                    launchReplaceMediaPicker(msg, MediaType.VIDEO, "video/*")
                },
                MenuOption(3, UiText.resource(R.string.menu_picker_result_handlers_choose_document)) {
                    launchReplaceMediaPicker(msg, MediaType.DOCUMENT, "*/*")
                },
            )
        OptionsMenuDialog(activity, "Replace Media", options).show()
    }

    private fun launchReplaceMediaPicker(
        msg: MessageModel,
        mediaType: MediaType,
        mimeType: String,
    ) {
        pendingReplaceMediaMessage = msg
        pendingReplaceMediaType = mediaType
        try {
            host.launchReplaceMediaPicker(mimeType)
        } catch (_: android.content.ActivityNotFoundException) {
            clearPendingReplaceMedia()
            notify("No file picker is installed", true)
        }
    }

    /**
     * Copy the picked replacement media into cache via SAF, serialize the
     * existing caption with formatting, and invoke TDLib editMessageMedia.
     */
    fun handleReplaceMediaPickerResult(result: ActivityResult) {
        val targetMsg = pendingReplaceMediaMessage
        val targetType = pendingReplaceMediaType
        clearPendingReplaceMedia()
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        if (targetMsg == null || targetType == null || uri == null) return
        val ext =
            when (targetType) {
                MediaType.PHOTO -> "jpg"
                MediaType.VIDEO -> "mp4"
                else -> "bin"
            }
        activity.lifecycleScope.launch {
            try {
                val tempFile = copyPickedUriToCache(uri, "replace_media_${System.currentTimeMillis()}.$ext")
                dispatchReplaceMediaFile(targetMsg, targetType, tempFile)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isActivityActive()) {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not load media. Pick another file and try again.",
                        ),
                        true,
                    )
                }
            }
        }
    }

    private fun dispatchReplaceMediaFile(
        targetMsg: MessageModel,
        targetType: MediaType,
        tempFile: File?,
    ) {
        if (tempFile == null) {
            if (isActivityActive()) notify("Could not read that file", true)
            return
        }
        if (!isActivityActive()) {
            tempFile.delete()
            return
        }
        val preservedCaption = MarkdownEntitySerializer.serialize(targetMsg.mediaCaption, targetMsg.formatting)
        notify("Replacing media…", false)
        telegramManager.editMessageMedia(
            chatId = targetMsg.chatId,
            messageId = targetMsg.id,
            mediaType = targetType,
            filePath = tempFile.absolutePath,
            caption = preservedCaption,
            hasSpoiler = targetMsg.hasSpoiler && targetType != MediaType.DOCUMENT,
        ) { ok, err ->
            if (!ok) {
                tempFile.delete()
            }
            if (isActivityActive()) {
                notify(
                    if (ok) {
                        "Media replaced"
                    } else {
                        com.teleflip.app.model.UserErrorFormatter.formatCallbackError(err, "Could not replace media.")
                    },
                    !ok,
                )
            }
        }
    }

    private fun isActivityActive(): Boolean = !activity.isDestroyed && !activity.isFinishing

    private suspend fun copyPickedUriToCache(
        uri: Uri,
        fileName: String,
    ): File? =
        withContext(Dispatchers.IO) {
            host.takePickerUriPermission(uri)
            val target = File(StorageManager.getCacheSubdirectory(activity, StagedUploadCachePruner.SUBDIR_NAME), fileName)
            activity.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.takeIf { it.exists() && it.length() > 0L }
        }

    fun handlePickerResult(
        result: ActivityResult,
        ext: String,
        successToast: String,
        sendAction: (chatId: Long, path: String, caption: String, replyToMessageId: Long) -> Unit,
    ) {
        if (result.resultCode != Activity.RESULT_OK) return
        val uri = result.data?.data ?: return
        val chat = host.activeChat() ?: return
        activity.lifecycleScope.launch {
            try {
                val tempFile = copyPickedUriToCache(uri, "upload_${System.currentTimeMillis()}.$ext")
                if (!isActivityActive() || tempFile == null) return@launch
                val caption = host.composeInput()?.text?.toString()?.trim().orEmpty()
                val replyId = host.activeReplyMessageId()
                sendAction(chat.id, tempFile.absolutePath, caption, replyId)
                if (replyId != 0L) host.clearReplyOrEditMode()
                if (successToast.isNotEmpty()) notify(successToast, false)
                if (caption.isNotEmpty()) host.composeInput()?.setText("")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isActivityActive()) {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not attach file. Pick another file and try again.",
                        ),
                        true,
                    )
                }
            }
        }
    }

    private fun resolvePickedExtension(
        uri: Uri,
        fallbackExt: String,
    ): String {
        val displayExt =
            runCatching {
                activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        normalizeExtension(name.substringAfterLast('.', ""))
                    } else {
                        null
                    }
                }
            }.getOrNull()
        if (!displayExt.isNullOrEmpty()) return displayExt

        val mime = runCatching { activity.contentResolver.getType(uri).orEmpty() }.getOrDefault("")
        val mimeExt =
            normalizeExtension(
                COMMON_MIME_EXTENSIONS[mime.lowercase(Locale.ROOT)]
                    ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty(),
            )
        if (!mimeExt.isNullOrEmpty()) return mimeExt

        return normalizeExtension(fallbackExt) ?: fallbackExt
    }

    private fun normalizeExtension(rawExt: String): String? {
        val cleaned = rawExt.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(10)
        return when {
            cleaned.isEmpty() -> null
            cleaned == "jpeg" -> "jpg"
            else -> cleaned
        }
    }

    @Suppress("LongParameterList")
    fun handlePickerResultWithOptions(
        result: ActivityResult,
        ext: String,
        title: String,
        normalLabel: String,
        allowSpoiler: Boolean,
        itemKind: String,
        allowCaptionAbove: Boolean = false,
        allowUncompressed: Boolean = false,
        uncompressedLabel: String = activity.getString(R.string.menu_send_options_send_without_compression),
        sendAction: (
            chatId: Long,
            path: String,
            caption: String,
            replyToMessageId: Long,
            selection: MediaDeliverySelection,
        ) -> Unit,
    ) {
        if (result.resultCode != Activity.RESULT_OK) return
        val uri = result.data?.data ?: return
        val chat = host.activeChat() ?: return
        activity.lifecycleScope.launch {
            try {
                val resolvedExt = resolvePickedExtension(uri, ext)
                val tempFile = copyPickedUriToCache(uri, "upload_${System.currentTimeMillis()}.$resolvedExt")
                if (tempFile == null) return@launch
                if (!isActivityActive()) {
                    tempFile.delete()
                    return@launch
                }
                val caption = host.composeInput()?.text?.toString()?.trim().orEmpty()
                val replyId = host.activeReplyMessageId()
                val dispatch: (MediaDeliverySelection) -> Unit = { selection ->
                    try {
                        sendAction(chat.id, tempFile.absolutePath, caption, replyId, selection)
                    } finally {
                        StagedUploadCachePruner.unmarkActive(tempFile)
                    }
                    if (replyId != 0L) host.clearReplyOrEditMode()
                    notify(formatMediaDeliveryToast(itemKind, null, selection), false)
                    if (caption.isNotEmpty()) {
                        host.composeInput()?.setText("")
                    }
                }
                val dialogs = sendOptionsDialogs?.invoke()
                if (dialogs != null) {
                    StagedUploadCachePruner.markActive(tempFile)
                    try {
                        dialogs.showMediaDeliveryMenu(
                            chat = chat,
                            title = title,
                            normalLabel = normalLabel,
                            allowSpoiler = allowSpoiler,
                            allowCaptionAbove = allowCaptionAbove && caption.isNotEmpty(),
                            allowUncompressed = allowUncompressed,
                            uncompressedLabel = uncompressedLabel,
                            captionPreview = caption,
                            onCancel = {
                                StagedUploadCachePruner.unmarkActive(tempFile)
                                tempFile.delete()
                            },
                            onSelected = dispatch,
                        )
                    } catch (e: Exception) {
                        StagedUploadCachePruner.unmarkActive(tempFile)
                        throw e
                    }
                } else {
                    dispatch(MediaDeliverySelection())
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isActivityActive()) {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not attach file. Pick another file and try again.",
                        ),
                        true,
                    )
                }
            }
        }
    }

    /**
     * Copy the picked group/channel photo into the cache (same SAF
     * route as attach/story, no storage permission), then hand the
     * local file to SetChatPhoto via TelegramManager.
     */
    fun handleGroupPhotoPickerResult(result: ActivityResult) {
        val chatId = pendingGroupPhotoChatId
        pendingGroupPhotoChatId = 0L
        if (result.resultCode != Activity.RESULT_OK || chatId == 0L) return
        val uri = result.data?.data ?: return
        activity.lifecycleScope.launch {
            try {
                val tempFile = copyPickedUriToCache(uri, "group_photo_${System.currentTimeMillis()}.jpg")
                if (!isActivityActive()) return@launch
                if (tempFile != null) {
                    notify("Changing photo…", false)
                    telegramManager.updateGroupPhoto(chatId, tempFile.absolutePath) { ok, err ->
                        notify(
                            if (ok) {
                                "Photo updated"
                            } else {
                                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(err, "Could not change the photo.")
                            },
                            !ok,
                        )
                    }
                } else {
                    notify("Could not read that file", true)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isActivityActive()) {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not load photo. Pick another file and try again.",
                        ),
                        true,
                    )
                }
            }
        }
    }

    /**
     * C12: copy the picked profile photo into the cache (same
     * SAF route as the group photo), then hand the local file
     * to SetProfilePhoto via TelegramManager.
     */
    fun handleProfilePhotoPickerResult(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) return
        val uri = result.data?.data ?: return
        activity.lifecycleScope.launch {
            try {
                val tempFile = copyPickedUriToCache(uri, "profile_photo_${System.currentTimeMillis()}.jpg")
                if (!isActivityActive()) return@launch
                if (tempFile != null) {
                    notify("Setting profile photo…", false)
                    telegramManager.setProfilePhoto(tempFile.absolutePath) { ok, err ->
                        notify(
                            if (ok) {
                                "Profile photo updated"
                            } else {
                                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(err, "Could not set the profile photo.")
                            },
                            !ok,
                        )
                    }
                } else {
                    notify("Could not read that file", true)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isActivityActive()) {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatException(
                            e,
                            "Could not load photo. Pick another file and try again.",
                        ),
                        true,
                    )
                }
            }
        }
    }

    fun pickPhotoAlbum(chat: ChatModel) {
        host.commitInputEngines()
        pendingAlbumChat = chat
        pendingAlbumCaption = host.composeInput()?.text?.toString().orEmpty()
        pendingAlbumReplyId = host.activeReplyMessageId()
        try {
            host.launchAlbumPicker()
        } catch (_: android.content.ActivityNotFoundException) {
            pendingAlbumChat = null
            notify("No image picker is installed", true)
        }
    }

    fun receivePhotoAlbum(
        resultCode: Int,
        data: Intent?,
    ) {
        val chat = pendingAlbumChat ?: return
        val caption = pendingAlbumCaption
        val replyId = pendingAlbumReplyId
        pendingAlbumChat = null
        pendingAlbumCaption = ""
        pendingAlbumReplyId = 0
        if (resultCode != Activity.RESULT_OK || data == null) return
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        if (uris.size !in 2..10) {
            notify("Select 2–10 photos or videos for an album", true)
            return
        }
        activity.lifecycleScope.launch {
            val prepared = mutableListOf<PreparedAlbumItem>()
            try {
                withContext(Dispatchers.IO) {
                    val albumCacheDir = StorageManager.getCacheDirectory(activity)
                    uris.forEach { uri ->
                        host.takePickerUriPermission(uri)
                        val mime = activity.contentResolver.getType(uri).orEmpty()
                        val isVideo =
                            when {
                                mime.startsWith("image/") -> false
                                mime.startsWith("video/") -> true
                                else -> throw AlbumValidationException("Choose photos or videos only (2–10 items)")
                            }
                        val fallbackExt = if (isVideo) "mp4" else "jpg"
                        val suffix = ".${resolvePickedExtension(uri, fallbackExt)}"
                        val file = File.createTempFile("album_", suffix, albumCacheDir)
                        prepared.add(PreparedAlbumItem(file = file, isVideo = isVideo))
                        val stream =
                            activity.contentResolver.openInputStream(uri)
                                ?: throw AlbumValidationException("Cannot read selected media")
                        stream.use { source -> file.outputStream().use { target -> source.copyTo(target) } }
                        if (file.length() <= 0L) {
                            throw AlbumValidationException("Selected media file is empty")
                        }
                    }
                }
                if (activity.isDestroyed || activity.isFinishing) {
                    prepared.forEach { it.file.delete() }
                } else {
                    val dialogs = sendOptionsDialogs?.invoke()
                    val photoCount = prepared.count { !it.isVideo }
                    val videoCount = prepared.count { it.isVideo }
                    val trimmedCaption = caption.trim()
                    if (dialogs != null) {
                        dialogs.showMediaDeliveryMenu(
                            chat = chat,
                            title = formatAlbumDeliveryTitle(photoCount, videoCount),
                            normalLabel = "Send Album Now",
                            allowSpoiler = true,
                            allowViewOnce = false,
                            allowCaptionAbove = trimmedCaption.isNotEmpty(),
                            allowUncompressed = true,
                            uncompressedLabel = activity.getString(R.string.menu_send_options_send_album_as_files),
                            captionPreview = trimmedCaption,
                            onCancel = { prepared.forEach { it.file.delete() } },
                            onSelected = { selection -> dispatchAlbum(chat, prepared, caption, replyId, selection) },
                        )
                    } else {
                        dispatchAlbum(chat, prepared, caption, replyId, MediaDeliverySelection())
                    }
                }
            } catch (error: AlbumValidationException) {
                prepared.forEach { it.file.delete() }
                notify(error.userMessage, true)
            } catch (error: Exception) {
                prepared.forEach { it.file.delete() }
                if (error is kotlinx.coroutines.CancellationException) throw error
                notify(
                    com.teleflip.app.model.UserErrorFormatter.formatException(
                        error,
                        "Could not prepare album. Pick other photos or videos and try again.",
                    ),
                    true,
                )
            }
        }
    }

    private fun dispatchAlbum(
        chat: ChatModel,
        items: List<PreparedAlbumItem>,
        caption: String,
        replyId: Long,
        selection: MediaDeliverySelection,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(
                chat = chat,
                messageCount = items.size,
                onCancel = { items.forEach { it.file.delete() } },
            ) { paidStarCount ->
                sendAlbumWithPrice(chat, items, caption, replyId, selection, paidStarCount)
            }
        } else {
            sendAlbumWithPrice(chat, items, caption, replyId, selection, 0L)
        }
    }

    private fun sendAlbumWithPrice(
        chat: ChatModel,
        items: List<PreparedAlbumItem>,
        caption: String,
        replyId: Long,
        selection: MediaDeliverySelection,
        paidStarCount: Long,
    ) {
        val chatId = chat.id
        telegramManager.features.sendAlbum(
            chatId = chatId,
            items = items.map { AlbumMediaItem(path = it.file.absolutePath, isVideo = it.isVideo) },
            caption = caption,
            replyId = replyId,
            disableNotification = selection.disableNotification,
            schedulingState = selection.schedulingState,
            paidMessageStarCount = paidStarCount,
            hasSpoiler = selection.hasSpoiler,
            showCaptionAboveMedia = selection.showCaptionAboveMedia,
            sendWithoutCompression = selection.sendWithoutCompression,
        ) { result ->
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) {
                    if (result.isFailure) items.forEach { it.file.delete() }
                    return@runOnUiThread
                }
                if (result.isSuccess) {
                    handleAlbumSuccess(chatId, caption, replyId, selection)
                } else {
                    handleAlbumFailure(chat, items, caption, replyId, selection, result.exceptionOrNull()?.message)
                }
            }
        }
    }

    private fun handleAlbumSuccess(
        chatId: Long,
        caption: String,
        replyId: Long,
        selection: MediaDeliverySelection,
    ) {
        val toast =
            if (selection.sendWithoutCompression) {
                when {
                    selection.schedulingState is org.drinkless.tdlib.TdApi.MessageSchedulingStateSendWhenOnline ->
                        "Album scheduled without compression for when online"
                    selection.schedulingState != null -> "Album scheduled without compression"
                    selection.disableNotification -> "Album queued silently without compression"
                    else -> "Album queued without compression"
                }
            } else {
                when {
                    selection.schedulingState is org.drinkless.tdlib.TdApi.MessageSchedulingStateSendWhenOnline ->
                        "Album scheduled for when online"
                    selection.schedulingState != null -> "Album scheduled"
                    selection.disableNotification -> "Album queued silently"
                    selection.hasSpoiler -> "Spoiler album queued for sending"
                    else -> "Album queued for sending"
                }
            }
        notify(toast, false)
        if (host.activeChat()?.id == chatId &&
            host.composeInput()?.text?.toString() == caption &&
            host.activeReplyMessageId() == replyId
        ) {
            host.composeInput()?.setText("")
            host.clearReplyOrEditMode()
        }
    }

    private fun handleAlbumFailure(
        chat: ChatModel,
        items: List<PreparedAlbumItem>,
        caption: String,
        replyId: Long,
        selection: MediaDeliverySelection,
        errMsg: String?,
    ) {
        val handled =
            paidMessageSendCoordinator?.invoke()?.handleAlbumSendFailure(
                chat = chat,
                messageCount = items.size,
                errorMessage = errMsg,
            ) { retryStarCount ->
                sendAlbumWithPrice(chat, items, caption, replyId, selection, retryStarCount)
            } == true
        if (!handled) {
            items.forEach { it.file.delete() }
            notify(
                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(errMsg, "Album could not be sent."),
                true,
            )
        }
    }

    companion object {
        private val COMMON_MIME_EXTENSIONS =
            mapOf(
                "image/jpeg" to "jpg",
                "image/png" to "png",
                "image/webp" to "webp",
                "image/heic" to "heic",
                "image/heif" to "heif",
                "image/gif" to "gif",
                "video/mp4" to "mp4",
                "video/x-matroska" to "mkv",
                "video/webm" to "webm",
                "video/quicktime" to "mov",
                "video/3gpp" to "3gp",
            )
    }
}

internal fun formatAlbumDeliveryTitle(
    photoCount: Int,
    videoCount: Int,
): String {
    val parts =
        buildList {
            if (photoCount > 0) add(if (photoCount == 1) "1 photo" else "$photoCount photos")
            if (videoCount > 0) add(if (videoCount == 1) "1 video" else "$videoCount videos")
        }
    return if (parts.isEmpty()) "Send Album" else "Send Album (${parts.joinToString(", ")})"
}

private data class PreparedAlbumItem(
    val file: File,
    val isVideo: Boolean,
)

private class AlbumValidationException(
    val userMessage: String,
) : Exception(userMessage)
