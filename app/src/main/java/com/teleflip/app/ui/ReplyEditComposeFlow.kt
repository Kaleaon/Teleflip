package com.teleflip.app.ui

import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.QuoteReplyPolicy
import com.teleflip.app.telegram.MarkdownEntitySerializer
import com.teleflip.app.telegram.TelegramManager

/** Views the reply/edit + compose flow reads from MainActivity. */
interface ReplyEditComposeViews {
    fun etComposeInput(): EditText?

    fun layoutReplyEditBar(): View?

    fun tvReplyEditPreview(): TextView?

    fun layoutSlowModeBanner(): View?
}

/** MainActivity seams for the reply/edit + compose flow. */
@Suppress("ComplexInterface")
interface ReplyEditComposeHost {
    var activeReplyQuote: QuoteChunk?
        get() = null
        set(_) {}

    fun activeReplyMessage(): MessageModel?

    fun setActiveReplyMessage(msg: MessageModel?)

    fun activeEditMessage(): MessageModel?

    fun setActiveEditMessage(msg: MessageModel?)

    fun activeChat(): ChatModel?

    fun updateComposeSoftkeys(chat: ChatModel)

    fun cancelDraftSync()

    fun showFormattingMenu(onInsertTag: (prefix: String, suffix: String) -> Unit)

