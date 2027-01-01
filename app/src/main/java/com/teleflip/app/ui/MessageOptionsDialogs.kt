package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.browser.MessageEntities
import com.teleflip.app.browser.MessageEntity
import com.teleflip.app.browser.MessageEntityKind
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpMessageAssistMenuPolicy
import com.teleflip.app.media.VoiceOutputRoute
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DocumentMediaPolicy
import com.teleflip.app.model.ForwardJumpTarget
import com.teleflip.app.model.ForwardNavigationPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageOptionsTitlePolicy
import com.teleflip.app.model.MessageSharePolicy
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.QuoteReplyPolicy
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Compose-side host seams for [MessageOptionsDialogs]. */
@Suppress("ComplexInterface")
interface MessageComposeHost {
    fun resendMessage(msg: MessageModel)

    fun showReactionPicker(msg: MessageModel)

    fun startReply(msg: MessageModel)

    fun startQuotedReply(
        msg: MessageModel,
        quote: QuoteChunk,
    ) = startReply(msg)

    fun jumpToQuotedMessage(quotedMessageId: Long)

    fun isCaptionableMedia(msg: MessageModel): Boolean

    fun startEditing(msg: MessageModel)

    fun startReplacingMedia(msg: MessageModel) = Unit

    fun currentChat(): ChatModel?

    fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    )
}

/** MCP-assist host seams for [MessageOptionsDialogs]. */
interface MessageAssistHost {
    fun readAloud(msg: MessageModel)

    fun translate(msg: MessageModel)

    fun summarize(msg: MessageModel)

    suspend fun hasLocalPhotoFileAsync(msg: MessageModel): Boolean

    fun describeImage(msg: MessageModel)
}

/** Media/voice host seams for [MessageOptionsDialogs]. */
@Suppress("ComplexInterface")
interface MessageMediaHost {
    fun openMediaViewer(msg: MessageModel)

    fun handlePaidMedia(msg: MessageModel)

    fun showPollVote(msg: MessageModel)

    fun playVoice(msg: MessageModel)

    fun transcribeVoice(msg: MessageModel)

    fun setVoiceSpeed(
        msg: MessageModel,
        speed: Float,
    )

    fun toggleVoiceOutputRoute(msg: MessageModel) = Unit

    fun isMediaSpoilerRevealed(messageId: Long): Boolean

    fun revealMediaSpoiler(msg: MessageModel)

    fun openSharedStory(msg: MessageModel) = Unit
}

/** The three host seams, grouped (detekt interface thresholds). */
class MessageOptionsHosts(
    val compose: MessageComposeHost,
    val assist: MessageAssistHost,
    val media: MessageMediaHost,
    val showChecklistMenu: (MessageModel) -> Unit = {},
)

/**
 * The per-message actions menu (LSK on a focused message) and
 * its pin-with/without-notify sub-dialog.
 *
 * CODE-01 slice 15 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the compose /
 * MCP / media actions through [hosts], and the forward/save,
 * feature-menu and report menus through their existing dialog
 * holders. Behaviour unchanged: the same options in the same
 * order, D-pad rows with RSK back.
 */
