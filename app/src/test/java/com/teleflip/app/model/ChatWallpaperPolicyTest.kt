// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatWallpaperPolicyTest {
    private fun option(
        id: Long,
        colors: List<Int> = emptyList(),
        dimming: Int = 0,
    ) = WallpaperOption(
        id = id,
        name = "Waves",
        isDark = true,
        kind = WallpaperKind.FILL,
        colors = colors,
        darkThemeDimming = dimming,
    )

    @Test
    fun pickerOptionsDedupeAndCap() {
        val many = (1L..40L).map { option(it) } + option(1L)
        val picked = ChatWallpaperPolicy.pickerOptions(many)
        assertEquals(ChatWallpaperPolicy.MAX_OPTIONS, picked.size)
        assertEquals(1L, picked.first().id)
    }

    @Test
    fun menuLabelMarksCurrentOnly() {
        assertEquals("🎨 Waves ✓", ChatWallpaperPolicy.menuLabel(option(7L), currentId = 7L))
        assertEquals("🎨 Waves", ChatWallpaperPolicy.menuLabel(option(7L), currentId = 8L))
        assertEquals("🎨 Waves", ChatWallpaperPolicy.menuLabel(option(0L), currentId = 0L))
    }

    @Test
    fun argbAddsOpaqueAlpha() {
        assertEquals(0xFF112233.toInt(), ChatWallpaperPolicy.argb(0x112233))
        assertEquals(0xFF112233.toInt(), ChatWallpaperPolicy.argb(0xFF112233.toInt()))
    }

    @Test
    fun dimmingDarkensTowardBlackAndClamps() {
        val white = 0xFFFFFFFF.toInt()
        assertEquals(white, ChatWallpaperPolicy.dimmed(white, 0))
        assertEquals(0xFF000000.toInt(), ChatWallpaperPolicy.dimmed(white, 100))
        assertEquals(0xFF000000.toInt(), ChatWallpaperPolicy.dimmed(white, 250))
        assertEquals(white, ChatWallpaperPolicy.dimmed(white, -5))
    }

    @Test
    fun paintColorsDimOnlyForDarkTheme() {
        val opt = option(1L, colors = listOf(0xFFFFFF, 0x000000), dimming = 50)
        assertEquals(
            listOf(0xFF7F7F7F.toInt(), 0xFF000000.toInt()),
            ChatWallpaperPolicy.paintColors(opt, forDarkTheme = true),
        )
        assertEquals(
            listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt()),
            ChatWallpaperPolicy.paintColors(opt, forDarkTheme = false),
        )
        assertEquals(emptyList<Int>(), ChatWallpaperPolicy.paintColors(option(2L), forDarkTheme = true))
    }
}