    fun showLargePasteOptions(
        charCount: Int,
        onSendAsTxt: () -> Unit,
        onKeepEditing: () -> Unit,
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
    private val customEmojiDraftTracker: CustomEmojiDraftTracker? = null,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
    private val onReplyEditContextChanged: ((String?, Boolean) -> Unit)? = null,
) {
    @JvmOverloads
    fun startReplyToMessage(
        msg: MessageModel,
        quote: QuoteChunk? = null,
        persistDraft: Boolean = true,
    ) {
        host.setActiveReplyMessage(msg)
        host.activeReplyQuote = quote
        host.setActiveEditMessage(null)
        val preview =
            if (quote != null) {
                QuoteReplyPolicy.formatReplyBarPreview(msg.senderName, quote)
            } else {
                val snippet = msg.text.ifBlank { msg.mediaCaption }.take(35)
                "↩ Reply to ${msg.senderName}: $snippet"
            }
        if (onReplyEditContextChanged != null) {
            onReplyEditContextChanged.invoke(preview, false)
        } else {
            views.layoutReplyEditBar()?.visibility = View.VISIBLE
            views.tvReplyEditPreview()?.text = preview
        }
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let { chat ->
            host.updateComposeSoftkeys(chat)
            if (persistDraft) {
                val currentText = views.etComposeInput()?.text?.toString()?.trim().orEmpty()
                telegramManager.saveChatDraft(
                    chatId = chat.id,
                    draftText = currentText,
                    replyToMessageId = msg.id,
                    quoteText = quote?.text,
                    quotePosition = quote?.position ?: 0,
                )
            }
        }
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
        customEmojiDraftTracker?.clear()
        host.setActiveEditMessage(msg)
        host.setActiveReplyMessage(null)
        host.activeReplyQuote = null
        val preview =
            if (isCaptionableMedia(msg)) {
                val editableCaption = MarkdownEntitySerializer.serialize(msg.mediaCaption, msg.formatting)
                views.etComposeInput()?.setText(editableCaption)
                views.etComposeInput()?.setSelection(editableCaption.length)
                "✏️ Editing Caption: ${msg.mediaCaption.take(35)}"
            } else {
                val editableText = MarkdownEntitySerializer.serialize(msg.text, msg.formatting)
                views.etComposeInput()?.setText(editableText)
                views.etComposeInput()?.setSelection(editableText.length)
                "✏️ Editing: ${msg.text.take(35)}"
            }
        if (onReplyEditContextChanged != null) {
            onReplyEditContextChanged.invoke(preview, true)
        } else {
            views.layoutReplyEditBar()?.visibility = View.VISIBLE
            views.tvReplyEditPreview()?.text = preview
        }
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let {
            host.updateComposeSoftkeys(it)
            paidMessageSendCoordinator?.invoke()?.updateBannerAndSendButton(it.id)
        }
    }

    @JvmOverloads
    fun clearReplyOrEditMode(persistDraft: Boolean = true) {
        val wasEditing = host.activeEditMessage() != null
        val wasReplying = host.activeReplyMessage() != null
        host.setActiveReplyMessage(null)
        host.activeReplyQuote = null
        host.setActiveEditMessage(null)
        views.tvReplyEditPreview()?.text = ""
        if (onReplyEditContextChanged != null) {
            onReplyEditContextChanged.invoke(null, false)
        } else {
            views.layoutReplyEditBar()?.visibility = View.GONE
        }
        if (wasEditing) {
            mentionDraftTracker?.clear()
            customEmojiDraftTracker?.clear()
            views.etComposeInput()?.setText("")
        }
        views.etComposeInput()?.requestFocus()
        host.activeChat()?.let { chat ->
            host.updateComposeSoftkeys(chat)
            paidMessageSendCoordinator?.invoke()?.updateBannerAndSendButton(chat.id)
            if (wasReplying && !wasEditing && persistDraft) {
                val currentText = views.etComposeInput()?.text?.toString()?.trim().orEmpty()
                telegramManager.saveChatDraft(chat.id, currentText)
            }
        }
    }

    fun showFormattingMenu() {
        commitInputEngines()
        host.showFormattingMenu { prefix, suffix ->
            insertFormattingTag(prefix, suffix)
        }
    }

    internal fun insertFormattingTag(
        prefix: String,
        suffix: String,
    ) {
        val input = views.etComposeInput() ?: return
        val editable = input.text ?: return
        val rawStart = input.selectionStart.coerceIn(0, editable.length)
        val rawEnd = input.selectionEnd.coerceIn(0, editable.length)
        val start = minOf(rawStart, rawEnd)
        val end = maxOf(rawStart, rawEnd)
        if (end > start) {
            val selected = editable.subSequence(start, end).toString()
            val replacement = "$prefix$selected$suffix"
            editable.replace(start, end, replacement)
            val cursorPos =
                if (suffix.endsWith(")")) {
                    start + prefix.length + selected.length + suffix.length - 1
                } else {
                    start + replacement.length
                }
            input.setSelection(cursorPos.coerceIn(0, editable.length))
        } else {
            val insertion = "$prefix$suffix"
            editable.insert(start, insertion)
            val cursorPos = (start + prefix.length).coerceIn(0, editable.length)
            input.setSelection(cursorPos)
        }
        input.requestFocus()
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
        if (handleTooLargeText(chat, rawText, text, editing, replying, disableNotification, schedulingState)) {
            return
        }
        val remainingSlowModeSec = telegramManager.getSlowModeRemainingSeconds(chat.id)
        if (remainingSlowModeSec > 0) {
            val minutes = remainingSlowModeSec / 60
            val secs = remainingSlowModeSec % 60
            val formatted = String.format(java.util.Locale.US, "%02d:%02d", minutes, secs)
            val warningText = "Slow mode is active. Wait $formatted to send next message."
            notify(warningText, true)
            AccessibilityAnnouncer.announce(views.layoutSlowModeBanner(), warningText)
            return
        }
        telegramManager.cancelTypingAction(chat.id, chat.activeTopicId)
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
            customEmojiDraftTracker?.clear()
            clearReplyOrEditMode()
            views.etComposeInput()?.setText("")
            notifySendOptions(disableNotification, schedulingState, effectId)
        } else if (replying != null) {
            val quote = host.activeReplyQuote
            val restoreDraft = {
                views.etComposeInput()?.setText(rawText)
                views.etComposeInput()?.setSelection(rawText.length)
                telegramManager.saveChatDraft(
                    chatId = chat.id,
                    draftText = text,
                    replyToMessageId = replying.id,
                    quoteText = quote?.text,
                    quotePosition = quote?.position ?: 0,
                )
                startReplyToMessage(replying, quote, persistDraft = false)
            }
            confirmPaidSend(
                chat = chat,
                onRestoreDraft = restoreDraft,
            ) { paidStarCount ->
                dispatchReplyMessage(
                    chat = chat,
                    rawText = rawText,
                    text = text,
                    replying = replying,
                    disableNotification = disableNotification,
                    schedulingState = schedulingState,
                    disableLinkPreview = disableLinkPreview,
                    effectId = effectId,
                    paidMessageStarCount = paidStarCount,
                )
                notifySendOptions(disableNotification, schedulingState, effectId)
            }
        } else {
            dispatchPlainTextMessage(
                chat = chat,
                rawText = rawText,
                text = text,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
            )
        }
    }