@Suppress("LongParameterList")
class MessageOptionsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val forwardSaveDialogs: ForwardSaveDialogs,
    private val featureMenus: TelegramFeatureMenus,
    private val reportStatsDialogs: ReportStatsDialogs,
    private val voicePlayer: () -> VoicePlayer,
    private val hosts: MessageOptionsHosts,
    private val openDocument: (MessageModel) -> Unit = {},
    private val savedMessagesDialogs: (() -> SavedMessagesDialogs)? = null,
    private val shareMessage: (MessageModel) -> Unit = {},
) {
    private var menuOpenJob: Job? = null
    private var resolvedPhotoCheck: ResolvedPhotoCheck? = null

    private fun addVoicePlaybackOptions(
        options: MutableList<MenuOption>,
        msg: MessageModel,
        voiceActionLabel: String,
    ) {
        options.add(
            MenuOption(options.size + 1, voiceActionLabel) {
                hosts.media.playVoice(msg)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_speed_1_0x)) {
                hosts.media.setVoiceSpeed(msg, 1.0f)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_speed_1_25x)) {
                hosts.media.setVoiceSpeed(msg, 1.25f)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_speed_1_5x)) {
                hosts.media.setVoiceSpeed(msg, 1.5f)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_speed_2_0x)) {
                hosts.media.setVoiceSpeed(msg, 2.0f)
            },
        )
        options.add(
            voiceRouteMenuOption(options.size + 1, voicePlayer().currentOutputRoute) {
                hosts.media.toggleVoiceOutputRoute(msg)
            },
        )
    }

    fun showMessageOptionsMenu(msg: MessageModel) {
        val resolved = resolvedPhotoCheck?.takeIf { it.matches(msg) }
        resolvedPhotoCheck = null
        menuOpenJob?.cancel()
        menuOpenJob = null
        if (resolved == null) commitInputEngines()
        val isProtectedViewOnce = msg.isViewOnce || msg.isExpiredMedia
        val mcpConfig = McpStorage.getConfig(activity)
        val mcpConfigured = McpConfig.isConfigured(mcpConfig)
        if (resolved == null && needsAsyncPhotoCheck(msg, isProtectedViewOnce, mcpConfigured)) {
            menuOpenJob =
                activity.lifecycleScope.launch {
                    val hasLocalPhoto = hosts.assist.hasLocalPhotoFileAsync(msg)
                    menuOpenJob = null
                    if (activity.isFinishing || activity.isDestroyed) return@launch
                    resolvedPhotoCheck = ResolvedPhotoCheck(msg.chatId, msg.id, msg.mediaFilePath, hasLocalPhoto)
                    showMessageOptionsMenu(msg)
                }
            return
        }
        val options = mutableListOf<MenuOption>()

        val isVoiceOrAudio = msg.mediaType in setOf(MediaType.VOICE, MediaType.AUDIO)
        val isVoicePlaying = isVoiceOrAudio && msg.mediaFilePath != null && voicePlayer().isPlayingPath(msg.mediaFilePath)
        val isVoicePaused = isVoiceOrAudio && msg.mediaFilePath != null && voicePlayer().isPausedPath(msg.mediaFilePath)
        val promoteVoiceControls = isVoicePlaying || isVoicePaused

        if (msg.status == MessageStatus.FAILED) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_resend_message)) {
                    hosts.compose.resendMessage(msg)
                },
            )
        }

        if (promoteVoiceControls) {
            val voiceActionLabel = if (isVoicePlaying) "Pause Voice Note" else "Resume Voice Note"
            addVoicePlaybackOptions(options, msg, voiceActionLabel)
        }

        val activeChat = hosts.compose.currentChat()
        val isSavedMessages = activeChat != null && (activeChat.isSavedMessages || telegramManager.isSavedMessagesChat(activeChat.id))
        options.add(
            MenuOption(options.size + 1, if (isSavedMessages) "🏷 Tag Message (Emoji)" else "😊 React with Emoji") {
                hosts.compose.showReactionPicker(msg)
            },
        )
        if (activeChat != null && isSavedMessages && savedMessagesDialogs != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_set_rename_tag_label)) {
                    savedMessagesDialogs.invoke().showSavedMessageTagLabelPicker(activeChat, msg)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_reply_to_message)) {
                hosts.compose.startReply(msg)
            },
        )
        if (QuoteReplyPolicy.canQuoteMessage(msg)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_quote_part_reply)) {
                    showQuoteChunkPicker(msg)
                },
            )
        }
        // Joe, Dec 13 2026: from a group/channel message, jump
        // straight into a DM with its sender.
        if (!msg.isOutbound &&
            msg.senderUserId != 0L &&
            hosts.compose.currentChat()?.chatType in setOf(ChatType.GROUP, ChatType.CHANNEL)
        ) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_message, msg.senderName)) {
                    telegramManager.openDirectChat(msg.senderUserId) { directChat, error ->
                        if (directChat != null) {
                            hosts.compose.openConversation(directChat)
                        } else {
                            notify(error ?: "Could not open a chat with ${msg.senderName}", true)
                        }
                    }
                },
            )
        }
        if (msg.replyToMessageId != 0L) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_jump_to_quoted_message)) {
                    hosts.compose.jumpToQuotedMessage(msg.replyToMessageId)
                },
            )
        }
        addForwardJumpOption(options, msg, telegramManager, hosts.compose, notify)
        if (msg.isOutbound) {
            if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_edit_message)) {
                        hosts.compose.startEditing(msg)
                    },
                )
            } else if (hosts.compose.isCaptionableMedia(msg)) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_edit_caption)) {
                        hosts.compose.startEditing(msg)
                    },
                )
                if (!isProtectedViewOnce) {
                    options.add(
                        MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_replace_media)) {
                            hosts.compose.startReplacingMedia(msg)
                        },
                    )
                }
            }
        }
        options.add(
            MenuOption(options.size + 1, if (msg.isPinned) "📌 Unpin Message" else "📌 Pin Message") {
                if (msg.isPinned) {
                    telegramManager.togglePinMessage(msg.chatId, msg.id, msg.isPinned) { isNowPinned ->
                        notify(if (isNowPinned) "Message pinned" else "Message unpinned", false)
                    }
                } else {
                    showPinMessageOptionsDialog(msg)
                }
            },
        )
        val extractedEntities = MessageEntities.extract(msg)
        val codeEntities = extractedEntities.filter { it.kind == MessageEntityKind.CODE }
        addCopyOptions(options, msg, codeEntities)
        if (activeChat != null && activeChat.id == msg.chatId) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_select_messages)) {
                    featureMenus.selectMessages(activeChat, initialSelectedIds = setOf(msg.id))
                },
            )
        }
        val hasTextOrCaption = msg.text.isNotBlank() || msg.mediaCaption.isNotBlank()
        val canDescribePhoto = resolved?.hasLocalPhoto == true
        val assistVisibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = mcpConfig,
                ttsSource = McpStorage.getTtsSource(activity),
                hasTextOrCaption = hasTextOrCaption,
                canDescribePhoto = canDescribePhoto,
            )
        addTextAssistOptions(activity, options, msg, assistVisibility, hosts.assist)
        if (!isProtectedViewOnce) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_forward_message)) {
                    forwardSaveDialogs.showForwardDialog(msg)
                },
            )
        }
        if (MessageSharePolicy.canShare(msg)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_share_message)) {
                    shareMessage(msg)
                },
            )
        }

        val isMediaSpoilerHidden =
            !isProtectedViewOnce &&
                msg.hasSpoiler &&
                msg.mediaType in setOf(MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION) &&
                !hosts.media.isMediaSpoilerRevealed(msg.id)
        val viewableMedia =
            !msg.isExpiredMedia &&
                msg.mediaType in
                setOf(MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION, MediaType.STICKER)
        if (isMediaSpoilerHidden) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_reveal_spoiler_media)) {
                    hosts.media.revealMediaSpoiler(msg)
                },
            )
        } else if (viewableMedia) {
            val viewLabel = if (msg.isViewOnce) "🔒 View Once" else "🔍 View Full-Screen / Play Media"
            options.add(
                MenuOption(options.size + 1, viewLabel) {
                    hosts.media.openMediaViewer(msg)
                },
            )
        }
        if (assistVisibility.showDescribeImage) {
            options.add(
                MenuOption(options.size + 1, activity.getString(R.string.mcp_describe_image)) {
                    hosts.assist.describeImage(msg)
                },
            )
        }
        if (msg.storyId != 0 && msg.storySenderChatId != 0L) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_view_story)) {
                    hosts.media.openSharedStory(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.PAID_MEDIA) {
            if (msg.isPaidMediaLocked) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_unlock_content_stars, msg.starCount)) {
                        hosts.media.handlePaidMedia(msg)
                    },
                )
            } else {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_view_full_screen_play_media)) {
                        hosts.media.openMediaViewer(msg)
                    },
                )
            }
        }
        if (msg.mediaType == MediaType.INVOICE) {
            val invoiceActionLabel =
                if (msg.invoiceReceiptMessageId != 0L) {
                    "🧾 View Payment Receipt"
                } else {
                    "💳 Pay Invoice"
                }
            options.add(
                MenuOption(options.size + 1, invoiceActionLabel) {
                    featureMenus.payments.openInvoice(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.PAYMENT_RECEIPT) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_view_payment_receipt)) {
                    featureMenus.payments.showReceipt(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.PREMIUM_GIFT_CODE) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_inspect_redeem_gift_code)) {
                    featureMenus.giftCodes.openFromMessage(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.STAR_GIFT) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_inspect_manage_star_gift)) {
                    featureMenus.starGifts.openFromMessage(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.DOCUMENT) {
            val documentKind =
                DocumentMediaPolicy.classify(
                    msg.mediaMimeType,
                    msg.mediaFilePath ?: msg.text,
                )
            val documentLabel =
                when (documentKind) {
                    DocumentMediaPolicy.Kind.APK -> "📦 Install APK"
                    DocumentMediaPolicy.Kind.VIDEO,
                    DocumentMediaPolicy.Kind.GIF,
                    -> "▶ Play File"
                    DocumentMediaPolicy.Kind.IMAGE -> "🔍 View Photo File"
                    DocumentMediaPolicy.Kind.OTHER -> "📂 Open File"
                }
            options.add(
                MenuOption(options.size + 1, documentLabel) {
                    openDocument(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.POLL) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_vote_manage_poll)) {
                    hosts.media.showPollVote(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.CHECKLIST) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_open_manage_checklist)) {
                    hosts.showChecklistMenu(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.STICKER) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_save_sticker)) {
                    telegramManager.saveSticker(
                        fileId = msg.mediaFileId,
                        emoji = msg.stickerEmoji,
                        setName = "",
                        filePath = msg.mediaFilePath,
                    ) { success ->
                        activity.runOnUiThread {
                            notify(if (success) "Sticker saved" else "Could not save sticker", false)
                        }
                    }
                },
            )
            if (msg.stickerSetId != 0L) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_view_sticker_pack)) {
                        featureMenus.stickerPacks.openBySetId(msg.stickerSetId)
                    },
                )
            }
        }
        if (msg.mediaType == MediaType.ANIMATION) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_save_gif)) {
                    telegramManager.saveGif(
                        fileId = msg.mediaFileId,
                        duration = msg.durationSeconds,
                        caption = msg.mediaCaption.ifBlank { msg.text },
                        filePath = msg.mediaFilePath,
                    ) { success ->
                        activity.runOnUiThread {
                            notify(if (success) "GIF saved" else "Could not save GIF", false)
                        }
                    }
                },
            )
        }
        if (!isProtectedViewOnce) {
            if (msg.mediaType !in setOf(MediaType.NONE, MediaType.CONTACT, MediaType.INVOICE, MediaType.PAYMENT_RECEIPT, MediaType.PREMIUM_GIFT_CODE)) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_save_media_to_device)) {
                        forwardSaveDialogs.saveMessageToDevice(msg)
                    },
                )
            } else if (msg.text.isNotBlank()) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_save_text_to_file)) {
                        forwardSaveDialogs.saveMessageToDevice(msg)
                    },
                )
            }
        }

        if (msg.mediaType == MediaType.LOCATION) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_open_in_map_app)) {
                    LocationHelper.openLocation(activity, msg.latitude, msg.longitude, msg.venueTitle, msg.venueAddress)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_open_in_web_browser)) {
                    LocationHelper.openLocationInBrowser(activity, msg.latitude, msg.longitude, msg.venueTitle, msg.venueAddress)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_copy_google_maps_link)) {
                    LocationHelper.copyGoogleMapsLink(activity, msg.latitude, msg.longitude)
                },
            )
        }

        if (isVoiceOrAudio) {
            if (!promoteVoiceControls) {
                addVoicePlaybackOptions(options, msg, "Play Voice Note")
            }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_transcribe_voice_note)) {
                    hosts.media.transcribeVoice(msg)
                },
            )
        }

        if (extractedEntities.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_items_in_this_message)) {
                    featureMenus.entities(msg)
                },
            )
        }
        if (msg.formatting.orEmpty().any { it.kind == "spoiler" }) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_reveal_spoilers)) {
                    featureMenus.reveal(msg)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_save_to_saved_messages)) {
                featureMenus.save(msg)
            },
        )
        if (hosts.compose.currentChat()?.chatType in setOf(ChatType.GROUP, ChatType.CHANNEL)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_replies_comments)) {
                    featureMenus.replies(msg)
                },
            )
        }
        if (canShowReadInfo(msg)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_seen_by_read_info)) {
                    featureMenus.readInfo.show(msg)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_copy_message_link)) {
                featureMenus.link(msg)
            },
        )
        if (assistVisibility.showTranslate) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_translate_message)) {
                    when (assistVisibility.translateAction) {
                        McpMessageAssistMenuPolicy.TranslateAction.TELEGRAM_DIRECT -> featureMenus.translate(msg)
                        McpMessageAssistMenuPolicy.TranslateAction.PICKER ->
                            showTranslatePicker(activity, msg, featureMenus, hosts.assist) {
                                showMessageOptionsMenu(msg)
                            }
                    }
                },
            )
        }
        if (msg.hasBotButtons) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_bot_buttons)) {
                    featureMenus.buttons(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.CONTACT) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_open_contact)) {
                    featureMenus.contact(msg)
                },
            )
        }
        // Voice only: photo/video/animation/audio/document already
        // get "✏️ Edit Caption" above via isCaptionableMedia, so
        // listing them here showed two Edit-caption rows. Voice is
        // not in isCaptionableMedia, so this row is its only path
        // (featureMenus.caption also checks canBeEdited first).
        if (msg.isOutbound && msg.mediaType == MediaType.VOICE) {
            options.add(
                MenuOption(
                    options.size + 1,
                    UiText.resource(R.string.menu_message_options_dialogs_edit_caption_2),
                ) {
                    featureMenus.caption(msg)
                },
            )
        }
        if (!msg.isOutbound) {
            options.add(
                MenuOption(options.size + 1, ReportChatPolicy.messageMenuLabel()) {
                    val chat = hosts.compose.currentChat()
                    if (chat != null && chat.id == msg.chatId) {
                        reportStatsDialogs.showReportChatMenu(chat, longArrayOf(msg.id))
                    }
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_message_options_dialogs_delete_message)) {
                featureMenus.delete(msg)
            },
        )

        OptionsMenuDialog(
            activity,
            MessageOptionsTitlePolicy.title(msg.senderName, msg.text, msg.mediaCaption),
            options,
        ).apply {
            subtitleBanner = codeDetectionBanner(codeEntities)
        }.show()
    }

    private fun addCopyOptions(
        options: MutableList<MenuOption>,
        msg: MessageModel,
        codeEntities: List<MessageEntity>,
    ) {
        val copyChunks = QuoteReplyPolicy.extractChunks(QuoteReplyPolicy.extractSourceText(msg))
        val hasCopyPart = copyChunks.size > 1
        if (msg.text.isNotBlank() || msg.mediaCaption.isNotBlank()) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_message_options_dialogs_copy_text),
                    subtitle = if (codeEntities.isNotEmpty() || hasCopyPart) "Full message" else "",
                ) {
                    copyTextToClipboard(activity, "Telegram Message", msg.text.ifBlank { msg.mediaCaption }, notify, "Copied to clipboard")
                },
            )
        }
        if (codeEntities.isNotEmpty()) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_message_options_dialogs_copy_code),
                    subtitle = codeOptionSubtitle(codeEntities),
                ) {
                    if (codeEntities.size == 1) {
                        copyTextToClipboard(activity, "Telegram Code", codeEntities[0].value, notify, "Copied code to clipboard")
                    } else {
                        showCopyCodePicker(activity, codeEntities, notify) { showMessageOptionsMenu(msg) }
                    }
                },
            )
        }
        if (hasCopyPart) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_message_options_dialogs_copy_part),
                    subtitle = "Choose a line or sentence",
                ) {
                    showCopyChunkPicker(activity, copyChunks, notify) { showMessageOptionsMenu(msg) }
                },
            )
        }
    }

    fun showMediaViewerActionsMenu(
        msg: MessageModel,
        dismissViewer: () -> Unit,
        isButtonMode: Boolean = false,
        onToggleButtonMode: (() -> Unit)? = null,
    ) {
        commitInputEngines()
        val host =
            MediaViewerChatActionsHost(
                startReply = hosts.compose::startReply,
                showForwardDialog = forwardSaveDialogs::showForwardDialog,
                showReactionPicker = hosts.compose::showReactionPicker,
                isCaptionableMedia = hosts.compose::isCaptionableMedia,
                startEditing = hosts.compose::startEditing,
                saveMediaToDevice = forwardSaveDialogs::saveMessageToDevice,
                deleteMessage = featureMenus::delete,
                copyCaption = { caption -> MediaViewerActionsMenu.copyToClipboard(activity, caption, notify) },
                shareMessage = shareMessage,
            )
        MediaViewerActionsMenu.show(activity, msg, dismissViewer, host, isButtonMode, onToggleButtonMode)
    }

    private fun showQuoteChunkPicker(msg: MessageModel) {
        val chunks = QuoteReplyPolicy.extractChunks(QuoteReplyPolicy.extractSourceText(msg))
        if (chunks.isEmpty()) {
            hosts.compose.startReply(msg)
            return
        }
        val options =
            chunks.mapIndexed { index, chunk ->
                MenuOption(index + 1, QuoteReplyPolicy.formatMenuLabel(chunk)) {
                    hosts.compose.startQuotedReply(msg, chunk)
                }
            }
        OptionsMenuDialog(
            activity,
            "Quote Part & Reply",
            options,
            onCancel = { showMessageOptionsMenu(msg) },
        ).show()
    }

    private fun showPinMessageOptionsDialog(msg: MessageModel) {
        showPinMessageOptions(activity, telegramManager, msg, notify)
    }

    private fun canShowReadInfo(msg: MessageModel): Boolean = canShowMessageReadInfo(msg, hosts.compose.currentChat()?.chatType)
}

