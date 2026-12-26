package com.teleflip.app.telegram

import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.PaidReactorSummary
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
    val allowPaidReaction: Boolean = false,
    val unavailableReason: String? = null,
    val fromFallback: Boolean = false,
)

sealed class PaidReactionSenderChoice {
    object Regular : PaidReactionSenderChoice()

    object Anonymous : PaidReactionSenderChoice()

    data class Chat(val chatId: Long, val title: String) : PaidReactionSenderChoice()

    fun toTdPaidReactionType(): TdApi.PaidReactionType =
        when (this) {
            is Regular -> TdApi.PaidReactionTypeRegular()
            is Anonymous -> TdApi.PaidReactionTypeAnonymous()
            is Chat -> TdApi.PaidReactionTypeChat(chatId)
        }

    fun displayLabel(): String =
        when (this) {
            is Regular -> "yourself (Public)"
            is Anonymous -> "Anonymous"
            is Chat -> title.ifBlank { "Channel" }
        }
}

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

    // Paid (Star) reactions use PAID_KEY for display and leaderboard
    // tracking, and never convert to a toggleable ReactionType so
    // toggleMessageReaction can never call RemoveMessageReaction on them.
    // Sending and privacy updates go through dedicated paid reaction APIs.
    const val PAID_KEY = "paid_star"
    const val PAID_SYMBOL = "⭐"
    const val MAX_AVAILABLE_REACTIONS = 27
    const val ADDED_REACTIONS_PAGE_LIMIT = 27
    const val AVAILABLE_REACTIONS_ROW_SIZE = 9
    const val DEFAULT_REACTION_EMOJI = "👍"

    val DEFAULT_REACTION_CHOICES: List<Pair<String, String>> =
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

    private val defaultLabelByKey: Map<String, String> = DEFAULT_REACTION_CHOICES.toMap()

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

    fun fromPaidReactors(
        info: TdApi.MessageInteractionInfo?,
        senderNameResolver: ((TdApi.MessageSender?) -> String)? = null,
    ): List<PaidReactorSummary> {
        val paidReactors = info?.reactions?.paidReactors ?: return emptyList()
        return paidReactors.map { reactor ->
            val sender = reactor.senderId
            val senderId =
                when (sender) {
                    is TdApi.MessageSenderUser -> sender.userId
                    is TdApi.MessageSenderChat -> sender.chatId
                    else -> 0L
                }
            val isChatSender = sender is TdApi.MessageSenderChat
            val senderName =
                if (reactor.isAnonymous) {
                    "Anonymous"
                } else {
                    senderNameResolver?.invoke(sender).orEmpty()
                }
            PaidReactorSummary(
                senderId = senderId,
                isChatSender = isChatSender,
                senderName = senderName,
                starCount = reactor.starCount.coerceAtLeast(0L),
                isTop = reactor.isTop,
                isMe = reactor.isMe,
                isAnonymous = reactor.isAnonymous,
            )
        }
    }

    fun applyOptimisticPaidReaction(
        reactions: List<MessageReactionSummary>,
        starCount: Long,
    ): List<MessageReactionSummary> {
        val delta = starCount.coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val existingIdx = reactions.indexOfFirst { it.key == PAID_KEY }
        return if (existingIdx >= 0) {
            reactions.mapIndexed { idx, item ->
                if (idx == existingIdx) {
                    item.copy(
                        totalCount = (item.totalCount.toLong() + delta).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        isChosen = true,
                    )
                } else {
                    item
                }
            }
        } else {
            reactions + MessageReactionSummary(key = PAID_KEY, totalCount = delta, isChosen = true)
        }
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
        val allItems =
            sequenceOf(
                available.topReactions,
                available.recentReactions,
                available.popularReactions,
            ).flatMap { it?.asSequence() ?: emptySequence() }
        val allowPaidReaction = allItems.any { it.type is TdApi.ReactionTypePaid }
        val seen = linkedSetOf<String>()
        val options =
            allItems
                .mapNotNull { item ->
                    val key =
                        reactionKey(item.type)?.takeIf { it != PAID_KEY && seen.add(it) }
                            ?: return@mapNotNull null
                    AvailableReactionOption(
                        key = key,
                        label = resolveAvailableLabel(key, customEmojiLabelResolver),
                        needsPremium = item.needsPremium,
                        isCustomEmoji = key.startsWith(CUSTOM_EMOJI_PREFIX),
                    )
                }
                .take(maxCount)
                .toList()
        val noOptionsAllowed = options.isEmpty() && !available.allowCustomEmoji && !allowPaidReaction
        val reason = resolveUnavailabilityMessage(available.unavailabilityReason, noOptionsAllowed)
        return AvailableReactionsResult(
            options = options,
            allowCustomEmoji = available.allowCustomEmoji,
            allowPaidReaction = allowPaidReaction,
            unavailableReason = reason,
            fromFallback = false,
        )
    }

    fun fallbackAvailableReactions(): AvailableReactionsResult =
        AvailableReactionsResult(
            options = DEFAULT_REACTION_CHOICES.map { (key, label) -> AvailableReactionOption(key = key, label = label) },
            allowCustomEmoji = true,
            unavailableReason = null,
            fromFallback = true,
        )

    fun labelForReactionKey(key: String): String = if (key == PAID_KEY) "$PAID_SYMBOL Star" else defaultLabelByKey[key] ?: key
}

fun resolveDefaultReactionEmoji(type: TdApi.ReactionType?): String =
    (type as? TdApi.ReactionTypeEmoji)
        ?.emoji
        ?.takeIf { it.isNotBlank() }
        ?: ReactionMapper.DEFAULT_REACTION_EMOJI

private fun resolveAvailableLabel(
    key: String,
    customEmojiLabelResolver: (String) -> String?,
): String =
    if (key.startsWith(ReactionMapper.CUSTOM_EMOJI_PREFIX)) {
        val symbol = customEmojiLabelResolver(key)?.ifBlank { "✨" } ?: "✨"
        "$symbol Custom Emoji"
    } else {
        ReactionMapper.labelForReactionKey(key)
    }

private fun resolveUnavailabilityMessage(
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
