package com.teleflip.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.media.MediaStoreMediaScanner
import com.teleflip.app.media.PickedMediaItem
import com.teleflip.app.media.RecentAttachmentScanner
import com.teleflip.app.media.stagePickedMediaPath
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.UiText
import com.teleflip.app.model.ViewCountLabel
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.storage.LegacyPublicStorage
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

    /** Active reply target id, 0 when not replying; media sends carry it. */
    fun activeReplyMessageId(): Long = 0L

    /** Clear reply mode after a media send consumed the reply target. */
    fun clearReplyOrEditMode() {}
}

/**
 * Live views for [ConversationMenus]; a getter because
 * `MainActivity` rebinds the compose field on every render.
 */
class ConversationMenusViews(
    val etComposeInput: () -> EditText?,
    val onInsertComposerEmoji: (String, StickerItem?) -> Unit = { _, _ -> },
)

/**
 * Conversation menus that do not belong to a bigger screen:
 * auto-delete timer, send-media picker, GIF/sticker pickers, bot
 * commands, reaction + custom-emoji pickers, and the call menu.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 29);
 * picker launchers, screen refresh, and call start stay in
 * `MainActivity` behind [ConversationMenusHost].
 */
@Suppress("LongParameterList")
class ConversationMenus(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val views: ConversationMenusViews,
    private val host: ConversationMenusHost,
    private val sendOptionsDialogs: (() -> SendOptionsDialogs)? = null,
    private val starsTopUpRecovery: (() -> StarsTopUpRecoveryCoordinator)? = null,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
    private val groupVoiceChatScreen: (() -> GroupVoiceChatScreen)? = null,
) {
    private val defaultLegacyAttachmentScanner: suspend (List<File?>, Set<String>?) -> List<File> = { dirs, allowedExts ->
        RecentAttachmentScanner.scanRecentFiles(roots = dirs, allowedExtensions = allowedExts)
    }

    internal var scanRecentAttachments: suspend (List<File?>, Set<String>?) -> List<File> =
        defaultLegacyAttachmentScanner

    internal var scanRecentMediaStoreAttachments: suspend (Boolean, Set<String>?) -> List<PickedMediaItem> = { isPhoto, allowedExts ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isPhoto) {
                MediaStoreMediaScanner.scanRecentImages(activity, allowedExts)
            } else {
                MediaStoreMediaScanner.scanRecentDocuments(activity, allowedExts)
            }
        } else {
            emptyList()
        }
    }

    private val paidReactionMenus by lazy {
        PaidReactionMenus(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            starsTopUpRecovery = starsTopUpRecovery,
        )
    }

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
        val presets = autoDeleteTimerPresets(chat.isSecretChat)
        val options =
            presets.mapIndexed { idx, (sec, label) ->
                val prefix = if (chat.selfDestructTimerSec == sec) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_conversation_menus_option, prefix, label)) {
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
                    showPhotoSendOptions(chat, PickedMediaItem.fromImageEntry(entry), caption)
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
        val allowedExts = if (isPhoto) setOf("jpg", "jpeg", "png", "webp", "gif") else null
        val browseOption = buildBrowseSystemOption(isPhoto, isSticker)
        val caption = views.etComposeInput()?.text?.toString()?.trim().orEmpty()
        val title = if (isPhoto) "Send Photo / Image" else "Send File / Document"
        val loadingOption = MenuOption(2, UiText.resource(R.string.menu_conversation_menus_loading_recent_files)) {}
        val dialog = OptionsMenuDialog(activity, title, listOf(browseOption, loadingOption))
        var scanJob: Job? = null
        dialog.setOnDismissListener { scanJob?.cancel() }
        dialog.show()
        scanJob =
            activity.lifecycleScope.launch(CoroutineFailureHandler.handler("ConversationMenus")) {
                val recentItems =
                    withContext(Dispatchers.IO) {
                        loadRecentAttachments(isPhoto, allowedExts)
                    }
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                val updated =
                    buildRecentMediaOptions(
                        chat = chat,
                        isPhoto = isPhoto,
                        isSticker = isSticker,
                        caption = caption,
                        browseOption = browseOption,
                        recentItems = recentItems,
                    )
                dialog.updateOptions(updated, preserveFocus = true)
            }
    }

    private suspend fun loadRecentAttachments(
        isPhoto: Boolean,
        allowedExts: Set<String>?,
    ): List<PickedMediaItem> {
        if (scanRecentAttachments === defaultLegacyAttachmentScanner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return scanRecentMediaStoreAttachments(isPhoto, allowedExts)
        }
        return scanRecentAttachments(legacyAttachmentDirs(isPhoto), allowedExts).map(PickedMediaItem::fromFile)
    }

    private fun buildBrowseSystemOption(
        isPhoto: Boolean,
        isSticker: Boolean,
    ): MenuOption =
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
        }

    private fun buildRecentMediaOptions(
        chat: ChatModel,
        isPhoto: Boolean,
        isSticker: Boolean,
        caption: String,
        browseOption: MenuOption,
        recentItems: List<PickedMediaItem>,
    ): List<MenuOption> {
        val options = mutableListOf(browseOption)
        recentItems.forEach { item ->
            val label = if (isPhoto) "📷 ${item.name}" else "📄 ${item.name}"
            options.add(
                MenuOption(options.size + 1, label) {
                    if (isSticker) {
                        confirmPaidSend(chat) { paidStarCount ->
                            stagePickedMediaPath(activity, "ConversationMenus", item, notify) { localPath ->
                                telegramManager.sendLocalSticker(
                                    chat.id,
                                    localPath,
                                    host.activeReplyMessageId(),
                                    paidMessageStarCount = paidStarCount,
                                )
                                if (host.activeReplyMessageId() != 0L) host.clearReplyOrEditMode()
                                if (caption.isNotEmpty()) {
                                    views.etComposeInput()?.setText("")
                                }
                            }
                        }
                    } else if (isPhoto) {
                        showPhotoSendOptions(chat, item, caption)
                    } else {
                        showDocumentSendOptions(chat, item, caption)
                    }
                },
            )
        }
        return options
    }

    private fun showPhotoSendOptions(
        chat: ChatModel,
        item: PickedMediaItem,
        caption: String,
    ) {
        val dispatch: (MediaDeliverySelection) -> Unit = { selection ->
            confirmPaidSend(chat) { paidStarCount ->
                stagePickedMediaPath(activity, "ConversationMenus", item, notify) { filePath ->
                    if (selection.sendWithoutCompression) {
                        telegramManager.sendDocument(
                            chat.id,
                            filePath,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            replyToMessageId = host.activeReplyMessageId(),
                            paidMessageStarCount = paidStarCount,
                            disableContentTypeDetection = true,
                        )
                    } else {
                        telegramManager.sendPhoto(
                            chat.id,
                            filePath,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            hasSpoiler = selection.hasSpoiler,
                            replyToMessageId = host.activeReplyMessageId(),
                            isViewOnce = selection.isViewOnce,
                            paidMessageStarCount = paidStarCount,
                            showCaptionAboveMedia = selection.showCaptionAboveMedia,
                        )
                    }
                    if (host.activeReplyMessageId() != 0L) host.clearReplyOrEditMode()
                    notify(formatMediaDeliveryToast("photo", item.name, selection), false)
                    if (caption.isNotEmpty()) {
                        views.etComposeInput()?.setText("")
                    }
                }
            }
        }
        val dialogs = sendOptionsDialogs?.invoke()
        if (dialogs != null) {
            dialogs.showMediaDeliveryMenu(
                chat = chat,
                title = "Send Photo",
                normalLabel = "📷 Send Photo",
                allowSpoiler = true,
                allowViewOnce = true,
                allowCaptionAbove = caption.isNotEmpty(),
                allowUncompressed = true,
                captionPreview = caption,
                onSelected = dispatch,
            )
        } else {
            val sendOptions =
                buildList {
                    add(MenuOption(1, UiText.resource(R.string.menu_conversation_menus_send_photo)) { dispatch(MediaDeliverySelection()) })
                    add(
                        MenuOption(
                            2,
                            UiText.resource(R.string.menu_conversation_menus_send_as_spoiler),
                        ) { dispatch(MediaDeliverySelection(hasSpoiler = true)) },
                    )
                    if (chat.chatType == ChatType.DIRECT && !chat.isSecretChat) {
                        add(
                            MenuOption(
                                3,
                                UiText.resource(R.string.menu_conversation_menus_1_send_view_once),
                            ) { dispatch(MediaDeliverySelection(isViewOnce = true)) },
                        )
                    }
                }
            OptionsMenuDialog(activity, "Send Photo", sendOptions).show()
        }
    }

    private fun showDocumentSendOptions(
        chat: ChatModel,
        item: PickedMediaItem,
        caption: String,
    ) {
        val dispatch: (MediaDeliverySelection) -> Unit = { selection ->
            confirmPaidSend(chat) { paidStarCount ->
                stagePickedMediaPath(activity, "ConversationMenus", item, notify) { filePath ->
                    telegramManager.sendDocument(
                        chat.id,
                        filePath,
                        caption,
                        disableNotification = selection.disableNotification,
                        schedulingState = selection.schedulingState,
                        replyToMessageId = host.activeReplyMessageId(),
                        paidMessageStarCount = paidStarCount,
                    )
                    if (host.activeReplyMessageId() != 0L) host.clearReplyOrEditMode()
                    notify(formatMediaDeliveryToast("document", item.name, selection), false)
                    if (caption.isNotEmpty()) {
                        views.etComposeInput()?.setText("")
                    }
                }
            }
        }
        val dialogs = sendOptionsDialogs?.invoke()
        if (dialogs != null) {
            dialogs.showMediaDeliveryMenu(chat, "Send Document", "📄 Send Document", allowSpoiler = false, onSelected = dispatch)
        } else {
            dispatch(MediaDeliverySelection())
        }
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
            replyToMessageId = host.activeReplyMessageId(),
            onReplyConsumed = { host.clearReplyOrEditMode() },
            paidMessageSendCoordinator = paidMessageSendCoordinator?.invoke(),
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

    internal fun showStickerPickerMenu(chat: ChatModel) {
        showMediaPickerBottomSheet(chat, MediaPickerBottomSheetDialog.TAB_STICKERS)
    }

    internal fun showGifPickerMenu(chat: ChatModel) {
        showMediaPickerBottomSheet(chat, MediaPickerBottomSheetDialog.TAB_GIFS)
    }

    fun showEmojiPickerMenu(chat: ChatModel) {
        commitInputEngines()
        showMediaPickerBottomSheet(chat, MediaPickerBottomSheetDialog.TAB_EMOJIS)
    }

    private fun showMediaPickerBottomSheet(
        chat: ChatModel,
        initialTab: Int,
    ) {
        val picker =
            MediaPickerBottomSheetDialog.newInstance(
                chatId = chat.id,
                replyToMessageId = host.activeReplyMessageId(),
                initialTab = initialTab,
                onInsertEmoji = { emoji -> views.onInsertComposerEmoji(emoji, null) },
                onInsertCustomEmoji = { item -> views.onInsertComposerEmoji(item.emoji, item) },
                onReplyConsumed = { host.clearReplyOrEditMode() },
            )
        picker.show(activity.supportFragmentManager, "media_picker")
    }

    fun showBotCommandsMenu(chat: ChatModel) {
        host.showBotCommands(chat)
    }

    fun showReactionPickerDialog(msg: MessageModel) {
        telegramManager.fetchAvailableReactions(msg.chatId, msg.id) { available ->
            if (activity.isFinishing || activity.isDestroyed) return@fetchAvailableReactions
            val currentMsg =
                telegramManager.messages.value[msg.chatId]?.find { it.id == msg.id } ?: msg
            val canViewReactors = canViewMessageReactors(currentMsg)
            val hasPaidReactors = currentMsg.paidReactors.isNotEmpty()
            val hasSentPaidReaction = hasUserSentPaidReaction(currentMsg)

            val noSendableOptions =
                available.options.isEmpty() && !available.allowCustomEmoji && !available.allowPaidReaction
            if (available.unavailableReason != null && noSendableOptions) {
                val viewOnlyOptions =
                    buildViewOnlyReactionOptions(currentMsg, canViewReactors, hasPaidReactors, hasSentPaidReaction)
                if (viewOnlyOptions.isEmpty()) {
                    notify(available.unavailableReason, false)
                } else {
                    OptionsMenuDialog(activity, "Reactions", viewOnlyOptions).show()
                }
                return@fetchAvailableReactions
            }

            val options =
                buildReactionPickerOptions(
                    currentMsg = currentMsg,
                    available = available,
                    canViewReactors = canViewReactors,
                    hasPaidReactors = hasPaidReactors,
                    hasSentPaidReaction = hasSentPaidReaction,
                )
            if (options.isEmpty()) {
                notify("Reactions are disabled for this message", false)
            } else {
                OptionsMenuDialog(activity, "React to Message", options).show()
            }
        }
    }

    private fun buildViewOnlyReactionOptions(
        currentMsg: MessageModel,
        canViewReactors: Boolean,
        hasPaidReactors: Boolean,
        hasSentPaidReaction: Boolean,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        if (canViewReactors) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_view_reactions)) {
                    showMessageReactorsDialog(currentMsg)
                },
            )
        }
        if (hasPaidReactors) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_top_star_supporters, currentMsg.paidReactors.size)) {
                    paidReactionMenus.showLeaderboardDialog(currentMsg)
                },
            )
        }
        if (hasSentPaidReaction) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_change_star_reaction_privacy)) {
                    paidReactionMenus.showPrivacyPicker(currentMsg)
                },
            )
        }
        return options
    }

    private fun buildReactionPickerOptions(
        currentMsg: MessageModel,
        available: com.teleflip.app.telegram.AvailableReactionsResult,
        canViewReactors: Boolean,
        hasPaidReactors: Boolean,
        hasSentPaidReaction: Boolean,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        if (canViewReactors) {
            val totalCount = currentMsg.reactions.sumOf { it.totalCount.coerceAtLeast(1) }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_view_reactions_2, ViewCountLabel.compact(totalCount))) {
                    showMessageReactorsDialog(currentMsg)
                },
            )
        }
        if (available.allowPaidReaction) {
            val paidSummary = currentMsg.reactions.find { it.key == ReactionMapper.PAID_KEY }
            val countSuffix = paidSummary?.let { " (${ViewCountLabel.compact(it.totalCount)})" } ?: ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_send_star_reaction, countSuffix)) {
                    paidReactionMenus.showAmountPicker(currentMsg)
                },
            )
        }
        if (hasPaidReactors) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_top_star_supporters, currentMsg.paidReactors.size)) {
                    paidReactionMenus.showLeaderboardDialog(currentMsg)
                },
            )
        }
        if (hasSentPaidReaction) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_change_star_reaction_privacy)) {
                    paidReactionMenus.showPrivacyPicker(currentMsg)
                },
            )
        }
        available.options.forEach { choice ->
            val existing = currentMsg.reactions.find { it.key == choice.key }
            val isChosen = existing?.isChosen == true
            val prefix = if (isChosen) "✓ " else ""
            val countSuffix = existing?.let { " (${ViewCountLabel.compact(it.totalCount)})" } ?: ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_option_2, prefix, choice.label, countSuffix)) {
                    telegramManager.toggleMessageReaction(currentMsg.chatId, currentMsg.id, choice.key)
                    val actionMsg =
                        if (isChosen) "Removed ${choice.label} reaction" else "Reacted with ${choice.label}"
                    notify(actionMsg, false)
                },
            )
        }
        if (available.allowCustomEmoji || available.fromFallback) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_custom_emoji)) {
                    showCustomEmojiPickerDialog(currentMsg)
                },
            )
        }
        return options
    }

    fun showMessageReactorsDialog(
        msg: MessageModel,
        offset: String = "",
    ) {
        telegramManager.fetchMessageAddedReactions(msg.chatId, msg.id, offset = offset) { page ->
            if (activity.isFinishing || activity.isDestroyed) return@fetchMessageAddedReactions
            if (page == null || page.items.isEmpty()) {
                notify("No reaction details available", false)
                return@fetchMessageAddedReactions
            }
            val options = mutableListOf<MenuOption>()
            page.items.forEach { item ->
                val symbol =
                    if (item.reactionKey.startsWith(ReactionMapper.CUSTOM_EMOJI_PREFIX)) {
                        TelegramManager.getCustomEmojiSticker(item.reactionKey)?.emoji?.ifBlank { "✨" } ?: "✨"
                    } else {
                        ReactionMapper.displaySymbol(item.reactionKey) ?: item.reactionKey
                    }
                val suffix = if (item.isOutgoing) " (You)" else ""
                val label = "$symbol ${item.senderName}$suffix"
                options.add(
                    MenuOption(options.size + 1, label) {
                        notify(label, false)
                    },
                )
            }
            if (page.nextOffset.isNotBlank()) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_load_more)) {
                        showMessageReactorsDialog(msg, page.nextOffset)
                    },
                )
            }
            val title = "Reactions (${ViewCountLabel.compact(page.totalCount.coerceAtLeast(page.items.size))})"
            OptionsMenuDialog(activity, title, options).show()
        }
    }

    fun showCustomEmojiPickerDialog(msg: MessageModel) {
        telegramManager.fetchCustomEmojiStickers { customEmojis ->
            val options =
                customEmojis.mapIndexed { idx, item ->
                    val key = "${ReactionMapper.CUSTOM_EMOJI_PREFIX}${item.fileId}"
                    val hasReaction = msg.reactions.any { it.key == key && it.isChosen }
                    val prefix = if (hasReaction) "✓ " else ""
                    val label = "$prefix${item.emoji} ${item.setName}"
                    MenuOption(idx + 1, label) {
                        telegramManager.registerCustomEmojiSticker(key, item)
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
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            showGroupVoiceChatMenu(chat)
            return
        }
        if (chat.chatType != ChatType.DIRECT) {
            notify("Direct voice calling is only available for 1-on-1 chats", false)
            return
        }

        val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
        val phoneNumber = telegramManager.getUserPhoneNumber(userId)

        val options = mutableListOf(buildDialerOption(activity, phoneNumber, notify))

        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_conversation_menus_telegram_voice_call)) {
                notify("Connecting Telegram Voice Call to ${chat.title}...", false)
                host.initiateAudioCall(userId) { success, msg ->
                    if (success) {
                        notify("Calling ${chat.title}...", false)
                    } else {
                        notify(
                            com.teleflip.app.model.UserErrorFormatter.formatCallbackError(msg, "Could not start Telegram call."),
                            true,
                        )
                    }
                }
            },
        )

        OptionsMenuDialog(activity, "Call ${chat.title}", options).show()
    }

    fun showGroupVoiceChatMenu(chat: ChatModel) {
        GroupVoiceChatMenuHelper.showMenu(
            activity = activity,
            telegramManager = telegramManager,
            chat = chat,
            groupVoiceChatScreen = groupVoiceChatScreen,
            notify = notify,
        )
    }
}