private data class ResolvedPhotoCheck(
    val chatId: Long,
    val messageId: Long,
    val mediaFilePath: String?,
    val hasLocalPhoto: Boolean,
) {
    fun matches(msg: MessageModel): Boolean = chatId == msg.chatId && messageId == msg.id && mediaFilePath == msg.mediaFilePath
}

private fun needsAsyncPhotoCheck(
    msg: MessageModel,
    isProtectedViewOnce: Boolean,
    mcpConfigured: Boolean,
): Boolean {
    if (isProtectedViewOnce || !mcpConfigured) return false
    return msg.mediaType == MediaType.PHOTO && !msg.mediaFilePath.isNullOrBlank()
}

private fun showPinMessageOptions(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    msg: MessageModel,
    notify: (String, Boolean) -> Unit,
) {
    val options =
        listOf(
            MenuOption(1, UiText.resource(R.string.menu_message_options_dialogs_pin_and_notify_members)) {
                telegramManager.togglePinMessage(
                    chatId = msg.chatId,
                    messageId = msg.id,
                    currentPinned = false,
                    disableNotification = false,
                ) { isNowPinned ->
                    notify(if (isNowPinned) "Message pinned" else "Message unpinned", false)
                }
            },
            MenuOption(2, UiText.resource(R.string.menu_message_options_dialogs_pin_silently)) {
                telegramManager.togglePinMessage(
                    chatId = msg.chatId,
                    messageId = msg.id,
                    currentPinned = false,
                    disableNotification = true,
                ) { isNowPinned ->
                    notify(if (isNowPinned) "Message pinned" else "Message unpinned", false)
                }
            },
        )
    OptionsMenuDialog(activity, "Pin Message", options).show()
}

