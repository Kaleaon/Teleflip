// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.StickerItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RecentEmojiStoreTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        RecentEmojiStore(app).clear()
    }

    @Test
    fun recordsUnicodeAndCustomEmojisInMruOrderAndDeduplicates() {
        val store = RecentEmojiStore(app)
        val custom =
            StickerItem(
                fileId = 42,
                emoji = "🔥",
                filePath = "/tmp/fire.webp",
                setName = "Flames",
                customEmojiId = 9001L,
            )

        store.recordUnicode("😀")
        store.recordCustomEmoji(custom)
        store.recordUnicode("❤️")
        store.recordUnicode("😀")

        val reloaded = RecentEmojiStore(app).loadRecent()
        assertEquals(3, reloaded.size)
        assertEquals(EmojiPickerEntry.Unicode("😀"), reloaded[0])
        assertEquals(EmojiPickerEntry.Unicode("❤️"), reloaded[1])
        val customEntry = reloaded[2] as EmojiPickerEntry.Custom
        assertEquals(9001L, customEntry.sticker.customEmojiId)
        assertEquals("🔥", customEntry.sticker.emoji)
        assertEquals(42, customEntry.sticker.fileId)
        assertEquals("/tmp/fire.webp", customEntry.sticker.filePath)
    }

    @Test
    fun capsPersistedEntriesAtThirtyTwo() {
        val store = RecentEmojiStore(app)
        for (i in 1..40) {
            store.recordUnicode("e$i")
        }

        val recent = store.loadRecent()
        assertEquals(RecentEmojiStore.MAX_RECENT_EMOJIS, recent.size)
        assertEquals("e40", (recent.first() as EmojiPickerEntry.Unicode).emoji)
        assertEquals("e9", (recent.last() as EmojiPickerEntry.Unicode).emoji)
        assertTrue(recent.none { (it as EmojiPickerEntry.Unicode).emoji == "e1" })
    }
}
