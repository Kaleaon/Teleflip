package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.PollAddOptionPolicy
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Poll send/vote/voters/stop and animated-dice send, extracted
 * verbatim from TelegramManager (CODE-01 slice 81).
 * TelegramManager keeps delegating stubs; the TDLib client lookup,
 * send-options builder, message dispatch, operation-error reporter,
 * query sender, and sender-name resolver arrive as seams so
 * behaviour is unchanged.
 */
class PollDiceFlow(
    private val tdClient: () -> Client?,
    private val createSendOptions: (Boolean, TdApi.MessageSchedulingState?, Long) -> TdApi.MessageSendOptions,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val resolveSenderName: suspend (TdApi.MessageSender?) -> String,
) {
    private val tag = "TelegramManager"

    @Suppress("LongParameterList")
    fun sendPoll(
        chatId: Long,
        question: String,
        options: List<String>,
        isAnonymous: Boolean = true,
        isQuiz: Boolean = false,
        correctOptionIndex: Int = -1,
        explanation: String = "",
        allowsMultipleAnswers: Boolean = false,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
        allowAddingOptions: Boolean = false,
    ) {
        val trimmedQuestion = question.trim()
        val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
        if (trimmedQuestion.isEmpty() || cleanOptions.size < 2) return

        try {
            val pollContent =
                TdApi.InputMessagePoll().apply {
                    this.isAnonymous = isAnonymous
                    this.allowsMultipleAnswers = if (!isQuiz) allowsMultipleAnswers else false
                    if (isQuiz) {
                        val validIndex = if (correctOptionIndex in cleanOptions.indices) correctOptionIndex else 0
                        val correctOptionIds = intArrayOf(validIndex)
                        val formattedExp = TdApi.FormattedText(explanation.trim(), emptyArray())
                        this.type = TdApi.InputPollTypeQuiz(correctOptionIds, formattedExp, null)
                    } else {
                        this.type = TdApi.InputPollTypeRegular(allowAddingOptions)
                    }
                }
            setPollQuestionAndOptionsCompat(pollContent, trimmedQuestion, cleanOptions)
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = pollContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            dispatchMessage(sendReq)
        } catch (e: Throwable) {
            Log.w(tag, "Failed to dispatch TDLib InputMessagePoll: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    /**
     * Sends one of Telegram's animated dice games (parity queue C8).
     * Telegram rolls the value server-side; only the known game
     * emoji are accepted so a stray emoji cannot fail the send.
     */
    fun sendDice(
        chatId: Long,
        emoji: String,
        paidMessageStarCount: Long = 0L,
    ) {
        val game = DiceGamePolicy.gameFor(emoji)
        if (game == null) {
            reportOperationError("That dice game is not available")
            return
        }
        try {
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = TdApi.InputMessageDice(game.emoji, true)
                    this.options = createSendOptions(false, null, paidMessageStarCount)
                }
            dispatchMessage(sendReq)
        } catch (e: Throwable) {
            Log.w(tag, "Failed to dispatch TDLib InputMessageDice: ${e.message}")
            reportOperationError(e.message ?: "Could not send dice game")
        }
    }

    private fun setPollQuestionAndOptionsCompat(
        pollContent: TdApi.InputMessagePoll,
        question: String,
        options: List<String>,
    ) {
        try {
            val qField = pollContent.javaClass.getField("question")
            if (qField.type == String::class.java) {
                qField.set(pollContent, question)
            } else {
                qField.set(pollContent, TdApi.FormattedText(question, emptyArray()))
            }
            val optField = pollContent.javaClass.getField("options")
            if (optField.type == Array<String>::class.java) {
                optField.set(pollContent, options.toTypedArray())
            } else if (optField.type == Array<TdApi.InputPollOption>::class.java) {
                val inputPollOptions =
                    options.map { TdApi.InputPollOption(TdApi.FormattedText(it, emptyArray()), null) }.toTypedArray()
                optField.set(pollContent, inputPollOptions)
            } else {
                val ftArray = options.map { TdApi.FormattedText(it, emptyArray()) }.toTypedArray()
                optField.set(pollContent, ftArray)
            }
        } catch (ignore: Throwable) {
        }
    }

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIndex: Int,
    ) {
        votePoll(chatId, messageId, intArrayOf(optionIndex))
    }

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIds: IntArray,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.SetPollAnswer().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.optionIds = optionIds
                }
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "votePoll TDLib call failed: ${e.message}")
        }
    }

    fun retractPollVote(
        chatId: Long,
        messageId: Long,
    ) {
        votePoll(chatId, messageId, intArrayOf())
    }

    suspend fun getPollVoters(
        chatId: Long,
        messageId: Long,
        optionId: Int,
        offset: Int = 0,
        limit: Int = 50,
    ): Result<List<String>> {
        return try {
            val response = sendQuery(TdApi.GetPollVoters(chatId, messageId, optionId, offset, limit))
            if (response is TdApi.PollVoters) {
                val names = response.voters.orEmpty().map { voter -> resolveSenderName(voter.voterId) }
                Result.success(names)
            } else {
                Result.failure(IllegalStateException("Unexpected poll voters response"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "getPollVoters TDLib call failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Adds one option to an open regular poll (slice 564).
     * The result is the server's answer: a poll whose
     * creator did not allow added options fails here and
     * the caller says so, instead of a hopeful toast.
     */
    suspend fun addPollOption(
        chatId: Long,
        messageId: Long,
        text: String,
    ): Result<Unit> {
        val clean = PollAddOptionPolicy.normalized(text)
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Option cannot be empty"))
        }
        return try {
            val option = TdApi.InputPollOption(TdApi.FormattedText(clean, emptyArray()), null)
            when (val response = sendQuery(TdApi.AddPollOption(chatId, messageId, option))) {
                is TdApi.Ok -> Result.success(Unit)
                is TdApi.Error -> Result.failure(IllegalStateException(response.message))
                else -> Result.failure(IllegalStateException("Unexpected add-option response"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "addPollOption TDLib call failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Deletes one option you added to an open regular
     * poll (slice 565). The result is the server's
     * answer, reported truthfully by the caller; a
     * blank option id is refused without a request.
     */
    suspend fun deletePollOption(
        chatId: Long,
        messageId: Long,
        optionId: String,
    ): Result<Unit> {
        if (optionId.isBlank()) {
            return Result.failure(IllegalArgumentException("Option cannot be empty"))
        }
        return try {
            when (val response = sendQuery(TdApi.DeletePollOption(chatId, messageId, optionId))) {
                is TdApi.Ok -> Result.success(Unit)
                is TdApi.Error -> Result.failure(IllegalStateException(response.message))
                else -> Result.failure(IllegalStateException("Unexpected delete-option response"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "deletePollOption TDLib call failed: ${e.message}")
            Result.failure(e)
        }
    }

    fun stopPoll(
        chatId: Long,
        messageId: Long,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.StopPoll().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                }
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "stopPoll TDLib call failed: ${e.message}")
        }
    }
}
