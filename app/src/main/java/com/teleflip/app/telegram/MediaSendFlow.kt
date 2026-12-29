package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.itemsOrEmpty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Media sending (photo, document, inline-GIF search and inline
 * result send, saved animation, video, GIF animation), extracted
 * verbatim from TelegramManager (CODE-01 slice 91).
 * TelegramManager keeps delegating stubs; scope, the TDLib
 * client lookup, log tag, the inline-bot engine, the chat map
 * (forum-topic lookup), message dispatch, the send-options
 * factory, caption formatting, upload chat actions, the TDLib
 * result handler, and operation-error reporting arrive as seams
 * so behaviour is unchanged.
 */
@Suppress("LongParameterList")
class MediaSendFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val tag: String,
    private val inlineBots: InlineBotEngine,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val createSendOptions: (Boolean, TdApi.MessageSchedulingState?, Long) -> TdApi.MessageSendOptions,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
    private val sendChatAction: (Long, TdApi.ChatAction) -> Unit,
    private val resultHandler: Client.ResultHandler,
    private val reportOperationError: (String) -> Unit,
) {
    @Suppress("LongParameterList")
    fun sendPhoto(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) {
        try {
            val inputPhoto =
                TdApi.InputPhoto().apply {
                    this.photo = TdApi.InputFileLocal(filePath)
                }
            val photoContent =
                TdApi.InputMessagePhoto().apply {
                    this.photo = inputPhoto
                    this.caption = parseFormattedText(caption)
                    this.hasSpoiler = hasSpoiler
                    this.showCaptionAboveMedia = showCaptionAboveMedia
                    if (isViewOnce) {
                        this.selfDestructType = TdApi.MessageSelfDestructTypeImmediately()
                    }
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = photoContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingPhoto(0))
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send photo via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    @Suppress("LongParameterList")
    fun sendDocument(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        disableContentTypeDetection: Boolean = false,
    ) {
        try {
            val inputDoc =
                TdApi.InputDocument().apply {
                    this.document = TdApi.InputFileLocal(filePath)
                    this.disableContentTypeDetection = disableContentTypeDetection
                }
            val docContent =
                TdApi.InputMessageDocument().apply {
                    this.document = inputDoc
                    this.caption = parseFormattedText(caption)
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = docContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingDocument(0))
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send document via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun searchInlineGifs(
        query: String,
        chatId: Long = 0,
        onResult: (List<SavedGifItem>) -> Unit,
    ) {
        searchInlineGifsOutcome(query, chatId) { outcome -> onResult(outcome.itemsOrEmpty()) }
    }

    fun searchInlineGifsOutcome(
        query: String,
        chatId: Long = 0,
        onResult: (ListLoadOutcome<List<SavedGifItem>>) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED))
            return
        }
        inlineBots.queryInlineBot(
            username = "gif",
            chatId = chatId,
            query = query,
            offset = "",
            verifyInlineFlag = false,
        ) { outcome ->
            val result =
                when (outcome) {
                    is InlineQueryOutcome.Success -> {
                        val items =
                            outcome.page.items
                                .filter { it.type == InlineBotResultType.ANIMATION && it.animationFileId != 0 }
                                .take(MediaSearchPolicy.MAX_RESULTS)
                                .map { res ->
                                    SavedGifItem(
                                        fileId = res.animationFileId,
                                        filePath = res.animationFilePath,
                                        durationSeconds = res.animationDuration,
                                        caption = res.title,
                                        queryId = res.queryId,
                                        resultId = res.id,
                                    )
                                }
                        ListLoadOutcome.Success(items)
                    }
                    is InlineQueryOutcome.Error ->
                        ListLoadOutcome.Failure(ListLoadErrorReason.fromErrorMessage(outcome.message))
                    is InlineQueryOutcome.NotInlineBot ->
                        ListLoadOutcome.Failure(ListLoadErrorReason.SERVER_ERROR)
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    @Suppress("LongParameterList")
    fun sendInlineQueryResult(
        chatId: Long,
        queryId: Long,
        resultId: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        onComplete: ((Result<TdApi.Message>) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onComplete?.invoke(
                Result.failure(IllegalStateException(TelegramCallbackErrors.notConnected("MediaSendFlow.sendInlineQueryResultMessage"))),
            )
            return
        }
        try {
            val req =
                TdApi.SendInlineQueryResultMessage().apply {
                    this.chatId = chatId
                    this.queryId = queryId
                    this.resultId = resultId
                    this.hideViaBot = false
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                    if (replyToMessageId != 0L) {
                        this.replyTo = TdApi.InputMessageReplyToMessage().apply { this.messageId = replyToMessageId }
                    }
                    val chat = chatMap[chatId]
                    val topic = chat?.activeTopicId ?: 0L
                    if (topic != 0L) {
                        this.topicId = messageTopicFor(chat, topic)
                    }
                }
            if (onComplete == null) {
                client.send(req, resultHandler)
            } else {
                client.send(req) { obj ->
                    val outcome =
                        when (obj) {
                            is TdApi.Message -> Result.success(obj)
                            is TdApi.Error -> Result.failure(IllegalStateException(obj.message.orEmpty().ifBlank { "Failed to send inline result" }))
                            else -> Result.failure(IllegalStateException("Unexpected response from Telegram"))
                        }
                    scope.launch(Dispatchers.Main) { onComplete(outcome) }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to send inline query result message via TDLib: ${e.message}")
            onComplete?.invoke(Result.failure(e))
        }
    }

    @Suppress("LongParameterList")
    fun sendSavedAnimation(
        chatId: Long,
        animFileId: Int,
        duration: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) {
        try {
            val inputAnim =
                TdApi.InputAnimation().apply {
                    this.animation = TdApi.InputFileId(animFileId)
                    this.duration = duration
                }
            val content =
                TdApi.InputMessageAnimation().apply {
                    this.animation = inputAnim
                    this.caption = parseFormattedText(caption)
                    this.hasSpoiler = hasSpoiler
                }
            val req =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            dispatchMessage(req.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send saved animation via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    @Suppress("LongParameterList")
    fun sendVideo(
        chatId: Long,
        filePath: String,
        durationSeconds: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) {
        try {
            val inputVideo =
                TdApi.InputVideo().apply {
                    this.video = TdApi.InputFileLocal(filePath)
                    this.duration = durationSeconds
                }
            val videoContent =
                TdApi.InputMessageVideo().apply {
                    this.video = inputVideo
                    this.caption = parseFormattedText(caption)
                    this.hasSpoiler = hasSpoiler
                    this.showCaptionAboveMedia = showCaptionAboveMedia
                    if (isViewOnce) {
                        this.selfDestructType = TdApi.MessageSelfDestructTypeImmediately()
                    }
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = videoContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingVideo(0))
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send video via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    @Suppress("LongParameterList")
    fun sendAnimation(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) {
        try {
            val inputAnim =
                TdApi.InputAnimation().apply {
                    this.animation = TdApi.InputFileLocal(filePath)
                }
            val animContent =
                TdApi.InputMessageAnimation().apply {
                    this.animation = inputAnim
                    this.caption = parseFormattedText(caption)
                    this.hasSpoiler = hasSpoiler
                    this.showCaptionAboveMedia = showCaptionAboveMedia
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = animContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send GIF via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    private fun TdApi.SendMessage.withReplyTo(replyToMessageId: Long): TdApi.SendMessage {
        if (replyToMessageId != 0L) {
            replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
        }
        return this
    }
}
