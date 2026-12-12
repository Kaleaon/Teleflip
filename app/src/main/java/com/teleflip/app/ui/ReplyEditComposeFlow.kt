package com.teleflip.app.ui

import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/** Views the reply/edit + compose flow reads from MainActivity. */
interface ReplyEditComposeViews {
    fun etComposeInput(): EditText?

    fun layoutReplyEditBar(): View?

    fun tvReplyEditPreview(): TextView?

    fun layoutSlowModeBanner(): View?
}

/** MainActivity seams for the reply/edit + compose flow. */
interface ReplyEditComposeHost {
    fun activeReplyMessage(): MessageModel?

    fun setActiveReplyMessage(msg: MessageModel?)

    fun activeEditMessage(): MessageModel?

    fun setActiveEditMessage(msg: MessageModel?)

    fun activeChat(): ChatModel?

    fun updateComposeSoftkeys(chat: ChatModel)

    fun cancelDraftSync()

    fun formatting(
        chatId: Long,
        text: String,
        replyToId: Long,
        accepted: () -> Unit,
    )
}

/**
 * Reply/edit mode and outbound compose dispatch: starting and
 * clearing reply/edit, formatted-draft sending, and the send
 * path with slow-mode, edit, reply, silent, scheduled, and
 * effect handling. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 41); delegating stubs there keep the call
 * sites unchanged. The reply/edit state fields stay in
 * `MainActivity` behind [host] get/set seams (tests reflect
 * on them); toasts go through [notify].
 */
class ReplyEditComposeFlow(
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val views: ReplyEditComposeViews,
    private val host: ReplyEditComposeHost,
    private val mentionDraftTracker: MentionDraftTracker? = null,
) {
    fun startReplyToMessage(msg: MessageModel) {
        host.setActiveReplyMessage(msg)
        host.setActiveEditMessage(null)
        views.layoutReplyEditBar()?.visibility = View.VISIBLE
        val snippet = msg.text.ifBlank { msg.mediaCaption }.take(35)
        views.tvReplyEditPreview()?.text = "↩ Reply to ${msg.senderName}: $snippet"
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    fun isCaptionableMedia(msg: MessageModel?): Boolean {
        if (msg == null) return false
        return msg.mediaType == MediaType.PHOTO ||
            msg.mediaType == MediaType.VIDEO ||
            msg.mediaType == MediaType.DOCUMENT ||
            msg.mediaType == MediaType.ANIMATION ||
            msg.mediaType == MediaType.AUDIO
    }

    @androidx.annotation.VisibleForTesting
    fun startEditingMessage(msg: MessageModel) {
        mentionDraftTracker?.clear()
        host.setActiveEditMessage(msg)
        host.setActiveReplyMessage(null)
        views.layoutReplyEditBar()?.visibility = View.VISIBLE
        if (isCaptionableMedia(msg)) {
            views.tvReplyEditPreview()?.text = "✏️ Editing Caption: ${msg.mediaCaption.take(35)}"
            views.etComposeInput()?.setText(msg.mediaCaption)
            views.etComposeInput()?.setSelection(msg.mediaCaption.length)
        } else {
            views.tvReplyEditPreview()?.text = "✏️ Editing: ${msg.text.take(35)}"
            views.etComposeInput()?.setText(msg.text)
            views.etComposeInput()?.setSelection(msg.text.length)
        }
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    fun clearReplyOrEditMode() {
        val wasEditing = host.activeEditMessage() != null
        host.setActiveReplyMessage(null)
        host.setActiveEditMessage(null)
        views.layoutReplyEditBar()?.visibility = View.GONE
        if (wasEditing) {
            mentionDraftTracker?.clear()
            views.etComposeInput()?.setText("")
        }
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    fun sendFormattedDraft(chat: ChatModel) {
        commitInputEngines()
        if (host.activeEditMessage() != null) {
            notify("Finish editing before sending a formatted message", true)
        } else {
            val draft = views.etComposeInput()?.text?.toString().orEmpty()
            val reply = host.activeReplyMessage()?.id ?: 0
            host.formatting(chat.id, draft, reply) {
                if (host.activeChat()?.id == chat.id && views.etComposeInput()?.text?.toString() == draft && (host.activeReplyMessage()?.id ?: 0) == reply) {
                    mentionDraftTracker?.clear()
                    views.etComposeInput()?.setText("")
                    clearReplyOrEditMode()
                    telegramManager.saveChatDraft(chat.id, "")
                }
            }
        }
    }

    fun dispatchOutboundMessageWithOptions(
        chat: ChatModel,
        disableNotification: Boolean = false,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
    ) {
        commitInputEngines()
        host.cancelDraftSync()
        val rawText = views.etComposeInput()?.text?.toString().orEmpty()
        val text = rawText.trim()
        val editing = host.activeEditMessage()
        val replying = host.activeReplyMessage()
        if (text.isEmpty() && (editing == null || !isCaptionableMedia(editing))) {
            notify("Please enter a message first", false)
            views.etComposeInput()?.requestFocus()
            return
        }
        val remainingSlowModeSec = telegramManager.getSlowModeRemainingSeconds(chat.id)
        if (remainingSlowModeSec > 0) {
            val minutes = remainingSlowModeSec / 60
            val secs = remainingSlowModeSec % 60
            val formatted = String.format(java.util.Locale.US, "%02d:%02d", minutes, secs)
            val warningText = "Slow mode is active. Wait $formatted to send next message."
            notify(warningText, true)
            views.layoutSlowModeBanner()?.announceForAccessibility(warningText)
            return
        }
        if (editing != null) {
            if (isCaptionableMedia(editing)) {
                telegramManager.editMessageCaption(chat.id, editing.id, text) {
                    notify("Caption edited", false)
                }
            } else {
                telegramManager.editMessageText(chat.id, editing.id, text) {
                    notify("Message edited", false)
                }
            }
            mentionDraftTracker?.clear()
            clearReplyOrEditMode()
            views.etComposeInput()?.setText("")
        } else if (replying != null) {
            val entities = consumeOutboundEntities(rawText)
            telegramManager.sendMessage(
                chatId = chat.id,
                text = text,
                replyToMessageId = replying.id,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
                entities = entities,
            )
            clearReplyOrEditMode()
            views.etComposeInput()?.setText("")
        } else {
            val entities = consumeOutboundEntities(rawText)
            telegramManager.sendMessage(
                chatId = chat.id,
                text = text,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
                entities = entities,
            )
            views.etComposeInput()?.setText("")
        }

        if (disableNotification && schedulingState != null) {
            notify("Message scheduled silently", false)
        } else if (disableNotification) {
            notify("Sending message silently…", false)
        } else if (schedulingState != null) {
            notify("Message scheduled", false)
        } else if (effectId != 0L) {
            notify("Sending with message effect ✨", false)
        }
    }

    private fun consumeOutboundEntities(rawText: String): List<org.drinkless.tdlib.TdApi.TextEntity> {
        val tracker = mentionDraftTracker ?: return emptyList()
        val entities = tracker.buildEntitiesForTrimmedText(rawText)
        tracker.clear()
        return entities
    }
}
