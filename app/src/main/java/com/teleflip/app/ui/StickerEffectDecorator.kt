package com.teleflip.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.text.style.StyleSpan
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.ViewCountLabel
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.TelegramManager
import java.io.File

object StickerEffectDecorator {
    fun formatStickerHeader(
        stickerEmoji: String,
        mediaCaption: String = "",
        isPremium: Boolean = false,
    ): String {
        val emoji = stickerEmoji.ifBlank { mediaCaption }
        return if (isPremium) {
            if (emoji.isNotBlank()) "⭐ [Premium Sticker $emoji]" else "⭐ [Premium Sticker]"
        } else {
            if (emoji.isNotBlank()) "🎨 [Sticker $emoji]" else "🎨 [Sticker]"
        }
    }

    fun formatStickerHeader(message: MessageModel): String =
        formatStickerHeader(
            stickerEmoji = message.stickerEmoji,
            mediaCaption = message.mediaCaption,
            isPremium = message.isPremiumSticker,
        )

    fun formatStickerContentDescription(
        stickerEmoji: String,
        mediaCaption: String = "",
        isPremium: Boolean = false,
    ): String {
        val emoji = stickerEmoji.ifBlank { mediaCaption }
        return if (isPremium) {
            if (emoji.isNotBlank()) "Premium Sticker $emoji" else "Premium Sticker"
        } else {
            if (emoji.isNotBlank()) "Sticker $emoji" else "Sticker"
        }
    }

    fun formatStickerContentDescription(message: MessageModel): String =
        formatStickerContentDescription(
            stickerEmoji = message.stickerEmoji,
            mediaCaption = message.mediaCaption,
            isPremium = message.isPremiumSticker,
        )

    fun formatReactions(
        context: Context,
        reactions: List<MessageReactionSummary>,
        customEmojiResolver: ((String) -> String?)? = null,
        customEmojiStickerResolver: ((String) -> StickerItem?)? = { TelegramManager.getCustomEmojiSticker(it) },
    ): CharSequence {
        if (reactions.isEmpty()) return ""

        val ssb = SpannableStringBuilder()
        val density = context.resources.displayMetrics.density
        val targetSize = (16 * density).toInt().coerceAtLeast(1)

        reactions.forEachIndexed { idx, reaction ->
            if (idx > 0) ssb.append("  ")
            val chipStart = ssb.length
            if (reaction.isChosen) ssb.append("✓")
            val key = reaction.key

            if (key.startsWith(ReactionMapper.CUSTOM_EMOJI_PREFIX)) {
                val drawableAdded =
                    appendCustomEmojiDrawable(ssb, context, key, targetSize, customEmojiResolver)
                if (!drawableAdded) {
                    val sticker =
                        customEmojiStickerResolver?.invoke(key)
                            ?: TelegramManager.getCustomEmojiSticker(key)
                    val fallbackSymbol = sticker?.emoji?.ifBlank { "✨" } ?: "✨"
                    ssb.append(fallbackSymbol)
                }
            } else {
                ssb.append(ReactionMapper.displaySymbol(key) ?: key)
            }
            ssb.append(" ")
            ssb.append(ViewCountLabel.compact(reaction.totalCount.coerceAtLeast(1)))
            if (key == ReactionMapper.PAID_KEY) {
                ssb.setSpan(
                    ForegroundColorSpan(ContextCompat.getColor(context, R.color.focus_highlight_gold)),
                    chipStart,
                    ssb.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            if (reaction.isChosen) {
                ssb.setSpan(
                    StyleSpan(Typeface.BOLD),
                    chipStart,
                    ssb.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        return ssb
    }

    private fun appendCustomEmojiDrawable(
        ssb: SpannableStringBuilder,
        context: Context,
        key: String,
        targetSize: Int,
        customEmojiResolver: ((String) -> String?)?,
    ): Boolean {
        val filePath =
            customEmojiResolver?.invoke(key)
                ?: TelegramManager.getCustomEmojiFilePath(key)
        if (filePath.isNullOrBlank()) return false
        return try {
            val file = File(filePath)
            val bitmap = if (file.exists()) BitmapFactory.decodeFile(filePath) else null
            if (bitmap == null) {
                false
            } else {
                val drawable = BitmapDrawable(context.resources, bitmap)
                drawable.setBounds(0, 0, targetSize, targetSize)
                val startPos = ssb.length
                ssb.append(" ")
                ssb.setSpan(
                    ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM),
                    startPos,
                    startPos + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun formatReactions(
        context: Context,
        message: MessageModel,
        customEmojiResolver: ((String) -> String?)? = null,
        customEmojiStickerResolver: ((String) -> StickerItem?)? = { TelegramManager.getCustomEmojiSticker(it) },
    ): CharSequence =
        formatReactions(
            context = context,
            reactions = message.reactions,
            customEmojiResolver = customEmojiResolver,
            customEmojiStickerResolver = customEmojiStickerResolver,
        )

    fun formatReactionsContentDescription(
        reactions: List<MessageReactionSummary>,
        customEmojiStickerResolver: ((String) -> StickerItem?)? = { TelegramManager.getCustomEmojiSticker(it) },
    ): String {
        if (reactions.isEmpty()) return ""
        val parts =
            reactions.map { reaction ->
                val count = reaction.totalCount.coerceAtLeast(1)
                val countLabel = ViewCountLabel.compact(count)
                val chosenSuffix = if (reaction.isChosen) " (chosen)" else ""
                if (reaction.key == ReactionMapper.PAID_KEY) {
                    val unit = if (count == 1) "Star" else "Stars"
                    "${ReactionMapper.PAID_SYMBOL} $countLabel $unit$chosenSuffix"
                } else {
                    val symbol =
                        if (reaction.key.startsWith(ReactionMapper.CUSTOM_EMOJI_PREFIX)) {
                            val sticker =
                                customEmojiStickerResolver?.invoke(reaction.key)
                                    ?: TelegramManager.getCustomEmojiSticker(reaction.key)
                            sticker?.emoji?.ifBlank { "custom emoji" } ?: "custom emoji"
                        } else {
                            ReactionMapper.displaySymbol(reaction.key) ?: reaction.key
                        }
                    "$symbol $countLabel$chosenSuffix"
                }
            }
        return "Reactions: ${parts.joinToString(", ")}"
    }
}
