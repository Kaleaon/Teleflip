package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.ProfilePhotoItem
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

/**
 * Builds and launches the full-size profile photo gallery in [MediaViewerDialog],
 * including live file-update wiring for on-demand 640x640 avatar downloads.
 */
internal object ProfilePhotoGalleryLauncher {
    fun open(
        activity: AppCompatActivity,
        chat: ChatModel,
        profile: ChatProfile?,
        telegramManager: TelegramManager,
        mediaMessageActions: MediaMessageActions,
        notify: (String, Boolean) -> Unit,
    ) {
        val displayTitle = profile?.title?.ifBlank { chat.title } ?: chat.title
        val photos = resolveProfilePhotos(chat, profile)
        if (photos.isEmpty()) {
            notify("No profile photo", false)
            return
        }

        val playlist = buildPlaylist(chat.id, displayTitle, photos)
        var viewer: MediaViewerDialog? = null
        val stepHandler: ((Int) -> Boolean)? =
            if (playlist.size > 1) {
                { delta -> viewer?.stepPicture(delta) ?: false }
            } else {
                null
            }
        viewer =
            mediaMessageActions.openMediaViewer(
                msg = playlist.first(),
                playlist = playlist,
                playlistPosition = 0,
                onStepAdjacent = stepHandler,
                titleProvider = { msg, idx, count ->
                    if (count > 1) "${msg.senderName} · ${idx + 1} / $count" else msg.senderName
                },
            )
        attachDownloadListener(
            activity = activity,
            chatId = chat.id,
            displayTitle = displayTitle,
            photos = photos,
            telegramManager = telegramManager,
            viewer = viewer,
        )
    }

    private fun resolveProfilePhotos(
        chat: ChatModel,
        profile: ChatProfile?,
    ): List<ProfilePhotoItem> {
        val history = profile?.profilePhotos.orEmpty()
        if (history.isNotEmpty()) return history
        val fallbackPath = (profile?.avatarPath ?: chat.avatarPath)?.takeIf { it.isNotBlank() }
        return if (fallbackPath != null) {
            listOf(ProfilePhotoItem(fileId = chat.avatarFileId, localPath = fallbackPath))
        } else {
            emptyList()
        }
    }

    private fun buildPlaylist(
        chatId: Long,
        displayTitle: String,
        photos: List<ProfilePhotoItem>,
    ): List<MessageModel> {
        val total = photos.size
        return photos.mapIndexed { idx, item ->
            val caption =
                if (total > 1) {
                    "Profile photo ${idx + 1} of $total · D-pad ◀ ▶ to browse"
                } else {
                    "$displayTitle · Profile photo"
                }
            MessageModel(
                id = -(idx + 1L),
                chatId = chatId,
                senderName = displayTitle,
                text = caption,
                time = "",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaCaption = caption,
                mediaFilePath = item.localPath,
                mediaFileId = item.fileId,
            )
        }
    }

    private fun attachDownloadListener(
        activity: AppCompatActivity,
        chatId: Long,
        displayTitle: String,
        photos: List<ProfilePhotoItem>,
        telegramManager: TelegramManager,
        viewer: MediaViewerDialog,
    ) {
        val watchedFileIds = photos.mapNotNull { it.fileId.takeIf { id -> id > 0 } }.toSet()
        if (watchedFileIds.isEmpty()) return

        val fileListener: (TdApi.File) -> Unit = { file ->
            val path = file.local?.path
            val isReady = file.id in watchedFileIds && file.local?.isDownloadingCompleted == true && !path.isNullOrBlank()
            if (isReady) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        viewer.updateMessage(
                            MessageModel(
                                id = 0L,
                                chatId = chatId,
                                senderName = displayTitle,
                                text = "",
                                time = "",
                                isOutbound = false,
                                mediaType = MediaType.PHOTO,
                                mediaFilePath = path,
                                mediaFileId = file.id,
                            ),
                        )
                    }
                }
            }
        }
        telegramManager.addFileUpdateListener(fileListener)
        viewer.setOnDismissListener {
            telegramManager.removeFileUpdateListener(fileListener)
        }
    }
}
