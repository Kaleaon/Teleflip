package com.teleflip.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.browser.MessageEntities
import com.teleflip.app.browser.MessageEntity
import com.teleflip.app.browser.MessageEntityKind
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Unified message-entity picker and action dispatcher for
 * `@mention`, `#hashtag`, `/botcommand`, phone numbers, email
 * addresses, and URLs. Extracted as a sibling holder of
 * [TelegramFeatureMenus] to keep menu complexity bounded.
 */
@Suppress("LongParameterList")
class MessageEntityMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val browse: (String) -> Unit,
    private val openChat: (ChatModel) -> Unit,
    private val openMessage: (ChatModel, Long) -> Unit,
    private val currentChatProvider: () -> ChatModel?,
    private val hashtagSearchLauncher: () -> ((ChatModel?, String) -> Unit)?,
) {
    fun show(message: MessageModel) {
        val items = MessageEntities.extract(message)
        if (items.isEmpty()) {
            notify("No items in this message", false)
            return
        }
        if (items.size == 1) {
            dispatch(message, items[0])
            return
        }
        menu(
            "Items in this message",
            items.mapIndexed { i, entity ->
                MenuOption(
                    id = i + 1,
                    title = entity.displayText,
                    subtitle = entity.kind.actionSubtitle,
                ) {
                    dispatch(message, entity)
                }
            },
        )
    }

    internal fun dispatch(
        message: MessageModel,
        entity: MessageEntity,
    ) {
        when (entity.kind) {
            MessageEntityKind.URL -> confirm("Open link?", entity.value) { browse(entity.value) }
            MessageEntityKind.MENTION -> openMention(entity)
            MessageEntityKind.HASHTAG -> openHashtagSearch(message.chatId, entity.value)
            MessageEntityKind.BOT_COMMAND ->
                confirm("Run bot command?", entity.value) {
                    manager.sendMessage(chatId = message.chatId, text = entity.value)
                    notify("Sent ${entity.value}", false)
                }
            MessageEntityKind.PHONE ->
                confirm("Call phone number?", entity.value) {
                    launchExternalIntent(
                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(entity.value)}")),
                        "No dialer app available",
                    )
                }
            MessageEntityKind.EMAIL ->
                confirm("Send email?", entity.value) {
                    launchExternalIntent(
                        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(entity.value)}")),
                        "No email app available",
                    )
                }
            MessageEntityKind.CODE -> {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Code", entity.value))
                notify("Copied code to clipboard", false)
            }
        }
    }

    private fun openMention(entity: MessageEntity) {
        val onResolved: (ChatModel?, String?) -> Unit = { chat, error ->
            if (chat != null) {
                openChat(chat)
            } else {
                notify(error ?: "Could not open ${entity.displayText}", true)
            }
        }
        if (entity.userId != 0L) {
            manager.openDirectChat(entity.userId, onResolved)
        } else {
            manager.resolveAndCreateChat(entity.value, onResolved)
        }
    }

    private fun openHashtagSearch(
        chatId: Long,
        hashtag: String,
    ) {
        val chat = currentChatProvider()?.takeIf { it.id == chatId } ?: manager.chats.value.find { it.id == chatId }
        val customLauncher = hashtagSearchLauncher()
        if (customLauncher != null) {
            customLauncher(chat, hashtag)
            return
        }
        SearchDialog(
            context = activity,
            telegramManager = manager,
            onChatSelected = openChat,
            onMessageSelected = { selectedChatId, messageId ->
                val targetChat =
                    chat?.takeIf { it.id == selectedChatId }
                        ?: manager.chats.value.find { it.id == selectedChatId }
                if (targetChat != null) {
                    openMessage(targetChat, messageId)
                }
            },
            scopedChat = chat,
            initialQuery = hashtag,
        ).show()
    }

    private fun launchExternalIntent(
        intent: Intent,
        unavailableMessage: String,
    ) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            notify(unavailableMessage, true)
        }
    }
}
