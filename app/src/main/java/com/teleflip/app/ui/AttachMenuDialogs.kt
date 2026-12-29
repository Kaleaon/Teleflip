package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesLabels
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.SendAsPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Host seam for [AttachMenuDialogs] compose/media rows: recording,
 * dictation, and picker flows that still live in `MainActivity`.
 */
interface AttachComposeHost {
    fun pasteClipboard(text: String)

    fun initiateCall(chat: ChatModel)

    fun startVoiceRecording(chat: ChatModel)

    fun startVideoNote(chat: ChatModel)

    fun startDictation(chat: ChatModel)

    fun showSendMediaPicker(
        chat: ChatModel,
        isPhoto: Boolean,
    )

    fun sendLocation(chat: ChatModel)

    fun showGifStickerPicker(
        chat: ChatModel,
        initialIsGif: Boolean,
    )
}

/**
 * Host seam for [AttachMenuDialogs] chat rows: bot, group, profile,
 * search, and mute-state flows that still live in `MainActivity`.
 */
@Suppress("ComplexInterface", "TooManyFunctions")
interface AttachChatHost {
    fun showBotCommands(chat: ChatModel)

    fun showQuickReplies(chat: ChatModel)

    fun showMentionPicker(chat: ChatModel)

    fun showGroupMembers(chat: ChatModel)

    fun showGroupInfoEdit(chat: ChatModel)

    fun showRecentActions(chat: ChatModel)

    fun showSelfDestructTimer(chat: ChatModel)

    fun showProfile(chat: ChatModel)

    fun showSearchInChat(chat: ChatModel)

    fun showJumpToDate(chat: ChatModel)

    fun isChatMuted(chatId: Long): Boolean
}

/**
 * Host seam for [AttachMenuDialogs] history/admin rows: import,
 * export, clear, album, formatted draft, and report flows that
 * still live in `MainActivity`.
 */
interface AttachHistoryHost {
    fun showImportCloudHistory(chat: ChatModel)

    fun showExportChatHistory(chat: ChatModel)

    fun showClearChatHistory(chat: ChatModel)

    fun pickPhotoAlbum(chat: ChatModel)

    fun showFormattingMenu()

    fun showDeleteChat(chat: ChatModel)

    fun showReportChat(chat: ChatModel)
}

/**
 * The already-extracted dialog holders the Attach & Actions menu
 * delegates to, grouped so [AttachMenuDialogs] stays under the
 * constructor-parameter threshold.
 */
class AttachMenuMenus(
    val featureMenus: TelegramFeatureMenus,
    val sendOptionsDialogs: SendOptionsDialogs,
    val forumTopicDialogs: ForumTopicDialogs,
    val chatMuteBlockedUsersDialogs: ChatMuteBlockedUsersDialogs,
    val sharedMediaDialogs: SharedMediaDialogs,
    val savedMessagesDialogs: (() -> SavedMessagesDialogs)? = null,
    val directMessagesTopicDialogs: (() -> DirectMessagesTopicDialogs)? = null,
    val openConversation: ((ChatModel) -> Unit)? = null,
    val overflowJumpActions: () -> List<OverflowJumpAction> = { emptyList() },
)

/**
 * The conversation Attach & Actions menu: paste, call, voice /
 * video-note / dictation, media and file pickers, poll / dice /
 * location / GIF / sticker, bot commands and Mini App, symbols,
 * quick replies, forum topics, members, mute, profile, send
 * options, search, jump-to-date, shared media, history
 * import / export / clear, album, contact, select, scheduled,
 * formatted draft, join / leave, and report.
 *
 * CODE-01 slice 6 (standards gap list §5): extracted from
 * `MainActivity` (the one 219-line method is split into three
 * section builders in the same option order, so the new file
 * carries no LongMethod/Cyclomatic baseline entries). Flows that
 * stay in `MainActivity` arrive through the three host seams; the
 * already-extracted dialog holders are passed in. Behaviour
 * unchanged: same options, same order, same gating.
 */
class AttachMenuDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val composeHost: AttachComposeHost,
    private val chatHost: AttachChatHost,
    private val historyHost: AttachHistoryHost,
    private val menus: AttachMenuMenus,
) {
    fun showAttachMenu(chat: ChatModel) {
        commitInputEngines()
        val options = mutableListOf<MenuOption>()
        addConnectionRecoveryOptions(options)
        addOverflowJumpOptions(options)
        addDirectMessagesEntryOptions(chat, options)
        addPasteOption(options)
        addPrimaryAttachOptions(chat, options)
        var dialogRef: OptionsMenuDialog? = null
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Attach",
                options = options,
                leftLabel = "Chat",
                onLeft = {
                    dialogRef?.dismiss()
                    showChatAndAdminMenu(chat)
                },
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun showMoreAttachmentsMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        addMoreAttachmentOptions(chat, options)
        OptionsMenuDialog(
            context = activity,
            title = "More Attachments",
            options = options,
            onCancel = { showAttachMenu(chat) },
        ).show()
    }

    fun showChatAndAdminMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        addDailyChatOptions(chat, options)
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_admin_history)) {
                showAdminAndHistoryMenu(chat)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "Chat",
            options = options,
            onCancel = { showAttachMenu(chat) },
        ).show()
    }

    private fun showAdminAndHistoryMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        addAdminAndHistoryOptions(chat, options)
        OptionsMenuDialog(
            context = activity,
            title = "Admin & History",
            options = options,
            onCancel = { showChatAndAdminMenu(chat) },
        ).show()
    }

    private fun showGroupAdminToolsMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_forum_topics_threads)) {
                menus.forumTopicDialogs.showForumTopicsMenu(chat)
            },
        )
        options.add(
            MenuOption(
                options.size + 1,
                GroupInfoEditPolicy.menuLabel(chat.chatType == ChatType.CHANNEL),
            ) {
                chatHost.showGroupInfoEdit(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_recent_actions)) {
                chatHost.showRecentActions(chat)
            },
        )
        if (chat.chatType == ChatType.GROUP) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_bot_commands)) {
                    chatHost.showBotCommands(chat)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_mention_member)) {
                    chatHost.showMentionPicker(chat)
                },
            )
        }
        val title = if (chat.chatType == ChatType.CHANNEL) "Channel Admin Tools" else "Group Admin Tools"
        OptionsMenuDialog(
            context = activity,
            title = title,
            options = options,
            onCancel = { showAdminAndHistoryMenu(chat) },
        ).show()
    }

    private fun addOverflowJumpOptions(options: MutableList<MenuOption>) {
        menus.overflowJumpActions().forEach { jumpAction ->
            options.add(
                MenuOption(options.size + 1, jumpAction.label) {
                    jumpAction.onInvoke()
                },
            )
        }
    }

    private fun addConnectionRecoveryOptions(options: MutableList<MenuOption>) {
        val isDegraded = ConnectionStatusPolicy.isDegraded(telegramManager.connectionState.value)
        val hasEnabledProxy = telegramManager.getEnabledProxy() != null
        if (!isDegraded && !hasEnabledProxy) return

        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_reconnect)) {
                telegramManager.retryConnection()
                notify("Reconnecting...", false)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_proxy_settings)) {
                ProxySettingsDialog(
                    context = activity,
                    telegramManager = telegramManager,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ).show()
            },
        )
    }

    private fun addPasteOption(options: MutableList<MenuOption>) {
        // Paste is a menu item because this phone has no touch long-press or
        // Ctrl+V: when something is copied, Paste appears at the top of the
        // menu and inserts at the compose cursor.
        val clipboardText =
            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(activity)
                ?.toString()
                .orEmpty()
        if (clipboardText.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_paste)) {
                    composeHost.pasteClipboard(clipboardText)
                },
            )
        }
    }

    private fun addPrimaryAttachOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_photo)) {
                composeHost.showSendMediaPicker(chat, isPhoto = true)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_video)) {
                menus.sendOptionsDialogs.showSendVideoOrGifPicker(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_file_document_plain)) {
                composeHost.showSendMediaPicker(chat, isPhoto = false)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_sticker_gif)) {
                composeHost.showGifStickerPicker(chat, initialIsGif = false)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_record_voice_message)) {
                composeHost.startVoiceRecording(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_quick_replies)) {
                chatHost.showQuickReplies(chat)
            },
        )
        if (chat.chatType == ChatType.DIRECT) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_call_contact_plain)) {
                    composeHost.initiateCall(chat)
                },
            )
        } else if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            val latestChat = telegramManager.chats?.value?.firstOrNull { it.id == chat.id } ?: chat
            val labelRes =
                if (latestChat.videoChatGroupCallId != 0) {
                    R.string.menu_voice_chat_join
                } else {
                    R.string.menu_voice_chat_entry
                }
            options.add(
                MenuOption(options.size + 1, UiText.resource(labelRes)) {
                    composeHost.initiateCall(latestChat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_more_attachments)) {
                showMoreAttachmentsMenu(chat)
            },
        )
    }

    private fun addMoreAttachmentOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_media_album_2_10_title)) {
                historyHost.pickPhotoAlbum(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_record_video_note)) {
                composeHost.startVideoNote(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_speech_to_text)) {
                composeHost.startDictation(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_share_a_contact_title)) {
                menus.featureMenus.contactPicker(chat.id)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_insert_formatting_title)) {
                historyHost.showFormattingMenu()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_create_poll)) {
                menus.sendOptionsDialogs.showCreatePollDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_create_checklist_plain)) {
                menus.sendOptionsDialogs.showCreateChecklistDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_dice_game_plain)) {
                menus.sendOptionsDialogs.showDiceGameMenu(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_gps_location)) {
                composeHost.sendLocation(chat)
            },
        )
    }

    private fun addDailyChatOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_view_profile_details)) {
                chatHost.showProfile(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_search_in_this_chat)) {
                chatHost.showSearchInChat(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_shared_media)) {
                menus.sharedMediaDialogs.showCategories(chat.id, chat.title)
            },
        )
        val isMuted = chatHost.isChatMuted(chat.id)
        val muteLabel = if (isMuted) "🔔 Unmute Notifications" else "🔇 Mute Notifications..."
        options.add(
            MenuOption(options.size + 1, muteLabel) {
                menus.chatMuteBlockedUsersDialogs.showChatMuteDialog(chat.id, isMuted, chat.title)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_send_options_silent_schedule)) {
                menus.sendOptionsDialogs.showSendOptionsMenu(chat)
            },
        )
        val latestChat = telegramManager.chats?.value?.firstOrNull { it.id == chat.id } ?: chat
        if (latestChat.hasMessageSenderChoice) {
            options.add(
                MenuOption(options.size + 1, SendAsPolicy.menuLabel(latestChat)) {
                    menus.sendOptionsDialogs.showSendAsPicker(latestChat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_select_messages)) {
                menus.featureMenus.selectMessages(chat)
            },
        )
        addContextChatOptions(chat, options)
    }

    private fun addContextChatOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        if (chat.chatType == ChatType.BOT) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_bot_commands)) {
                    chatHost.showBotCommands(chat)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_open_mini_app)) {
                    menus.featureMenus.miniApps.openMain(chat)
                },
            )
        }
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_group_members_admins)) {
                    chatHost.showGroupMembers(chat)
                },
            )
            if (!chat.isMember) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_join_group_channel)) {
                        menus.featureMenus.join(chat)
                    },
                )
            }
        }
        addSavedMessagesOptions(chat, options)
    }

    private fun addAdminAndHistoryOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            val adminToolsLabel = if (chat.chatType == ChatType.CHANNEL) "Channel Admin Tools..." else "Group Admin Tools..."
            options.add(
                MenuOption(options.size + 1, adminToolsLabel) {
                    showGroupAdminToolsMenu(chat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_auto_delete_timer)) {
                chatHost.showSelfDestructTimer(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_scheduled_messages_title)) {
                menus.featureMenus.scheduled(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_jump_to_date)) {
                chatHost.showJumpToDate(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_import_history_from_cloud)) {
                historyHost.showImportCloudHistory(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_export_chat_history_plain)) {
                historyHost.showExportChatHistory(chat)
            },
        )
        options.add(
            MenuOption(
                id = options.size + 1,
                title = UiText.resource(R.string.menu_attach_menu_dialogs_clear_chat_history),
                isDestructive = true,
            ) {
                historyHost.showClearChatHistory(chat)
            },
        )
        options.add(
            MenuOption(
                id = options.size + 1,
                title = ChatDeletionPolicy.deleteMenuLabel(chat),
                isDestructive = true,
            ) {
                historyHost.showDeleteChat(chat)
            },
        )
        if (!chat.isSecretChat) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = ReportChatPolicy.menuLabel(chat.title),
                    isDestructive = true,
                ) {
                    historyHost.showReportChat(chat)
                },
            )
        }
    }

    private fun addDirectMessagesEntryOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        if (chat.chatType == ChatType.CHANNEL && chat.hasDirectMessagesGroup) {
            options.add(
                MenuOption(options.size + 1, DirectMessagesLabels.MESSAGE_CHANNEL_ACTION) {
                    telegramManager.openChannelDirectMessages(chat.id) { dmChat, error ->
                        if (activity.isFinishing || activity.isDestroyed) return@openChannelDirectMessages
                        if (dmChat != null) {
                            menus.openConversation?.invoke(dmChat)
                        } else {
                            notify(error ?: "Could not open channel direct messages", true)
                        }
                    }
                },
            )
        }
        val dmDialogs = menus.directMessagesTopicDialogs?.invoke()
        if (chat.isAdministeredDirectMessagesGroup && dmDialogs != null) {
            options.add(
                MenuOption(options.size + 1, DirectMessagesLabels.TOPICS_INBOX_ACTION) {
                    dmDialogs.showTopicsInbox(chat)
                },
            )
        }
    }

    private fun addSavedMessagesOptions(
        chat: ChatModel,
        options: MutableList<MenuOption>,
    ) {
        val savedDialogs = menus.savedMessagesDialogs?.invoke()
        if (savedDialogs != null && (chat.isSavedMessages || telegramManager.isSavedMessagesChat(chat.id))) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_saved_messages_hub_topics)) {
                    savedDialogs.showSavedMessagesHub(chat)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_attach_menu_dialogs_filter_saved_messages_by_tag)) {
                    val active = telegramManager.activeSavedMessagesFilter.value
                    savedDialogs.showTagFilterMenu(chat, active.topicId, active.topicTitle)
                },
            )
        }
    }
}