    private fun dispatchPlainTextMessage(
        chat: ChatModel,
        rawText: String,
        text: String,
        disableNotification: Boolean,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState?,
        disableLinkPreview: Boolean,
        effectId: Long,
    ) {
        val restoreDraft = {
            views.etComposeInput()?.setText(rawText)
            views.etComposeInput()?.setSelection(rawText.length)
            telegramManager.saveChatDraft(chat.id, text)
        }
        confirmPaidSend(
            chat = chat,
            onRestoreDraft = restoreDraft,
        ) { paidStarCount ->
            val customEmojiSnapshot = customEmojiDraftTracker?.snapshot().orEmpty()
            val entities = consumeOutboundEntities(rawText)
            val hasCustomEmoji = entities.any { it.type is org.drinkless.tdlib.TdApi.TextEntityTypeCustomEmoji }
            views.etComposeInput()?.setText("")
            telegramManager.sendMessage(
                chatId = chat.id,
                text = text,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
                entities = entities,
                paidMessageStarCount = paidStarCount,
                onSendError =
                    if (hasCustomEmoji) {
                        {
                            restoreDraftAfterCustomEmojiError(
                                chatId = chat.id,
                                rawText = rawText,
                                trimmedText = text,
                                customEmojiSnapshot = customEmojiSnapshot,
                            )
                        }
                    } else {
                        null
                    },
            )
            notifySendOptions(disableNotification, schedulingState, effectId)
        }
    }

