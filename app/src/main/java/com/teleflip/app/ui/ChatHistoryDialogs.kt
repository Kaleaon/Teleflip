package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InChatSearchSession
import com.teleflip.app.model.JumpToDatePolicy
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.ExportStage
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Host seam for [ChatHistoryDialogs]: the conversation-screen
 * state these flows check and poke (active chat, message list
 * focus/scroll) stays in `MainActivity`.
 */
interface ChatHistoryHost {
    fun isActiveConversation(chatId: Long): Boolean

    fun focusConversationMessage(messageId: Long)

    fun focusSearchResult(messageId: Long): Boolean

    fun startInChatSearchSession(
        session: InChatSearchSession,
        navigateToCurrent: Boolean = true,
    ) {}

    fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    )

    fun refreshImportedMessages(chatId: Long)

    fun scheduleClearChatHistory(
        chat: ChatModel,
        revoke: Boolean,
    )
}

/**
 * Chat-history flows: jump to date / jump to message, search in
 * chat, clear history, import history from cloud, and export
 * chat history.
 *
 * CODE-01 slice 7 (standards gap list §5): extracted verbatim from
 * `MainActivity`. Conversation state arrives through
 * [ChatHistoryHost]; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls,
 * the same progress dialogs.
 */
class ChatHistoryDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val scope: CoroutineScope,
    private val host: ChatHistoryHost,
) {
    fun showJumpToDateMenu(chat: ChatModel) {
        commitInputEngines()
        val options = mutableListOf<MenuOption>()
        for (preset in JumpToDatePolicy.PRESETS) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_history_dialogs_option, preset.label)) {
                    val epochSec =
                        JumpToDatePolicy.presetEpochSec(
                            preset,
                            System.currentTimeMillis(),
                            java.util.TimeZone.getDefault(),
                        )
                    jumpConversationToDate(chat, epochSec)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_history_dialogs_enter_date_yyyymmdd)) {
                KeypadTextDialog(activity, "Jump to date (YYYYMMDD)", numeric = true) { value ->
                    val epochSec =
                        JumpToDatePolicy.parseDateInput(
                            value,
                            System.currentTimeMillis(),
                            java.util.TimeZone.getDefault(),
                        )
                    if (epochSec == null) {
                        notify("Enter a real past date as YYYYMMDD, e.g. 20260115", true)
                    } else {
                        jumpConversationToDate(chat, epochSec)
                    }
                }.show()
            },
        )
        OptionsMenuDialog(activity, "📅 Jump to Date — ${chat.title}", options).show()
    }

    fun jumpConversationToDate(
        chat: ChatModel,
        epochSec: Int,
    ) {
        notify("Jumping to date...", false)
        telegramManager.jumpToDate(chat.id, epochSec) { messageId ->
            if (!host.isActiveConversation(chat.id)) return@jumpToDate
            if (messageId == null) {
                notify("No messages at that date", true)
                return@jumpToDate
            }
            host.focusConversationMessage(messageId)
        }
    }

    /** Shared-media selection: merge + scroll to the picked message. */
    fun jumpConversationToMessage(
        chatId: Long,
        messageId: Long,
    ) {
        if (!host.isActiveConversation(chatId)) return
        notify("Jumping to message...", false)
        telegramManager.jumpToMessage(chatId, messageId) { found ->
            if (!host.isActiveConversation(chatId)) return@jumpToMessage
            if (!found) {
                notify("That message is no longer available", true)
                return@jumpToMessage
            }
            host.focusConversationMessage(messageId)
        }
    }

    fun showSearchInChatDialog(
        chat: ChatModel,
        initialFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        initialSession: InChatSearchSession? = null,
    ) {
        commitInputEngines()
        SearchDialog(
            context = activity,
            telegramManager = telegramManager,
            onChatSelected = { selectedChat ->
                host.openConversation(selectedChat)
            },
            onMessageSelected = { chatId, messageId ->
                if (host.isActiveConversation(chatId)) {
                    if (!host.focusSearchResult(messageId)) {
                        jumpConversationToMessage(chatId, messageId)
                    }
                } else {
                    host.openConversation(chat, targetMessageId = messageId)
                }
            },
            scopedChat = chat,
            initialAttachmentFilter = initialSession?.attachmentFilter ?: initialFilter,
            onJumpToDate = { epochSec ->
                if (host.isActiveConversation(chat.id)) {
                    jumpConversationToDate(chat, epochSec)
                } else {
                    notify("Jumping to date...", false)
                    telegramManager.jumpToDate(chat.id, epochSec) { messageId ->
                        if (messageId == null) {
                            notify("No messages at that date", true)
                        } else {
                            host.openConversation(chat, targetMessageId = messageId)
                        }
                    }
                }
            },
            initialSearchSession = initialSession,
            onChatSearchSessionSelected = { session ->
                if (host.isActiveConversation(session.chatId)) {
                    host.startInChatSearchSession(session, navigateToCurrent = true)
                } else {
                    val targetId = session.currentMatch?.messageId
                    host.openConversation(chat, targetMessageId = targetId)
                    if (host.isActiveConversation(session.chatId)) {
                        host.startInChatSearchSession(session, navigateToCurrent = false)
                    }
                }
            },
        ).show()
    }

    fun showClearChatHistoryDialog(chat: ChatModel) {
        commitInputEngines()
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.CLEAR_HISTORY)
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = { scope ->
                host.scheduleClearChatHistory(chat, scope.revoke)
            },
        ).show()
    }

    fun showImportCloudHistoryDialog(chat: ChatModel) {
        commitInputEngines()
        PromptDialog(
            activity,
            PromptSpec(
                title = "📥 Import History from Cloud",
                message = "Fetch all previous messages and media for \"${chat.title}\" directly from Telegram cloud servers?",
                positive =
                    PromptAction("Import All") {
                        var importJob: Job? = null
                        val progressDialog =
                            ChatExportProgressDialog(activity) {
                                importJob?.cancel()
                            }
                        progressDialog.show()
                        importJob =
                            scope.launch {
                                try {
                                    val result =
                                        telegramManager.importChatHistoryFromCloud(
                                            chatId = chat.id,
                                            autoDownloadMedia = true,
                                            onProgress = { loadedMsgs, queuedMedia ->
                                                progressDialog.updateProgress(
                                                    ChatExportProgress(
                                                        stage = ExportStage.FETCHING_CLOUD_HISTORY,
                                                        messagesProcessed = loadedMsgs,
                                                        totalMessages = loadedMsgs,
                                                        mediaDownloaded = queuedMedia,
                                                        totalMedia = queuedMedia,
                                                        statusText = "Imported $loadedMsgs messages ($queuedMedia media queued)...",
                                                    ),
                                                )
                                            },
                                        )
                                    progressDialog.dismiss()
                                    notify("✅ Imported ${result.first} messages from cloud (${result.second} media syncing)", false)
                                    host.refreshImportedMessages(chat.id)
                                } catch (e: Exception) {
                                    progressDialog.dismiss()
                                    if (e !is kotlinx.coroutines.CancellationException) {
                                        notify(
                                            com.teleflip.app.model.UserErrorFormatter.formatException(
                                                e,
                                                "Could not import chat history. Try again.",
                                            ),
                                            true,
                                        )
                                    }
                                }
                            }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    fun showExportChatHistoryDialog(chat: ChatModel) {
        commitInputEngines()
        ChatExportDialog(activity, chat.id, chat.title) { options ->
            var exportJob: Job? = null
            val progressDialog =
                ChatExportProgressDialog(activity) {
                    exportJob?.cancel()
                }
            progressDialog.show()

            exportJob =
                scope.launch {
                    val result =
                        telegramManager.exportChatHistory(
                            chatId = chat.id,
                            chatTitle = chat.title,
                            options = options,
                            onProgress = { progress ->
                                progressDialog.updateProgress(progress)
                            },
                        )
                    if (result.isSuccess) {
                        val exportDir = result.getOrNull()
                        progressDialog.dismiss()
                        val targetName = if (options.targetStorageType == StorageLocationType.SD_CARD) "SD Card" else "Internal Storage"
                        PromptDialog(
                            activity,
                            PromptSpec(
                                title = "✅ Chat Downloaded to $targetName",
                                message =
                                    "Chat \"${chat.title}\" was successfully exported to:\n\n" +
                                        "${exportDir?.absolutePath}\n\n" +
                                        "Contains messages.html, messages.txt, messages.json, and downloaded media.",
                            ),
                        ).show()
                    } else {
                        progressDialog.dismiss()
                        val err = result.exceptionOrNull()
                        if (err !is kotlinx.coroutines.CancellationException) {
                            notify(
                                com.teleflip.app.model.UserErrorFormatter.formatException(
                                    err,
                                    "Could not download chat history. Try again.",
                                ),
                                true,
                            )
                        }
                    }
                }
        }.show()
    }
}
