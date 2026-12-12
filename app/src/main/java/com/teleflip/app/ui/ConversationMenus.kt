package com.teleflip.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/** Host seams back into `MainActivity` for [ConversationMenus]. */
interface ConversationMenusHost {
    fun refreshAfterTimerChange(updated: ChatModel)

    fun pickerIntent(type: String): Intent

    fun launchStickerPicker(intent: Intent)

    fun launchPhotoPicker(intent: Intent)

    fun launchDocumentPicker(intent: Intent)

    fun showBotCommands(chat: ChatModel)

    fun initiateAudioCall(
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    )
}

/**
 * Live views for [ConversationMenus]; a getter because
 * `MainActivity` rebinds the compose field on every render.
 */
class ConversationMenusViews(
    val etComposeInput: () -> EditText?,
)

/**
 * Conversation menus that do not belong to a bigger screen:
 * auto-delete timer, send-media picker, GIF/sticker pickers, bot
 * commands, reaction + custom-emoji pickers, and the call menu.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 29);
 * picker launchers, screen refresh, and call start stay in
 * `MainActivity` behind [ConversationMenusHost].
 */
class ConversationMenus(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val views: ConversationMenusViews,
    private val host: ConversationMenusHost,
) {
    fun formatAutoDeleteTimer(sec: Int): String {
        return when {
            sec <= 0 -> "Off"
            sec == 5 -> "5s"
            sec == 15 -> "15s"
            sec == 30 -> "30s"
            sec == 60 -> "1m"
            sec == 3600 -> "1h"
            sec == 86400 -> "24 Hours"
            sec == 604800 -> "7 Days"
            sec == 2592000 -> "30 Days"
            sec % 86400 == 0 -> "${sec / 86400} Days"
            sec % 3600 == 0 -> "${sec / 3600} Hours"
            sec % 60 == 0 -> "${sec / 60}m"
            else -> "${sec}s"
        }
    }

    fun showSelfDestructTimerMenu(chat: ChatModel) {
        val presets =
            if (chat.isSecretChat) {
                listOf(
                    0 to "Off (Keep Messages)",
                    5 to "5 Seconds",
                    15 to "15 Seconds",
                    30 to "30 Seconds",
                    60 to "1 Minute",
                    3600 to "1 Hour",
                )
            } else {
                listOf(
                    0 to "Off (Keep Messages)",
                    86400 to "24 Hours",
                    604800 to "7 Days",
                    2592000 to "30 Days",
                )
            }
        val options =
            presets.mapIndexed { idx, (sec, label) ->
                val prefix = if (chat.selfDestructTimerSec == sec) "✓ " else ""
                MenuOption(idx + 1, "$prefix⏱️ $label") {
                    telegramManager.setSelfDestructTimer(chat.id, sec) { success, err, appliedSec ->
                        if (success) {
                            val updated = chat.copy(selfDestructTimerSec = appliedSec)
                            val timerLabel = formatAutoDeleteTimer(appliedSec)
                            notify(
                                if (appliedSec == 0) {
                                    "Auto-delete timer turned OFF"
                                } else {
                                    "Auto-delete timer set to $timerLabel"
                                },
                                false,
                            )
                            host.refreshAfterTimerChange(updated)
                        } else if (err != null) {
                            notify(err, true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "⏱️ Auto-Delete Timer", options).show()
    }

    fun showSendMediaPicker(
        chat: ChatModel,
        isPhoto: Boolean,
        isSticker: Boolean = false,
    ) {
        // Joe, Dec 12 2026: the send-photo list showed only file
        // names ("you really need to be able to see a picture to
        // decide which ones you're sending"). Photos now go through
        // the image browser in pick mode — capped 96px thumbnails,
        // SD scan off the UI thread, D-pad rows — with the system
        // gallery one LSK menu row away for anything outside the
        // scanned folders. Documents/stickers keep the name list.
        if (isPhoto && !isSticker) {
            val caption = views.etComposeInput()?.text?.toString()?.trim().orEmpty()
            ImageBrowserDialog(
                context = activity,
                onOpenImage = { _, _, _ -> },
                // Device-wide, not SD-only: internal DCIM/Pictures/
                // Downloads pictures get previews too.
                scanEntries = { ImageBrowserDialog.scanDeviceImages(activity) },
                onPickImage = { entry ->
                    telegramManager.sendPhoto(chat.id, entry.path, caption)
                    notify("Sending photo: ${entry.name}", false)
                    if (caption.isNotEmpty()) {
                        views.etComposeInput()?.setText("")
                    }
                },
                onBrowseSystem = {
                    try {
                        host.launchPhotoPicker(host.pickerIntent("image/*"))
                    } catch (e: Exception) {
                        notify("System file picker unavailable on this device", true)
                    }
                },
            ).show()
            return
        }
        val searchDirs =
            if (isPhoto) {
                listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                )
            } else {
                listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                )
            }

        val allowedExts =
            if (isPhoto) {
                setOf("jpg", "jpeg", "png", "webp", "gif")
            } else {
                setOf("pdf", "txt", "zip", "apk", "doc", "docx", "xls", "xlsx", "csv", "mp3", "mp4", "jpg", "png")
            }

        val recentFiles =
            searchDirs
                .filterNotNull()
                .filter { it.exists() && it.isDirectory }
                .flatMap { dir ->
                    dir.walkTopDown().maxDepth(2).filter { file ->
                        file.isFile && (isPhoto.not() || file.extension.lowercase() in allowedExts)
                    }.toList()
                }
                .sortedByDescending { it.lastModified() }
                .take(7)

        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, if (isPhoto) "📂 Browse System Gallery..." else "📂 Browse System Files...") {
                try {
                    val intent = host.pickerIntent(if (isPhoto) "image/*" else "*/*")
                    when {
                        isSticker -> host.launchStickerPicker(intent)
                        isPhoto -> host.launchPhotoPicker(intent)
                        else -> host.launchDocumentPicker(intent)
                    }
                } catch (e: Exception) {
                    notify("System file picker unavailable on this device", true)
                }
            },
        )

        val caption = views.etComposeInput()?.text?.toString()?.trim().orEmpty()
        recentFiles.forEach { file ->
            val label = if (isPhoto) "📷 ${file.name}" else "📄 ${file.name}"
            options.add(
                MenuOption(options.size + 1, label) {
                    if (isSticker) {
                        telegramManager.sendLocalSticker(chat.id, file.absolutePath)
                    } else if (isPhoto) {
                        telegramManager.sendPhoto(chat.id, file.absolutePath, caption)
                        notify("Sending photo: ${file.name}", false)
                    } else {
                        telegramManager.sendDocument(chat.id, file.absolutePath, caption)
                        notify("Sending document: ${file.name}", false)
                    }
                    if (caption.isNotEmpty()) {
                        views.etComposeInput()?.setText("")
                    }
                },
            )
        }

        val title = if (isPhoto) "Send Photo / Image" else "Send File / Document"
        OptionsMenuDialog(activity, title, options).show()
    }

    fun showGifStickerPickerDialog(
        chat: ChatModel,
        initialIsGif: Boolean = true,
    ) {
        commitInputEngines()
        GifStickerPickerDialog(
            context = activity,
            chat = chat,
            telegramManager = telegramManager,
            initialIsGif = initialIsGif,
        ).show()
    }

    internal fun showStickerPickerMenu(chat: ChatModel) {
        val picker = MediaPickerBottomSheetDialog.newInstance(chat.id)
        picker.show(activity.supportFragmentManager, "media_picker")
    }

    internal fun showGifPickerMenu(chat: ChatModel) {
        val picker = MediaPickerBottomSheetDialog.newInstance(chat.id)
        picker.show(activity.supportFragmentManager, "media_picker")
    }

    fun showBotCommandsMenu(chat: ChatModel) {
        host.showBotCommands(chat)
    }

    fun showReactionPickerDialog(msg: MessageModel) {
        val reactionChoices =
            listOf(
                "👍" to "👍 Thumbs Up",
                "❤️" to "❤️ Heart",
                "😂" to "😂 Laugh",
                "🔥" to "🔥 Fire",
                "🎉" to "🎉 Celebrate",
                "🙏" to "🙏 Thanks",
                "😢" to "😢 Sad",
                "👀" to "👀 Eyes",
            )
        val options = mutableListOf<MenuOption>()
        reactionChoices.forEachIndexed { idx, (emoji, label) ->
            val hasReaction = msg.reactions.contains(emoji)
            val prefix = if (hasReaction) "✓ " else ""
            options.add(
                MenuOption(idx + 1, "$prefix$label") {
                    telegramManager.toggleMessageReaction(msg.chatId, msg.id, emoji)
                    notify(if (hasReaction) "Removed $emoji reaction" else "Reacted with $emoji", false)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "✨ Custom Emoji...") {
                showCustomEmojiPickerDialog(msg)
            },
        )
        OptionsMenuDialog(activity, "React to Message", options).show()
    }

    fun showCustomEmojiPickerDialog(msg: MessageModel) {
        telegramManager.fetchCustomEmojiStickers { customEmojis ->
            val options =
                customEmojis.mapIndexed { idx, item ->
                    val key = "custom_emoji_${item.fileId}"
                    val hasReaction = msg.reactions.contains(key)
                    val prefix = if (hasReaction) "✓ " else ""
                    val label = "$prefix${item.emoji} ${item.setName}"
                    MenuOption(idx + 1, label) {
                        telegramManager.toggleMessageReaction(msg.chatId, msg.id, key)
                        notify(if (hasReaction) "Removed custom emoji reaction" else "Reacted with ${item.emoji}", false)
                    }
                }
            if (options.isEmpty()) {
                notify("No custom emojis available", false)
            } else {
                OptionsMenuDialog(activity, "Select Custom Emoji", options).show()
            }
        }
    }

    fun initiateCallFlow(chat: ChatModel) {
        if (chat.chatType != ChatType.DIRECT) {
            notify("Direct voice calling is only available for 1-on-1 chats", false)
            return
        }

        val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
        val phoneNumber = telegramManager.getUserPhoneNumber(userId)

        val options = mutableListOf<MenuOption>()

        if (!phoneNumber.isNullOrBlank()) {
            options.add(
                MenuOption(options.size + 1, "📞 Phone Call ($phoneNumber)") {
                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
                    try {
                        activity.startActivity(dialIntent)
                    } catch (e: Exception) {
                        notify("Could not open phone dialer: ${e.message}", true)
                    }
                },
            )
        } else {
            options.add(
                MenuOption(options.size + 1, "📞 Cellular Dialer") {
                    val dialIntent = Intent(Intent.ACTION_DIAL)
                    try {
                        activity.startActivity(dialIntent)
                    } catch (e: Exception) {
                        notify("Could not open phone dialer: ${e.message}", true)
                    }
                },
            )
        }

        options.add(
            MenuOption(options.size + 1, "📱 Telegram Voice Call") {
                notify("Connecting Telegram Voice Call to ${chat.title}...", false)
                host.initiateAudioCall(userId) { success, msg ->
                    if (success) {
                        notify("Calling ${chat.title}...", false)
                    } else {
                        notify(msg ?: "Telegram call failed", true)
                    }
                }
            },
        )

        OptionsMenuDialog(activity, "Call ${chat.title}", options).show()
    }
}
