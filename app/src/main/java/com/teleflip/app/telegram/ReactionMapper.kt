package com.teleflip.app.telegram

import com.teleflip.app.model.MessageReactionSummary
import org.drinkless.tdlib.TdApi

data class AvailableReactionOption(
    val key: String,
    val label: String,
    val needsPremium: Boolean = false,
    val isCustomEmoji: Boolean = false,
)

data class AvailableReactionsResult(
    val options: List<AvailableReactionOption>,
    val allowCustomEmoji: Boolean = false,
    val unavailableReason: String? = null,
    val fromFallback: Boolean = false,
)

data class AddedReactionItem(
    val reactionKey: String,
    val senderName: String,
    val isOutgoing: Boolean = false,
    val date: Int = 0,
)

data class AddedReactionsPage(
    val totalCount: Int,
    val items: List<AddedReactionItem>,
    val nextOffset: String = "",
)

object ReactionMapper {
    const val CUSTOM_EMOJI_PREFIX = "custom_emoji_"

    // Paid (Star) reactions are display-only: the sentinel key
    // renders as a star with its count, is never offered in the
    // picker, and never converts back to a sendable type, so no
    // keypad path can spend Stars by toggling it.
    const val PAID_KEY = "paid_star"
    const val PAID_SYMBOL = "⭐"
    const val MAX_AVAILABLE_REACTIONS = 27
    const val ADDED_REACTIONS_PAGE_LIMIT = 27
    const val AVAILABLE_REACTIONS_ROW_SIZE = 9

    private val defaultChoices: List<Pair<String, String>> =
        listOf(
            "👍" to "👍 Thumbs Up",
            "❤️" to "❤️ Heart",
            "😂" to "😂 Laugh",
            "🔥" to "🔥 Fire",
            "🎉" to "🎉 Celebrate",
            "🙏" to "🙏 Thanks",
            "😢" to "😢 Sad",
            "👀" to "👀 Eyes",
        )

    private val defaultLabelByKey: Map<String, String> = defaultChoices.toMap()

    fun reactionKey(type: TdApi.ReactionType?): String? =
        when (type) {
            is TdApi.ReactionTypeEmoji -> type.emoji?.takeIf { it.isNotBlank() }
            is TdApi.ReactionTypeCustomEmoji ->
                if (type.customEmojiId != 0L) "$CUSTOM_EMOJI_PREFIX${type.customEmojiId}" else null
            is TdApi.ReactionTypePaid -> PAID_KEY
            else -> null
        }

    /** Display symbol for a sentinel key, or null when the key renders as itself. */
    fun displaySymbol(key: String): String? = if (key == PAID_KEY) PAID_SYMBOL else null

    fun toTdReactionType(key: String): TdApi.ReactionType? {
        if (key.isBlank() || key == PAID_KEY) return null
        if (key.startsWith(CUSTOM_EMOJI_PREFIX)) {
            val customEmojiId = key.removePrefix(CUSTOM_EMOJI_PREFIX).toLongOrNull() ?: return null
            if (customEmojiId == 0L) return null
            return TdApi.ReactionTypeCustomEmoji(customEmojiId)
        }
        return TdApi.ReactionTypeEmoji(key)
    }

    fun fromInteractionInfo(info: TdApi.MessageInteractionInfo?): Pair<List<MessageReactionSummary>, Boolean> {
        val messageReactions = info?.reactions ?: return emptyList<MessageReactionSummary>() to false
        val mapped =
            messageReactions.reactions.orEmpty().mapNotNull { reaction ->
                val key = reactionKey(reaction.type) ?: return@mapNotNull null
                val senderIds =
                    reaction.recentSenderIds.orEmpty().mapNotNull { sender ->
                        when (sender) {
                            is TdApi.MessageSenderUser -> sender.userId
                            is TdApi.MessageSenderChat -> sender.chatId
                            else -> null
                        }
                    }
                MessageReactionSummary(
                    key = key,
                    totalCount = reaction.totalCount.coerceAtLeast(1),
                    isChosen = reaction.isChosen,
                    recentSenderIds = senderIds,
                )
            }
        return mapped to messageReactions.canGetAddedReactions
    }

