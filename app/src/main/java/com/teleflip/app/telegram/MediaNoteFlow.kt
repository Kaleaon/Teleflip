package com.teleflip.app.telegram

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

/**
 * Voice-note and video-note sending plus speech recognition of
 * voice notes, extracted verbatim from TelegramManager (CODE-01
 * slice 94). TelegramManager keeps delegating stubs; the scope,
 * log tag, suspending query runner, send-options builder,
 * chat-action sender, message dispatcher, and operation-error
 * reporting arrive as seams so behaviour is unchanged.
 */
class MediaNoteFlow(
    private val scope: CoroutineScope,
    private val tag: String,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val createSendOptions: (
        Boolean,
        TdApi.MessageSchedulingState?,
        Long,
    ) -> TdApi.MessageSendOptions,
    private val sendChatAction: (Long, TdApi.ChatAction) -> Unit,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val reportOperationError: (String) -> Unit,
) {
    @Suppress("LongParameterList")
    fun sendVoiceNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        waveform: ByteArray = byteArrayOf(),
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
    ) {
        // Live TDLib Send Voice Note
        try {
            val inputVoice =
                TdApi.InputVoiceNote().apply {
                    this.voiceNote = TdApi.InputFileLocal(filePath)
                    this.duration = durationSeconds
                    this.waveform = waveform
                }
            val voiceContent =
                TdApi.InputMessageVoiceNote().apply {
                    this.voiceNote = inputVoice
                    if (isViewOnce) {
                        this.selfDestructType = TdApi.MessageSelfDestructTypeImmediately()
                    }
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = voiceContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingVoiceNote(0))
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send voice note via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    @Suppress("LongParameterList")
    fun sendVideoNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        length: Int,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
    ) {
        // Live TDLib Send Video Note (parity queue A3, step 1; shapes
        // verified by javap against tdlib-android core 0.1.3).
        try {
            val inputVideo =
                TdApi.InputVideoNote().apply {
                    this.videoNote = TdApi.InputFileLocal(filePath)
                    this.thumbnail = null
                    this.duration = durationSeconds
                    this.length = length
                }
            val videoContent =
                TdApi.InputMessageVideoNote().apply {
                    this.videoNote = inputVideo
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
            sendChatAction(chatId, TdApi.ChatActionUploadingVideoNote(0))
            dispatchMessage(sendReq.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send video note via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    private fun TdApi.SendMessage.withReplyTo(replyToMessageId: Long): TdApi.SendMessage {
        if (replyToMessageId != 0L) {
            replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
        }
        return this
    }

    fun recognizeSpeech(
        chatId: Long,
        messageId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val res = sendQuery(TdApi.RecognizeSpeech(chatId, messageId))
                if (res is TdApi.Ok) {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(true, null)
                    }
                } else if (res is TdApi.Error) {
                    val errMsg = res.message.ifBlank { "Speech recognition failed" }
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(false, errMsg)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(false, "Speech recognition failed")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult?.invoke(false, e.message ?: "Speech recognition error")
                }
            }
        }
    }
}