    private fun notifySendOptions(
        disableNotification: Boolean,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState?,
        effectId: Long,
    ) {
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

    /**
     * Over-limit outbound text (Joe, Dec 15, 2026): a fresh
     * compose/reply offers send-as-.txt; an edit cannot become
     * a document, so it is refused with the text kept in place.
     * Returns true when dispatch must stop here. Caption edits
     * fall through to the normal path.
     */
    private fun handleTooLargeText(
        chat: ChatModel,
        rawText: String,
        text: String,
        editing: MessageModel?,
        replying: MessageModel?,
        disableNotification: Boolean,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState?,
    ): Boolean {
        if (!LargePastePolicy.isTooLarge(text)) return false
        if (editing != null) {
            if (isCaptionableMedia(editing)) return false
            notify(
                "Too long to edit: ${text.length} characters, limit is ${LargePastePolicy.MAX_TEXT_CHARS}",
                true,
            )
            views.etComposeInput()?.requestFocus()
            return true
        }
        host.showLargePasteOptions(
            charCount = text.length,
            onSendAsTxt = {
                val quote = host.activeReplyQuote
                val restoreDraft = {
                    views.etComposeInput()?.setText(rawText)
                    views.etComposeInput()?.setSelection(rawText.length)
                    telegramManager.saveChatDraft(
                        chatId = chat.id,
                        draftText = text,
                        replyToMessageId = replying?.id ?: 0L,
                        quoteText = if (replying != null) quote?.text else null,
                        quotePosition = if (replying != null) quote?.position ?: 0 else 0,
                    )
                    if (replying != null) startReplyToMessage(replying, quote, persistDraft = false)
                }
                confirmPaidSend(
                    chat = chat,
                    onRestoreDraft = restoreDraft,
                ) { paidStarCount ->
                    telegramManager.cancelTypingAction(chat.id, chat.activeTopicId)
                    mentionDraftTracker?.clear()
                    customEmojiDraftTracker?.clear()
                    clearReplyOrEditMode()
                    views.etComposeInput()?.setText("")
                    telegramManager.sendTextAsDocument(
                        chatId = chat.id,
                        text = rawText,
                        replyToMessageId = replying?.id ?: 0L,
                        disableNotification = disableNotification,
                        schedulingState = schedulingState,
                        paidMessageStarCount = paidStarCount,
                    )
                    notify("Sending paste as .txt file…", false)
                }
            },
            onKeepEditing = {
                views.etComposeInput()?.requestFocus()
            },
        )
        return true
    }

    @Suppress("LongParameterList")
    private fun dispatchReplyMessage(
        chat: ChatModel,
        rawText: String,
        text: String,
        replying: MessageModel,
        disableNotification: Boolean,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState?,
        disableLinkPreview: Boolean,
        effectId: Long,
        paidMessageStarCount: Long = 0L,
    ) {
        val customEmojiSnapshot = customEmojiDraftTracker?.snapshot().orEmpty()
        val entities = consumeOutboundEntities(rawText)
        val hasCustomEmoji = entities.any { it.type is org.drinkless.tdlib.TdApi.TextEntityTypeCustomEmoji }
        val quote = host.activeReplyQuote
        clearReplyOrEditMode(persistDraft = false)
        views.etComposeInput()?.setText("")
        telegramManager.sendMessage(
            chatId = chat.id,
            text = text,
            replyToMessageId = replying.id,
            disableNotification = disableNotification,
            schedulingState = schedulingState,
            disableLinkPreview = disableLinkPreview,
            effectId = effectId,
            entities = entities,
            quoteText = quote?.text,
            quotePosition = quote?.position ?: 0,
            paidMessageStarCount = paidMessageStarCount,
            onSendError =
                if (hasCustomEmoji) {
                    {
                        restoreDraftAfterCustomEmojiError(
                            chatId = chat.id,
                            rawText = rawText,
                            trimmedText = text,
                            customEmojiSnapshot = customEmojiSnapshot,
                            replying = replying,
                            quote = quote,
                        )
                    }
                } else {
                    null
                },
        )
    }

    private fun confirmPaidSend(
        chat: ChatModel,
        onRestoreDraft: (() -> Unit)?,
        onConfirm: (Long) -> Unit,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(
                chat = chat,
                messageCount = 1,
                isEditing = false,
                onRestoreDraft = onRestoreDraft,
                onConfirm = onConfirm,
            )
        } else {
            onConfirm(0L)
        }
    }

    private fun consumeOutboundEntities(rawText: String): List<org.drinkless.tdlib.TdApi.TextEntity> {
        val mentionEntities = mentionDraftTracker?.buildEntitiesForTrimmedText(rawText).orEmpty()
        val customEmojiEntities = customEmojiDraftTracker?.buildEntitiesForTrimmedText(rawText).orEmpty()
        mentionDraftTracker?.clear()
        customEmojiDraftTracker?.clear()
        if (mentionEntities.isEmpty() && customEmojiEntities.isEmpty()) return emptyList()
        return (mentionEntities + customEmojiEntities).sortedBy { it.offset }
    }

    private fun restoreDraftAfterCustomEmojiError(
        chatId: Long,
        rawText: String,
        trimmedText: String,
        customEmojiSnapshot: List<TrackedCustomEmoji>,
        replying: MessageModel? = null,
        quote: QuoteChunk? = null,
    ) {
        val applyRestore = {
            val input = views.etComposeInput()
            if (input != null && input.text.isNullOrEmpty()) {
                input.setText(rawText)
                input.setSelection(rawText.length)
                customEmojiDraftTracker?.restore(customEmojiSnapshot)
                customEmojiDraftTracker?.applyHighlights(input.text)
                if (replying != null) {
                    startReplyToMessage(replying, quote, persistDraft = false)
                }
            }
            telegramManager.saveChatDraft(
                chatId = chatId,
                draftText = trimmedText,
                replyToMessageId = replying?.id ?: 0L,
                quoteText = if (replying != null) quote?.text else null,
                quotePosition = if (replying != null) quote?.position ?: 0 else 0,
            )
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            applyRestore()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post { applyRestore() }
        }
    }
}
