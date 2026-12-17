package com.teleflip.app.ui

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.QuoteSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import com.teleflip.app.model.EntityStylePolicy
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel

object MessageTextFormatter {
    fun format(
        message: MessageModel,
        revealSpoilers: Boolean = false,
    ): CharSequence {
        if (!revealSpoilers) {
            val cached = message.formattedText
            if (cached != null) return cached
        }
        val result = buildFormattedText(message, revealSpoilers)
        if (!revealSpoilers) {
            message.formattedText = result
        }
        return result
    }

    private fun buildFormattedText(
        message: MessageModel,
        revealSpoilers: Boolean,
    ): CharSequence {
        val result = SpannableStringBuilder(message.text)
        val offset = if (message.mediaCaption.isNotEmpty() && message.text.endsWith(message.mediaCaption)) message.text.length - message.mediaCaption.length else 0
        if (message.mediaType != com.teleflip.app.model.MediaType.NONE && offset == 0) return result
        message.formatting.orEmpty().forEach { entity ->
            val start = offset.toLong() + entity.offset
            val end = start + entity.length
            if (entity.offset < 0 || entity.length <= 0 || start < 0 || end > result.length) return@forEach
            if (entity.kind == "spoiler" && !revealSpoilers) {
                result.replace(start.toInt(), end.toInt(), "█".repeat(entity.length))
            } else {
                val span = spanFor(entity.kind)
                if (span != null) result.setSpan(span, start.toInt(), end.toInt(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return result
    }

    /**
     * Formats and memoizes [MessageModel.mediaCaption] on the message instance
     * so repeated adapter binds do not re-allocate caption spans.
     */
    fun formatCaption(message: MessageModel): CharSequence {
        val cached = message.formattedCaption
        if (cached != null) return cached
        val result = formatCaption(message.mediaCaption, message.formatting.orEmpty())
        message.formattedCaption = result
        return result
    }

    /**
     * Formats a bare caption whose entities are caption-relative (offset 0).
     * Used where the caption is shown on its own (e.g. the media row) instead
     * of inside [MessageModel.text]. Out-of-range entities are ignored — a
     * stale entity must never crash the bind. Spoilers are not masked here:
     * captions are already visible in the media row.
     */
    fun formatCaption(
        caption: String,
        formatting: List<MessageFormatting>,
    ): CharSequence {
        val result = SpannableStringBuilder(caption)
        formatting.forEach { entity ->
            val start = entity.offset
            val end = start + entity.length
            if (entity.offset < 0 || entity.length <= 0 || start < 0 || end > result.length) return@forEach
            val span = spanFor(entity.kind) ?: return@forEach
            result.setSpan(span, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return result
    }

    private fun spanFor(kind: String): Any? =
        when (EntityStylePolicy.styleFor(kind)) {
            EntityStylePolicy.Style.BOLD -> StyleSpan(Typeface.BOLD)
            EntityStylePolicy.Style.ITALIC -> StyleSpan(Typeface.ITALIC)
            EntityStylePolicy.Style.UNDERLINE -> UnderlineSpan()
            EntityStylePolicy.Style.STRIKE -> StrikethroughSpan()
            EntityStylePolicy.Style.CODE -> TypefaceSpan("monospace")
            EntityStylePolicy.Style.QUOTE -> QuoteSpan()
            EntityStylePolicy.Style.NONE -> null
        }
}