    fun applyOptimisticToggle(
        reactions: List<MessageReactionSummary>,
        key: String,
        add: Boolean,
    ): List<MessageReactionSummary> {
        val existingIdx = reactions.indexOfFirst { it.key == key }
        return if (add) {
            if (existingIdx >= 0) {
                reactions.mapIndexed { idx, item ->
                    if (idx == existingIdx) {
                        item.copy(
                            totalCount = if (item.isChosen) item.totalCount else item.totalCount + 1,
                            isChosen = true,
                        )
                    } else {
                        item
                    }
                }
            } else {
                reactions + MessageReactionSummary(key = key, totalCount = 1, isChosen = true)
            }
        } else {
            if (existingIdx < 0) {
                reactions
            } else {
                reactions.mapNotNull { item ->
                    if (item.key != key) {
                        item
                    } else if (item.totalCount <= 1) {
                        null
                    } else {
                        item.copy(totalCount = item.totalCount - 1, isChosen = false)
                    }
                }
            }
        }
    }

    fun fromAvailableReactions(
        available: TdApi.AvailableReactions,
        maxCount: Int = MAX_AVAILABLE_REACTIONS,
        customEmojiLabelResolver: (String) -> String? = { TelegramManager.getCustomEmojiSticker(it)?.emoji },
    ): AvailableReactionsResult {
        val seen = linkedSetOf<String>()
        val options = mutableListOf<AvailableReactionOption>()
        val sources =
            listOf(
                available.topReactions.orEmpty(),
                available.recentReactions.orEmpty(),
                available.popularReactions.orEmpty(),
            )
        for (source in sources) {
            for (item in source) {
                if (options.size >= maxCount) break
                val key = reactionKey(item.type) ?: continue
                if (key == PAID_KEY) continue
                if (!seen.add(key)) continue
                options.add(
                    AvailableReactionOption(
                        key = key,
                        label = availableLabel(key, customEmojiLabelResolver),
                        needsPremium = item.needsPremium,
                        isCustomEmoji = key.startsWith(CUSTOM_EMOJI_PREFIX),
                    ),
                )
            }
            if (options.size >= maxCount) break
        }
        val reason = unavailabilityMessage(available.unavailabilityReason, options.isEmpty() && !available.allowCustomEmoji)
        return AvailableReactionsResult(
            options = options,
            allowCustomEmoji = available.allowCustomEmoji,
            unavailableReason = reason,
            fromFallback = false,
        )
    }

    private fun availableLabel(
        key: String,
        customEmojiLabelResolver: (String) -> String?,
    ): String =
        if (key.startsWith(CUSTOM_EMOJI_PREFIX)) {
            val symbol = customEmojiLabelResolver(key)?.ifBlank { "✨" } ?: "✨"
            "$symbol Custom Emoji"
        } else {
            labelForReactionKey(key)
        }

    fun fallbackAvailableReactions(): AvailableReactionsResult =
        AvailableReactionsResult(
            options = defaultChoices.map { (key, label) -> AvailableReactionOption(key = key, label = label) },
            allowCustomEmoji = true,
            unavailableReason = null,
            fromFallback = true,
        )

    fun labelForReactionKey(key: String): String = if (key == PAID_KEY) "$PAID_SYMBOL Star" else defaultLabelByKey[key] ?: key

    private fun unavailabilityMessage(
        reason: TdApi.ReactionUnavailabilityReason?,
        noOptionsAllowed: Boolean,
    ): String? =
        when (reason) {
            is TdApi.ReactionUnavailabilityReasonAnonymousAdministrator ->
                "Anonymous administrators cannot react to messages"
            is TdApi.ReactionUnavailabilityReasonGuest ->
                "Join this chat to react to messages"
            is TdApi.ReactionUnavailabilityReasonRestricted ->
                "Reactions are disabled for this message"
            else -> if (noOptionsAllowed) "Reactions are disabled for this message" else null
        }
}
