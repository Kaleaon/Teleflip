// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickActionPolicyTest {
    @Test
    fun defaultsPinStickerAndPhoto() {
        assertEquals(
            listOf(QuickActionPolicy.ACTION_STICKER, QuickActionPolicy.ACTION_PHOTO),
            QuickActionPolicy.DEFAULT_ENABLED,
        )
    }

    @Test
    fun toggleAddsAndRemovesInCanonicalOrder() {
        val withVoice =
            QuickActionPolicy.toggle(QuickActionPolicy.DEFAULT_ENABLED, QuickActionPolicy.ACTION_VOICE)
        assertEquals(
            listOf(
                QuickActionPolicy.ACTION_STICKER,
                QuickActionPolicy.ACTION_PHOTO,
                QuickActionPolicy.ACTION_VOICE,
            ),
            withVoice,
        )
        assertEquals(
            listOf(QuickActionPolicy.ACTION_PHOTO, QuickActionPolicy.ACTION_VOICE),
            QuickActionPolicy.toggle(withVoice, QuickActionPolicy.ACTION_STICKER),
        )
    }

    @Test
    fun encodeDecodeRoundTripsAndDropsUnknown() {
        val encoded = QuickActionPolicy.encode(listOf(QuickActionPolicy.ACTION_FILE, "bogus"))
        assertEquals(listOf(QuickActionPolicy.ACTION_FILE), QuickActionPolicy.decode(encoded))
        assertEquals(emptyList<String>(), QuickActionPolicy.decode(""))
        assertNull(QuickActionPolicy.decode(null))
    }
}
