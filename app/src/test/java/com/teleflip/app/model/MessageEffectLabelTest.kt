package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageEffectLabelTest {
    @Test
    fun noEffectRendersNothing() {
        assertNull(MessageEffectLabel.metaPrefix(0L, "").resolveForTest())
        assertNull(MessageEffectLabel.metaPrefix(0L, "❤️").resolveForTest())
        assertNull(MessageEffectLabel.contentDescription(0L, "❤️", isPremium = true).resolveForTest())
    }

    @Test
    fun unresolvedEffectShowsSparklesOnly() {
        assertEquals("✨ ", MessageEffectLabel.metaPrefix(42L, "").resolveForTest())
        assertEquals("✨ ", MessageEffectLabel.metaPrefix(42L, "  ").resolveForTest())
        assertEquals(
            "Message effect",
            MessageEffectLabel.contentDescription(42L, "", isPremium = false).resolveForTest(),
        )
    }

    @Test
    fun resolvedEffectShowsEmoji() {
        assertEquals("✨❤️ ", MessageEffectLabel.metaPrefix(42L, "❤️").resolveForTest())
        assertEquals(
            "Message effect ❤️",
            MessageEffectLabel.contentDescription(42L, "❤️", isPremium = false).resolveForTest(),
        )
    }

    @Test
    fun premiumEffectIsNamedAsPremium() {
        assertEquals(
            "Message effect 🎉 (Premium)",
            MessageEffectLabel.contentDescription(7L, "🎉", isPremium = true).resolveForTest(),
        )
        assertEquals(
            "Message effect (Premium)",
            MessageEffectLabel.contentDescription(7L, "", isPremium = true).resolveForTest(),
        )
    }
}
