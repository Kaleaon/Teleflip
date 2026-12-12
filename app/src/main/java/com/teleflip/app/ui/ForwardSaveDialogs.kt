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
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import java.io.File

/** Host seams for [ForwardSaveDialogs] that stay in MainActivity. */
interface ForwardSaveHost {
    fun showChatPickerDialog(
        title: String,
        chats: List<ChatModel>,
        onChatChosen: (ChatModel) -> Unit,
        onCancel: (() -> Unit)? = null,
        rowLabel: (ChatModel) -> String,
    )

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
) {
    fun showForwardDialog(msg: MessageModel) {
        val allChats = telegramManager.chats.value
        val targetChats = allChats.filter { it.id != msg.chatId }
        if (targetChats.isEmpty()) {
            notify("No other chats available to forward to", false)
            return
        }
        host.showChatPickerDialog(
            title = "Forward Message To...",
            chats = targetChats,
            onChatChosen = { chat -> showForwardCustomizationDialog(msg, chat) },
            rowLabel = { chat -> "↪ ${chat.title} (${chat.chatType})" },
        )
    }

    private fun showForwardCustomizationDialog(
        msg: MessageModel,
        targetChat: ChatModel,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
    ) {
        val options = mutableListOf<MenuOption>()
        val hasCaption = msg.mediaType != MediaType.NONE && msg.mediaCaption.isNotBlank()

        val senderLabel = if (sendCopy) "✓ Hide Sender Name" else "Hide Sender Name"
        options.add(
            MenuOption(options.size + 1, senderLabel) {
                showForwardCustomizationDialog(
                    msg = msg,
                    targetChat = targetChat,
                    sendCopy = !sendCopy,
                    removeCaption = removeCaption,
                )
            },
        )

        if (hasCaption) {
            val captionLabel = if (removeCaption) "✓ Remove Caption" else "Remove Caption"
            options.add(
                MenuOption(options.size + 1, captionLabel) {
                    showForwardCustomizationDialog(
                        msg = msg,
                        targetChat = targetChat,
                        sendCopy = sendCopy,
                        removeCaption = !removeCaption,
                    )
                },
            )
        }

        options.add(
            MenuOption(options.size + 1, "Send Message") {
                telegramManager.forwardMessage(
                    fromChatId = msg.chatId,
                    toChatId = targetChat.id,
                    messageId = msg.id,
                    sendCopy = sendCopy,
                    removeCaption = removeCaption,
                ) { success ->
                    if (success) {
                        notify("Forwarded to ${targetChat.title}", false)
                    } else {
                        notify("Failed to forward message", true)
                    }
                }
            },
        )

        OptionsMenuDialog(activity, "Forward Options (${targetChat.title})", options).show()
    }

    fun saveMessageToDevice(msg: MessageModel) {
        if (!ensurePublicDownloadsPermission()) return
        val path = msg.mediaFilePath
        if (msg.mediaType != MediaType.NONE && !path.isNullOrBlank() && File(path).exists()) {
            saveMediaMessageToDevice(msg, File(path))
        } else if (msg.mediaFileId != 0) {
            host.withDownloadedMedia(msg) { saveMessageToDevice(it) }
        } else if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) {
            saveTextNoteToDevice(msg)
        } else {
            notify("Nothing to save in this message", false)
        }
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
        val granted =
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        if (!com.teleflip.app.storage.DownloadDirectory.needsStoragePermissionAsk(Build.VERSION.SDK_INT, granted)) {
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
    private fun saveMediaMessageToDevice(
        msg: MessageModel,
        sourceFile: File,
    ) {
        try {
            val displayName = mediaSaveDisplayName(msg, sourceFile)
            val useSdCard =
                com.teleflip.app.storage.StorageManager.getSelectedStorageType(activity) == com.teleflip.app.storage.StorageLocationType.SD_CARD
            if (!useSdCard && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // MAN-02: on Android 10+ the raw File write to a public
                // folder is scoped-storage blocked, so save through
                // MediaStore instead — same folders as the legacy path
                // (Pictures/TeleFlip, Music/TeleFlip, ...), already
                // indexed, no storage permission needed. The SD-card
                // branch and API 28 and below keep the File path.
                val target =
                    com.teleflip.app.storage.MediaSaveTarget.forMedia(
                        com.teleflip.app.storage.MediaSaveTarget.kindFor(msg.mediaType.name),
                        sourceFile.extension,
                        Build.VERSION.SDK_INT,
                    )
                val uri =
                    target?.let {
                        com.teleflip.app.storage.MediaStoreSaver.saveFile(activity, sourceFile, displayName, it)
                    }
                if (uri != null && target != null) {
                    notify("Saved to ${target.relativePath}/$displayName", false)
                } else {
                    notify("Failed to save file", true)
                }
            } else {
                val publicDir = legacyMediaSaveDir(msg, useSdCard)
                if (!publicDir.exists()) {
                    publicDir.mkdirs()
                }
                val destFile = File(publicDir, displayName)

                sourceFile.copyTo(destFile, overwrite = true)

                MediaScannerConnection.scanFile(
                    activity,
                    arrayOf(destFile.absolutePath),
                    null,
                ) { scannedPath, _ ->
                    Log.i("TeleFlip", "Media indexed: $scannedPath")
                }

                notify("Saved to ${publicDir.name}/${destFile.name}", false)
            }
        } catch (e: Exception) {
            Log.e("TeleFlip", "Failed to save file: ${e.message}", e)
            notify("Failed to save file: ${e.message}", true)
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
            return com.teleflip.app.storage.StorageManager.getDownloadDirectory(activity)
        }
        val targetDirType =
            when (msg.mediaType) {
                MediaType.PHOTO, MediaType.STICKER, MediaType.ANIMATION -> Environment.DIRECTORY_PICTURES
                MediaType.VOICE, MediaType.AUDIO -> Environment.DIRECTORY_MUSIC
                MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
        return File(Environment.getExternalStoragePublicDirectory(targetDirType), "TeleFlip")
    }

    // MAN-02 split: the text-note half of saveMessageToDevice.
    private fun saveTextNoteToDevice(msg: MessageModel) {
        try {
            val noteName = "TeleFlip_Note_${msg.id}.txt"
            val noteContent = "Chat: ${host.activeChatTitle()}\nSender: ${msg.senderName}\nTime: ${msg.time}\n\n${msg.text}\n"
            val useSdCard =
                com.teleflip.app.storage.StorageManager.getSelectedStorageType(activity) == com.teleflip.app.storage.StorageLocationType.SD_CARD
            if (!useSdCard && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // MAN-02: same MediaStore route as the media branch
                // above — the note lands in the public Downloads folder
                // on Android 10+, where the File path is blocked.
                val target = com.teleflip.app.storage.MediaSaveTarget.forTextNote(Build.VERSION.SDK_INT)
                val uri =
                    target?.let {
                        com.teleflip.app.storage.MediaStoreSaver.writeText(activity, noteName, it, noteContent)
                    }
                if (uri != null && target != null) {
                    notify("Saved note to ${target.relativePath}/$noteName", false)
                } else {
                    notify("Failed to save note", true)
                }
            } else {
                val publicDir = com.teleflip.app.storage.StorageManager.getDownloadDirectory(activity)
                if (!publicDir.exists()) {
                    publicDir.mkdirs()
                }
                val destFile = File(publicDir, noteName)
                destFile.writeText(noteContent)

                MediaScannerConnection.scanFile(
                    activity,
                    arrayOf(destFile.absolutePath),
                    null,
                    null,
                )
                notify("Saved note to ${publicDir.name}/${destFile.name}", false)
            }
        } catch (e: Exception) {
            Log.e("TeleFlip", "Failed to save note: ${e.message}", e)
            notify("Failed to save note: ${e.message}", true)
        }
    }

    private companion object {
        // Mirrors MainActivity.REQ_STORAGE_PERM (outcome toast there).
        const val STORAGE_PERMISSION_REQUEST_CODE = 1004
    }
}