private fun canShowMessageReadInfo(
    msg: MessageModel,
    chatType: ChatType?,
): Boolean {
    val isDelivered = msg.status == MessageStatus.SENT || msg.status == MessageStatus.READ
    return msg.isOutbound && isDelivered && (chatType == ChatType.GROUP || chatType == ChatType.DIRECT)
}

private fun addForwardJumpOption(
    options: MutableList<MenuOption>,
    msg: MessageModel,
    telegramManager: TelegramManager,
    composeHost: MessageComposeHost,
    notify: (String, Boolean) -> Unit,
) {
    val target = ForwardNavigationPolicy.resolveTarget(msg) ?: return
    val label =
        when (target) {
            is ForwardJumpTarget.Message ->
                UiText.resource(R.string.menu_message_options_dialogs_jump_to_original_message)
            is ForwardJumpTarget.Chat ->
                UiText.resource(R.string.menu_message_options_dialogs_open_original_chat)
            is ForwardJumpTarget.DirectUser ->
                UiText.resource(
                    R.string.menu_message_options_dialogs_message,
                    msg.forwardedFrom.ifBlank { "User" },
                )
        }
    options.add(
        MenuOption(options.size + 1, label) {
            navigateToForwardSource(
                msg = msg,
                telegramManager = telegramManager,
                openConversation = { chat, targetMessageId ->
                    composeHost.openConversation(chat, targetMessageId)
                },
                notify = notify,
            )
        },
    )
}

