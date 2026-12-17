package com.teleflip.app.telegram

import com.teleflip.app.model.MessageReactionSummary
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionMapperTest {
    @Test
    fun fromInteractionInfoMapsStandardCustomAndPaid() {
        val standard =
            TdApi.MessageReaction(
                TdApi.ReactionTypeEmoji("👍"),
                5,
                true,
                TdApi.MessageSenderUser(101L),
                arrayOf(TdApi.MessageSenderUser(101L), TdApi.MessageSenderChat(-200L)),
            )
        val custom =
            TdApi.MessageReaction(
                TdApi.ReactionTypeCustomEmoji(777888L),
                2,
                false,
                null,
                arrayOf(TdApi.MessageSenderUser(303L)),
            )
        val paid =
            TdApi.MessageReaction(
                TdApi.ReactionTypePaid(),
                10,
                false,
                null,
                emptyArray(),
            )
        val info =
            TdApi.MessageInteractionInfo(
                120,
                4,
                null,
                TdApi.MessageReactions(arrayOf(standard, custom, paid), false, emptyArray(), true),
            )

        val (reactions, canGetAdded) = ReactionMapper.fromInteractionInfo(info)
        assertTrue(canGetAdded)
        assertEquals(3, reactions.size)
        assertEquals(
            MessageReactionSummary("👍", totalCount = 5, isChosen = true, recentSenderIds = listOf(101L, -200L)),
            reactions[0],
        )
        assertEquals(
            MessageReactionSummary("custom_emoji_777888", totalCount = 2, isChosen = false, recentSenderIds = listOf(303L)),
            reactions[1],
        )
        assertEquals(
            MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 10, isChosen = false),
            reactions[2],
        )
    }

    @Test
    fun fromInteractionInfoReturnsEmptyWhenNull() {
        val (reactions, canGetAdded) = ReactionMapper.fromInteractionInfo(null)
        assertTrue(reactions.isEmpty())
        assertFalse(canGetAdded)
    }

    @Test
    fun applyOptimisticToggleHandlesAddIncrementRemoveAndDecrement() {
        val initial =
            listOf(
                MessageReactionSummary("👍", totalCount = 3, isChosen = false),
                MessageReactionSummary("❤️", totalCount = 1, isChosen = true),
            )

        // Adding an already-present unchosen reaction increments count and marks chosen
        val afterAddExisting = ReactionMapper.applyOptimisticToggle(initial, "👍", add = true)
        assertEquals(MessageReactionSummary("👍", totalCount = 4, isChosen = true), afterAddExisting[0])

        // Adding a brand new reaction appends with count 1 and chosen=true
        val afterAddNew = ReactionMapper.applyOptimisticToggle(afterAddExisting, "🔥", add = true)
        assertEquals(3, afterAddNew.size)
        assertEquals(MessageReactionSummary("🔥", totalCount = 1, isChosen = true), afterAddNew[2])

        // Removing a chosen reaction with count > 1 decrements and clears isChosen
        val afterDecrement = ReactionMapper.applyOptimisticToggle(afterAddNew, "👍", add = false)
        assertEquals(MessageReactionSummary("👍", totalCount = 3, isChosen = false), afterDecrement[0])

        // Removing a chosen reaction with count == 1 removes it from the list
        val afterRemoveLast = ReactionMapper.applyOptimisticToggle(afterDecrement, "❤️", add = false)
        assertEquals(2, afterRemoveLast.size)
        assertTrue(afterRemoveLast.none { it.key == "❤️" })
    }

    @Test
    fun fromAvailableReactionsDeduplicatesCapsAndMapsUnavailability() {
        val top =
            arrayOf(
                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false),
                TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false),
                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("❤️"), false),
            )
        val recent =
            arrayOf(
                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false),
                TdApi.AvailableReaction(TdApi.ReactionTypeCustomEmoji(9001L), true),
            )
        val available =
            TdApi.AvailableReactions(
                top,
                recent,
                emptyArray(),
                true,
                false,
                null,
            )

        val result = ReactionMapper.fromAvailableReactions(available, maxCount = 2) { "🌟" }
        assertEquals(2, result.options.size)
        assertEquals("👍", result.options[0].key)
        assertEquals("❤️", result.options[1].key)
        assertTrue(result.allowCustomEmoji)
        assertNull(result.unavailableReason)
        assertFalse(result.fromFallback)

        val unrestricted = ReactionMapper.fromAvailableReactions(available, maxCount = 10) { "🌟" }
        assertEquals(3, unrestricted.options.size)
        assertEquals("custom_emoji_9001", unrestricted.options[2].key)
        assertTrue(unrestricted.options[2].isCustomEmoji)
        assertTrue(unrestricted.options[2].label.contains("🌟"))

        val disabled =
            TdApi.AvailableReactions(
                emptyArray(),
                emptyArray(),
                emptyArray(),
                false,
                false,
                TdApi.ReactionUnavailabilityReasonRestricted(),
            )
        val disabledResult = ReactionMapper.fromAvailableReactions(disabled)
        assertTrue(disabledResult.options.isEmpty())
        assertFalse(disabledResult.allowCustomEmoji)
        assertEquals("Reactions are disabled for this message", disabledResult.unavailableReason)
    }

    @Test
    fun toTdReactionTypeRoundTripsStandardAndCustom() {
        val emoji = ReactionMapper.toTdReactionType("🔥") as TdApi.ReactionTypeEmoji
        assertEquals("🔥", emoji.emoji)
        assertEquals("🔥", ReactionMapper.reactionKey(emoji))

        val custom = ReactionMapper.toTdReactionType("custom_emoji_12345") as TdApi.ReactionTypeCustomEmoji
        assertEquals(12345L, custom.customEmojiId)
        assertEquals("custom_emoji_12345", ReactionMapper.reactionKey(custom))

        assertNull(ReactionMapper.toTdReactionType(""))
        assertNull(ReactionMapper.toTdReactionType("custom_emoji_notanumber"))
        // Paid is display-only: mapped for rendering, never sendable.
        assertEquals(ReactionMapper.PAID_KEY, ReactionMapper.reactionKey(TdApi.ReactionTypePaid()))
        assertNull(ReactionMapper.toTdReactionType(ReactionMapper.PAID_KEY))
        assertEquals(ReactionMapper.PAID_SYMBOL, ReactionMapper.displaySymbol(ReactionMapper.PAID_KEY))
        assertNull(ReactionMapper.displaySymbol("👍"))
        assertEquals("⭐ Star", ReactionMapper.labelForReactionKey(ReactionMapper.PAID_KEY))
    }

    @Test
    fun fromAvailableReactionsPreservesPaidAvailability() {
        val withPaid =
            TdApi.AvailableReactions(
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false)),
                emptyArray(),
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)),
                false,
                false,
                null,
            )
        val resultWithPaid = ReactionMapper.fromAvailableReactions(withPaid, maxCount = 1)
        assertTrue(resultWithPaid.allowPaidReaction)
        assertEquals(1, resultWithPaid.options.size)
        assertNull(resultWithPaid.unavailableReason)

        val paidOnly =
            TdApi.AvailableReactions(
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)),
                emptyArray(),
                emptyArray(),
                false,
                false,
                null,
            )
        val paidOnlyResult = ReactionMapper.fromAvailableReactions(paidOnly)
        assertTrue(paidOnlyResult.allowPaidReaction)
        assertTrue(paidOnlyResult.options.isEmpty())
        assertNull(paidOnlyResult.unavailableReason)

        val withoutPaid =
            TdApi.AvailableReactions(
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false)),
                emptyArray(),
                emptyArray(),
                false,
                false,
                null,
            )
        assertFalse(ReactionMapper.fromAvailableReactions(withoutPaid).allowPaidReaction)
        assertFalse(ReactionMapper.fallbackAvailableReactions().allowPaidReaction)
    }

    @Test
    fun fromPaidReactorsParsesPublicAnonymousAndChannelSupporters() {
        val reactors =
            arrayOf(
                TdApi.PaidReactor(TdApi.MessageSenderUser(101L), 100L, true, true, false),
                TdApi.PaidReactor(null, 50L, true, false, true),
                TdApi.PaidReactor(TdApi.MessageSenderChat(-100999L), 25L, false, false, false),
            )
        val info =
            TdApi.MessageInteractionInfo(
                10,
                0,
                null,
                TdApi.MessageReactions(emptyArray(), false, reactors, false),
            )

        val mapped =
            ReactionMapper.fromPaidReactors(info) { sender ->
                when (sender) {
                    is TdApi.MessageSenderUser -> if (sender.userId == 101L) "Alice" else ""
                    is TdApi.MessageSenderChat -> if (sender.chatId == -100999L) "News Channel" else ""
                    else -> ""
                }
            }

        assertEquals(3, mapped.size)
        assertEquals(101L, mapped[0].senderId)
        assertFalse(mapped[0].isChatSender)
        assertEquals("Alice", mapped[0].senderName)
        assertEquals(100L, mapped[0].starCount)
        assertTrue(mapped[0].isTop)
        assertTrue(mapped[0].isMe)
        assertFalse(mapped[0].isAnonymous)

        assertEquals(0L, mapped[1].senderId)
        assertEquals("Anonymous", mapped[1].senderName)
        assertEquals(50L, mapped[1].starCount)
        assertTrue(mapped[1].isAnonymous)

        assertEquals(-100999L, mapped[2].senderId)
        assertTrue(mapped[2].isChatSender)
        assertEquals("News Channel", mapped[2].senderName)
        assertEquals(25L, mapped[2].starCount)
    }

    @Test
    fun applyOptimisticPaidReactionAddsAndIncrementsStarCount() {
        val added = ReactionMapper.applyOptimisticPaidReaction(emptyList(), 15L)
        assertEquals(1, added.size)
        assertEquals(MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 15, isChosen = true), added[0])

        val incremented = ReactionMapper.applyOptimisticPaidReaction(added, 10L)
        assertEquals(1, incremented.size)
        assertEquals(MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 25, isChosen = true), incremented[0])
    }

    @Test
    fun paidReactionSenderChoiceMapsToTdApiTypes() {
        assertTrue(PaidReactionSenderChoice.Regular.toTdPaidReactionType() is TdApi.PaidReactionTypeRegular)
        assertTrue(PaidReactionSenderChoice.Anonymous.toTdPaidReactionType() is TdApi.PaidReactionTypeAnonymous)
        val chatType = PaidReactionSenderChoice.Chat(-10055L, "My Channel").toTdPaidReactionType() as TdApi.PaidReactionTypeChat
        assertEquals(-10055L, chatType.chatId)
    }
}