private fun buildDialerOption(
    activity: AppCompatActivity,
    phoneNumber: String?,
    notify: (String, Boolean) -> Unit,
): MenuOption {
    val label =
        if (!phoneNumber.isNullOrBlank()) {
            UiText.resource(R.string.menu_conversation_menus_phone_call, phoneNumber)
        } else {
            UiText.resource(R.string.menu_conversation_menus_cellular_dialer)
        }
    return MenuOption(1, label) {
        val dialIntent =
            if (!phoneNumber.isNullOrBlank()) {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
            } else {
                Intent(Intent.ACTION_DIAL)
            }
        try {
            activity.startActivity(dialIntent)
        } catch (e: Exception) {
            notify(
                com.teleflip.app.model.UserErrorFormatter.formatException(e, "Could not open phone dialer."),
                true,
            )
        }
    }
}

private fun autoDeleteTimerPresets(isSecretChat: Boolean): List<Pair<Int, String>> =
    if (isSecretChat) {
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

private fun hasUserSentPaidReaction(msg: MessageModel): Boolean =
    msg.reactions.any { it.key == ReactionMapper.PAID_KEY && it.isChosen } ||
        msg.paidReactors.any { it.isMe }

private fun canViewMessageReactors(msg: MessageModel): Boolean =
    msg.reactions.isNotEmpty() &&
        (msg.canGetAddedReactions || msg.reactions.any { it.recentSenderIds.isNotEmpty() })

private fun legacyAttachmentDirs(isPhoto: Boolean): List<File?> =
    if (isPhoto) {
        LegacyPublicStorage.publicDirectories(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
    } else {
        LegacyPublicStorage.publicDirectories(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS)
    }