private fun addTextAssistOptions(
    activity: AppCompatActivity,
    options: MutableList<MenuOption>,
    msg: MessageModel,
    assistVisibility: McpMessageAssistMenuPolicy.Visibility,
    assistHost: MessageAssistHost,
) {
    if (assistVisibility.showReadAloud) {
        val readAloudSubtitle =
            if (assistVisibility.readAloudOnDeviceOnly) {
                activity.getString(R.string.mcp_read_aloud_on_device_subtitle)
            } else {
                ""
            }
        options.add(
            MenuOption(
                id = options.size + 1,
                title = activity.getString(R.string.mcp_read_aloud),
                subtitle = readAloudSubtitle,
            ) {
                assistHost.readAloud(msg)
            },
        )
    }
    if (assistVisibility.showSummarize) {
        options.add(
            MenuOption(options.size + 1, activity.getString(R.string.mcp_summarize)) {
                assistHost.summarize(msg)
            },
        )
    }
}

private fun showTranslatePicker(
    activity: AppCompatActivity,
    msg: MessageModel,
    featureMenus: TelegramFeatureMenus,
    assistHost: MessageAssistHost,
    onCancel: () -> Unit,
) {
    val options =
        listOf(
            MenuOption(1, activity.getString(R.string.mcp_translate_picker_telegram)) {
                featureMenus.translate(msg)
            },
            MenuOption(2, activity.getString(R.string.mcp_translate_picker_server)) {
                assistHost.translate(msg)
            },
        )
    OptionsMenuDialog(activity, "Translate message", options, onCancel = onCancel).show()
}

