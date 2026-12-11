package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageEffectPickerPolicyTest {
    @Test
    fun usableIdsDropsZeroDuplicatesAndCaps() {
        assertEquals(
            listOf(3L, 1L, 2L),
            MessageEffectPickerPolicy.usableIds(longArrayOf(3L, 0L, 1L, 3L, 2L)),
        )
        assertEquals(emptyList<Long>(), MessageEffectPickerPolicy.usableIds(null))
        val many = LongArray(50) { it + 1L }
        assertEquals(
            MessageEffectPickerPolicy.MAX_ENTRIES,
            MessageEffectPickerPolicy.usableIds(many).size,
        )
    }

    @Test
    fun offerNeedsIdsDraftAndNotEditing() {
        assertTrue(MessageEffectPickerPolicy.shouldOffer(listOf(1L), "hi", isEditing = false))
        assertFalse(MessageEffectPickerPolicy.shouldOffer(emptyList(), "hi", isEditing = false))
        assertFalse(MessageEffectPickerPolicy.shouldOffer(listOf(1L), "  ", isEditing = false))
        assertFalse(MessageEffectPickerPolicy.shouldOffer(listOf(1L), "hi", isEditing = true))
    }

    @Test
    fun premiumEffectsGateOnPremiumAccount() {
        val free = MessageEffectPickerPolicy.Entry(1L, "❤️", isPremium = false)
        val premium = MessageEffectPickerPolicy.Entry(2L, "🎉", isPremium = true)
        assertTrue(MessageEffectPickerPolicy.canSend(free, userIsPremium = false))
        assertFalse(MessageEffectPickerPolicy.canSend(premium, userIsPremium = false))
        assertTrue(MessageEffectPickerPolicy.canSend(premium, userIsPremium = true))
    }

    @Test
    fun rowLabelsNameEmojiAndPremium() {
        assertEquals(
            "✨❤️ Message effect",
            MessageEffectPickerPolicy.rowLabel(
                MessageEffectPickerPolicy.Entry(1L, "❤️", isPremium = false),
                userIsPremium = false,
            ),
        )
        assertEquals(
            "✨ Message effect",
            MessageEffectPickerPolicy.rowLabel(
                MessageEffectPickerPolicy.Entry(1L, "", isPremium = false),
                userIsPremium = false,
            ),
        )
        assertEquals(
            "✨🎉 Message effect (Premium only)",
            MessageEffectPickerPolicy.rowLabel(
                MessageEffectPickerPolicy.Entry(2L, "🎉", isPremium = true),
                userIsPremium = false,
            ),
        )
        assertEquals(
            "✨🎉 Message effect (Premium)",
            MessageEffectPickerPolicy.rowLabel(
                MessageEffectPickerPolicy.Entry(2L, "🎉", isPremium = true),
                userIsPremium = true,
            ),
        )
    }
}
