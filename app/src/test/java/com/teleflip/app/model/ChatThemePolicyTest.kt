package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatThemePolicyTest {
    private val heart = ChatThemeOption("❤️", lightAccent = 0xE53935, darkAccent = 0xFF8A80)
    private val wave = ChatThemeOption("🌊", lightAccent = 0x1E88E5, darkAccent = 0)

    @Test
    fun `picker drops blanks dedupes and caps`() {
        val many = (1..40).map { ChatThemeOption("theme$it") }
        val options = ChatThemePolicy.pickerOptions(listOf(heart, ChatThemeOption(" "), heart, wave) + many)
        assertEquals(ChatThemePolicy.MAX_OPTIONS, options.size)
        assertEquals(listOf("❤️", "🌊"), options.take(2).map { it.name })
    }

    @Test
    fun `menu label checks only the current theme`() {
        assertEquals("❤️ Theme ✓", ChatThemePolicy.menuLabel(heart, "❤️"))
        assertEquals("🌊 Theme", ChatThemePolicy.menuLabel(wave, "❤️"))
        assertEquals("🌊 Theme", ChatThemePolicy.menuLabel(wave, null))
    }

    @Test
    fun `current label names none gift and emoji themes`() {
        assertEquals("No chat theme", ChatThemePolicy.currentLabel(null))
        assertEquals("No chat theme", ChatThemePolicy.currentLabel(""))
        assertEquals("🎁 Gift theme", ChatThemePolicy.currentLabel(ChatThemePolicy.GIFT_THEME_MARKER))
        assertEquals("❤️ Theme", ChatThemePolicy.currentLabel("❤️"))
    }

    @Test
    fun `accent prefers the palette side and falls back`() {
        assertEquals(0xE53935, ChatThemePolicy.accentFor(heart, forDarkTheme = false))
        assertEquals(0xFF8A80, ChatThemePolicy.accentFor(heart, forDarkTheme = true))
        assertEquals(0x1E88E5, ChatThemePolicy.accentFor(wave, forDarkTheme = true))
        assertEquals(0, ChatThemePolicy.accentFor(ChatThemeOption("⭐"), forDarkTheme = true))
    }

    @Test
    fun `blend moves toward the target and clamps percent`() {
        assertEquals(0xFF7F7F7F.toInt(), ChatThemePolicy.blendToward(0xFF000000.toInt(), 0xFFFFFF, 50))
        assertEquals(0xFF123456.toInt(), ChatThemePolicy.blendToward(0xFF123456.toInt(), 0xFFFFFF, -5))
        assertEquals(0xFFFFFFFF.toInt(), ChatThemePolicy.blendToward(0xFF123456.toInt(), 0xFFFFFF, 150))
    }

    @Test
    fun `paint fallback washes the accent per palette`() {
        val light = ChatThemePolicy.paintFallbackColors(heart, forDarkTheme = false)
        val dark = ChatThemePolicy.paintFallbackColors(heart, forDarkTheme = true)
        assertEquals(1, light.size)
        assertEquals(1, dark.size)
        // Light wash is near-white, dark wash near-black; both opaque.
        assertTrue(((light[0] shr 16) and 0xFF) > 0xE0)
        assertTrue(((dark[0] shr 16) and 0xFF) < 0x60)
        assertEquals(0xFF, (light[0] ushr 24) and 0xFF)
        assertEquals(0xFF, (dark[0] ushr 24) and 0xFF)
    }

    @Test
    fun `paint fallback is empty without an accent`() {
        assertTrue(ChatThemePolicy.paintFallbackColors(ChatThemeOption("⭐"), forDarkTheme = false).isEmpty())
        assertTrue(ChatThemePolicy.paintFallbackColors(ChatThemeOption("⭐"), forDarkTheme = true).isEmpty())
    }
}
