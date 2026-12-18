package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.QuoteReplyPolicy
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.StarsPaymentErrorMatcher
import kotlinx.coroutines.flow.StateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

enum class PaidMessageSendErrorKind {
    ALLOW_PAYMENT_REQUIRED,
    INSUFFICIENT_STARS,
}

data class PaidMessageSendError(
    val chatId: Long,
    val kind: PaidMessageSendErrorKind,
    val rawMessage: String,
    val requiredStars: Long = 0L,
)

/**
 * Text message sending and dispatch, extracted verbatim from
 * TelegramManager (CODE-01 slice 99). TelegramManager keeps
 * delegating stubs; the TDLib client provider, chat map,
 * slow-mode state, forum-topic refusal, draft clearing,
 * slow-mode cooldown, formatted-text parser, send-options
 * builder, and operation-error reporting arrive as seams so
 * behaviour is unchanged.
 */
@Suppress("LongParameterList")
class MessageSendFlow(
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val slowModeStates: StateFlow<Map<Long, SlowModeState>>,
    private val forumTopicSendRefusal: (Long) -> String?,
    private val saveChatDraft: (Long, String) -> Unit,
    private val updateSlowModeCooldown: (Long, Int) -> Unit,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
    private val createSendOptions: (
        Boolean,
        TdApi.MessageSchedulingState?,
        Long,
        Long,
    ) -> TdApi.MessageSendOptions,
    private val reportOperationError: (String) -> Unit,
    private val tag: String,
    private val onPaidMessageSendError: ((PaidMessageSendError) -> Unit)? = null,
) {
    internal var quoteClassNameForTesting: String = DEFAULT_QUOTE_CLASS_NAME

    @Suppress("LongParameterList")
    fun sendMessage(
        chatId: Long,
        text: String,
        replyToMessageId: Long = 0L,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
        entities: List<TdApi.TextEntity> = emptyList(),
        quoteText: String? = null,
        quotePosition: Int = 0,
        paidMessageStarCount: Long = 0L,
    ) {
        if (text.isBlank()) return

        if (tdClient() == null) {
            reportOperationError("Cannot send message: TDLib is not initialized")
            return
        }
        // Slice 5b: refuse a closed-topic send before the draft
        // is cleared, so the typed text survives the refusal.
        forumTopicSendRefusal(chatId)?.let {
            reportOperationError(it)
            return
        }
        saveChatDraft(chatId, "")

        // Live TDLib send text message
        val delay = slowModeStates.value[chatId]?.delaySeconds ?: 0
        if (delay > 0) {
            updateSlowModeCooldown(chatId, delay)
        }

        val formattedText =
            if (entities.isNotEmpty()) {
                TdApi.FormattedText(text, entities.toTypedArray())
            } else {
                parseFormattedText(text)
            }
        val content =
            TdApi.InputMessageText(
                formattedText,
                // B2 step 2: null keeps TDLib's default (preview
                // generated); the Send Options choice sends the bare
                // link with the preview explicitly disabled.
                if (disableLinkPreview) {
                    TdApi.LinkPreviewOptions(true, "", false, false, false)
                } else {
                    null
                },
                true,
            )
        val sendReq =
            TdApi.SendMessage().apply {
                this.chatId = chatId
                this.inputMessageContent = content
                this.options =
                    createSendOptions(disableNotification, schedulingState, effectId, paidMessageStarCount)
                if (replyToMessageId != 0L) {
                    applyReplyToMessageId(this, replyToMessageId, quoteText, quotePosition)
                }
            }
        dispatchMessage(sendReq)
    }

    fun dispatchMessage(request: TdApi.SendMessage) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("Cannot send message: TDLib is not initialized")
            return
        }
        forumTopicSendRefusal(request.chatId)?.let {
            reportOperationError(it)
            return
        }
        val topicId = chatMap[request.chatId]?.activeTopicId ?: 0L
        if (topicId != 0L) {
            request.topicId = TdApi.MessageTopicForum(topicId.toInt())
        }
        client.send(request) { result ->
            if (result is TdApi.Error) {
                handleSendError(request, result.message.orEmpty())
            }
            // UpdateNewMessage owns insertion. The send callback may arrive after
            // UpdateMessageSendSucceeded and contain an obsolete pending ID.
        }
    }

    private fun handleSendError(
        request: TdApi.SendMessage,
        msg: String,
    ) {
        val slowModeMatch = Regex("""SLOWMODE_WAIT_(\d+)""", RegexOption.IGNORE_CASE).find(msg)
        val paidErrorCallback = onPaidMessageSendError
        when {
            slowModeMatch != null -> {
                val seconds = slowModeMatch.groupValues[1].toIntOrNull() ?: 0
                if (seconds > 0) {
                    updateSlowModeCooldown(request.chatId, seconds)
                }
            }
            StarsPaymentErrorMatcher.isAllowPaymentRequiredError(msg) && paidErrorCallback != null -> {
                val hintStars = StarsPaymentErrorMatcher.extractRequiredStars(msg) ?: 0L
                paidErrorCallback(
                    PaidMessageSendError(
                        chatId = request.chatId,
                        kind = PaidMessageSendErrorKind.ALLOW_PAYMENT_REQUIRED,
                        rawMessage = msg,
                        requiredStars = hintStars,
                    ),
                )
            }
            StarsPaymentErrorMatcher.isInsufficientStarsError(msg) && paidErrorCallback != null -> {
                paidErrorCallback(
                    PaidMessageSendError(
                        chatId = request.chatId,
                        kind = PaidMessageSendErrorKind.INSUFFICIENT_STARS,
                        rawMessage = msg,
                        requiredStars = request.options?.paidMessageStarCount ?: 0L,
                    ),
                )
            }
            else -> reportOperationError("Message was not sent: $msg")
        }
    }

    private fun applyReplyToMessageId(
        sendReq: TdApi.SendMessage,
        replyToMessageId: Long,
        quoteText: String? = null,
        quotePosition: Int = 0,
    ) {
        try {
            val field = sendReq.javaClass.getField("replyToMessageId")
            field.setLong(sendReq, replyToMessageId)
        } catch (e: Throwable) {
            try {
                val replyToField = sendReq.javaClass.getField("replyTo")
                val replyClass = Class.forName("org.drinkless.tdlib.TdApi\$InputMessageReplyToMessage")
                val replyObj = replyClass.getDeclaredConstructor().newInstance()
                replyClass.getField("messageId").setLong(replyObj, replyToMessageId)
                if (!quoteText.isNullOrEmpty()) {
                    applyReplyQuote(replyClass, replyObj, quoteText, quotePosition)
                }
                replyToField.set(sendReq, replyObj)
            } catch (ex: Throwable) {
                Log.w(tag, "Reply field mapping not supported in this TDLib build: ${ex.message}")
            }
        }
    }

    private fun applyReplyQuote(
        replyClass: Class<*>,
        replyObj: Any,
        quoteText: String,
        quotePosition: Int,
    ) {
        try {
            val clampedQuote = QuoteReplyPolicy.clampQuoteText(quoteText)
            val quoteClass = Class.forName(quoteClassNameForTesting)
            val quoteObj = quoteClass.getDeclaredConstructor().newInstance()
            quoteClass.getField("text").set(quoteObj, TdApi.FormattedText(clampedQuote, emptyArray()))
            quoteClass.getField("position").setInt(quoteObj, quotePosition.coerceAtLeast(0))
            replyClass.getField("quote").set(replyObj, quoteObj)
        } catch (ex: Throwable) {
            Log.w(tag, "Reply quote mapping not supported in this TDLib build: ${ex.message}")
        }
    }

    companion object {
        private const val DEFAULT_QUOTE_CLASS_NAME = "org.drinkless.tdlib.TdApi\$InputTextQuote"
    }
}
