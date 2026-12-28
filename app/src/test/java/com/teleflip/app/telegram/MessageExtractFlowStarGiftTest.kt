// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.resolveForTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageExtractFlowStarGiftTest {
    private val extractor = MessageExtractFlow(resolveText = { it.resolveForTest() })

    @Test
    fun messageGiftExtractsReadableLabelAndMapsToStarGiftMediaType() {
        val sticker =
            TdApi.Sticker().apply {
                emoji = "🎂"
            }
        val gift =
            TdApi.Gift().apply {
                id = 101L
                this.sticker = sticker
                starCount = 25L
            }
        val content =
            TdApi.MessageGift().apply {
                this.gift = gift
                text = TdApi.FormattedText("Happy birthday!", emptyArray())
                isSaved = true
                canBeUpgraded = true
            }

        val text = extractor.extractMessageText(content)
        assertNotEquals("[Message]", text)
        assertTrue(text.contains("🎂"))
        assertTrue(text.contains("25 Stars"))
        assertTrue(text.contains("Saved"))
        assertTrue(text.contains("Happy birthday!"))
        assertEquals(MediaType.STAR_GIFT, extractor.extractMediaType(content))
    }

    @Test
    fun messageUpgradedGiftExtractsTitleNumberAndMapsToStarGiftMediaType() {
        val modelSticker =
            TdApi.Sticker().apply {
                emoji = "💎"
            }
        val model =
            TdApi.UpgradedGiftModel().apply {
                name = "Crystal"
                sticker = modelSticker
            }
        val upgradedGift =
            TdApi.UpgradedGift().apply {
                id = 202L
                title = "Eternal Rose"
                number = 123
                this.model = model
            }
        val content =
            TdApi.MessageUpgradedGift().apply {
                gift = upgradedGift
                text = TdApi.FormattedText("Collector edition", emptyArray())
                isSaved = true
            }

        val text = extractor.extractMessageText(content)
        assertNotEquals("[Message]", text)
        assertTrue(text.contains("💎"))
        assertTrue(text.contains("Eternal Rose"))
        assertTrue(text.contains("#123"))
        assertTrue(text.contains("Saved"))
        assertTrue(text.contains("Collector edition"))
        assertEquals(MediaType.STAR_GIFT, extractor.extractMediaType(content))
    }
}