private fun showCopyCodePicker(
    activity: AppCompatActivity,
    codeEntities: List<MessageEntity>,
    notify: (String, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val options =
        codeEntities.mapIndexed { index, entity ->
            MenuOption(index + 1, entity.displayText, subtitle = entity.kind.actionSubtitle) {
                copyTextToClipboard(activity, "Telegram Code", entity.value, notify, "Copied code to clipboard")
            }
        }
    OptionsMenuDialog(activity, "Copy Code", options, onCancel = onCancel).show()
}

private fun showCopyChunkPicker(
    activity: AppCompatActivity,
    chunks: List<QuoteChunk>,
    notify: (String, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val options =
        chunks.mapIndexed { index, chunk ->
            MenuOption(index + 1, QuoteReplyPolicy.formatMenuLabel(chunk)) {
                copyTextToClipboard(activity, "Telegram Message", chunk.text, notify, "Copied to clipboard")
            }
        }
    OptionsMenuDialog(activity, "Copy Part", options, onCancel = onCancel).show()
}

private fun codeDetectionBanner(codeEntities: List<MessageEntity>): String? =
    when (codeEntities.size) {
        0 -> null
        1 -> "Code detected: ${codeEntities[0].displayText}"
        else -> "${codeEntities.size} code items detected"
    }

private fun codeOptionSubtitle(codeEntities: List<MessageEntity>): String =
    if (codeEntities.size == 1) {
        "${codeEntities[0].displayText} · ${MessageEntityKind.CODE.actionSubtitle}"
    } else {
        "${codeEntities.size} code items"
    }

private fun voiceRouteMenuOption(
    id: Int,
    route: VoiceOutputRoute,
    onToggle: () -> Unit,
): MenuOption {
    val labelRes =
        if (route == VoiceOutputRoute.EARPIECE) {
            R.string.menu_message_options_dialogs_switch_to_speaker
        } else {
            R.string.menu_message_options_dialogs_switch_to_earpiece
        }
    return MenuOption(id, UiText.resource(labelRes)) { onToggle() }
}

private fun copyTextToClipboard(
    activity: AppCompatActivity,
    label: String,
    text: String,
    notify: (String, Boolean) -> Unit,
    toastMessage: String,
) {
    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    notify(toastMessage, false)
}
