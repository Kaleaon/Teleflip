package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageEffectLabelTest {
    @Test
    fun noEffectRendersNothing() {
        assertNull(MessageEffectLabel.metaPrefix(0L, ""))
        assertNull(MessageEffectLabel.metaPrefix(0L, "❤️"))
        assertNull(MessageEffectLabel.contentDescription(0L, "❤️", isPremium = true))
    }

    @Test
    fun unresolvedEffectShowsSparklesOnly() {
        assertEquals("✨ ", MessageEffectLabel.metaPrefix(42L, ""))
        assertEquals("✨ ", MessageEffectLabel.metaPrefix(42L, "  "))
        assertEquals(
            "Message effect",
            MessageEffectLabel.contentDescription(42L, "", isPremium = false),
        )
    }

    @Test
    fun resolvedEffectShowsEmoji() {
        assertEquals("✨❤️ ", MessageEffectLabel.metaPrefix(42L, "❤️"))
        assertEquals(
            "Message effect ❤️",
            MessageEffectLabel.contentDescription(42L, "❤️", isPremium = false),
        )
    }

    @Test
    fun premiumEffectIsNamedAsPremium() {
        assertEquals(
            "Message effect 🎉 (Premium)",
            MessageEffectLabel.contentDescription(7L, "🎉", isPremium = true),
        )
        assertEquals(
            "Message effect (Premium)",
            MessageEffectLabel.contentDescription(7L, "", isPremium = true),
        )
    }
}
