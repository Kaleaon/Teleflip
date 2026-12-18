package com.teleflip.app.telegram

import android.util.Log
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Send-options construction + MarkdownV2 text parsing
 * (CODE-01 slice 135), moved verbatim from TelegramManager.
 * tdClient and textEntityParserForTesting are providers:
 * the client is swapped on account switch and tests set the
 * parser var on the manager.
 */
internal class SendTextFlow(
    private val tdClient: () -> Client?,
    private val textEntityParserForTesting: () -> ((TdApi.ParseTextEntities) -> TdApi.Object?)?,
) {
    private val tag = "TelegramManager"

    fun createSendOptions(
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        effectId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ): TdApi.MessageSendOptions {
        val effectiveSchedulingState =
            if (schedulingState is TdApi.MessageSchedulingStateSendAtDate) {
                val nowSec = (System.currentTimeMillis() / 1000).toInt()
                if (schedulingState.sendDate <= nowSec) null else schedulingState
            } else {
                schedulingState
            }
        return TdApi.MessageSendOptions().apply {
            this.disableNotification = disableNotification
            this.schedulingState = effectiveSchedulingState
            this.effectId = effectId
            this.paidMessageStarCount = paidMessageStarCount.coerceAtLeast(0L)
        }
    }

    /**
     * Parses inline MarkdownV2 text via synchronous TDLib [TdApi.ParseTextEntities].
     * Falls back to plain [TdApi.FormattedText] when TDLib is uninitialized or returns
     * a parse error so literal punctuation never blocks sending.
     */
    fun parseFormattedText(text: String): TdApi.FormattedText {
        if (text.isEmpty()) return TdApi.FormattedText("", emptyArray())
        val customParser = textEntityParserForTesting()
        if (customParser == null && tdClient() == null) {
            return TdApi.FormattedText(text, emptyArray())
        }
        // Underscores after "app" stay literal, never italic (Joe, Dec 15 2026).
        val guarded = AppUnderscoreLiteral.escapeForMarkdownV2(text)
        val request = TdApi.ParseTextEntities(guarded, TdApi.TextParseModeMarkdown(2))
        val result =
            try {
                customParser?.invoke(request) ?: Client.execute(request)
            } catch (e: Throwable) {
                Log.d(tag, "Markdown parse failed, falling back to plain text: ${e.message}")
                null
            }
        return result as? TdApi.FormattedText ?: TdApi.FormattedText(text, emptyArray())
    }
}
