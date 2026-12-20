// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBoostPolicyTest {
    @Test
    fun parseBoostLinkAcceptsAllSupportedTmeAndTelegramMeFormats() {
        assertEquals("https://t.me/boost/news_channel", ChatBoostPolicy.parseBoostLink("https://t.me/boost/news_channel"))
        assertEquals("https://t.me/boost/news_channel", ChatBoostPolicy.parseBoostLink("http://t.me/boost/news_channel/"))
        assertEquals("https://t.me/boost/news_channel", ChatBoostPolicy.parseBoostLink("t.me/boost/news_channel"))
        assertEquals("https://t.me/boost/news_channel", ChatBoostPolicy.parseBoostLink("https://www.telegram.me/boost/news_channel"))
        assertEquals("https://t.me/boost?c=1234567890", ChatBoostPolicy.parseBoostLink("https://t.me/boost?c=1234567890"))
        assertEquals("https://t.me/boost?c=1234567890", ChatBoostPolicy.parseBoostLink("t.me/boost?c=1234567890"))
        assertEquals("https://t.me/boost?c=98765", ChatBoostPolicy.parseBoostLink("telegram.me/boost?c=98765#top"))
        assertEquals("https://t.me/my_channel?boost", ChatBoostPolicy.parseBoostLink("https://t.me/my_channel?boost"))
        assertEquals("https://t.me/my_channel?boost", ChatBoostPolicy.parseBoostLink("t.me/my_channel?boost=1"))
        assertEquals("https://t.me/my_channel?boost", ChatBoostPolicy.parseBoostLink("telegram.me/my_channel?ref=1&boost"))
        assertEquals("https://t.me/c/123456?boost", ChatBoostPolicy.parseBoostLink("https://t.me/c/123456?boost"))
        assertEquals("https://t.me/c/123456?boost", ChatBoostPolicy.parseBoostLink("t.me/c/123456?boost"))
        assertEquals("https://t.me/c/123456?boost", ChatBoostPolicy.parseBoostLink("  https://T.ME/C/123456?BOOST  "))
    }

    @Test
    fun parseBoostLinkAcceptsTgSchemeForms() {
        assertEquals("tg://boost?domain=my_channel", ChatBoostPolicy.parseBoostLink("tg://boost?domain=my_channel"))
        assertEquals("tg://boost?domain=my_channel", ChatBoostPolicy.parseBoostLink("TG://BOOST?foo=1&DOMAIN=my_channel#frag"))
        assertEquals("tg://boost?channel=123456", ChatBoostPolicy.parseBoostLink("tg://boost?channel=123456"))
        assertEquals("tg://boost?channel=123456", ChatBoostPolicy.parseBoostLink("tg://boost?c=123456"))
    }

    @Test
    fun parseBoostLinkRejectsInvalidAndNonBoostUrls() {
        assertNull(ChatBoostPolicy.parseBoostLink(null))
        assertNull(ChatBoostPolicy.parseBoostLink(""))
        assertNull(ChatBoostPolicy.parseBoostLink("   "))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost/"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost/bad!user"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost/user/extra"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost?c=abc"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/boost?c="))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/my_channel"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/my_channel/42"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/c/notanumber?boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/c/123/45?boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://t.me/joinchat?boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("tg://boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("tg://boost?domain=bad!user"))
        assertNull(ChatBoostPolicy.parseBoostLink("tg://boost?channel=abc"))
        assertNull(ChatBoostPolicy.parseBoostLink("tg://resolve?domain=boost"))
        assertNull(ChatBoostPolicy.parseBoostLink("https://example.com/boost/news"))
        assertNull(ChatBoostPolicy.parseBoostLink("ftp://t.me/boost/news"))
    }

    @Test
    fun isBoostRouteDetectsMalformedBoostUrlsWithoutFalsePositives() {
        assertTrue(ChatBoostPolicy.isBoostRoute("https://t.me/boost"))
        assertTrue(ChatBoostPolicy.isBoostRoute("https://t.me/boost/"))
        assertTrue(ChatBoostPolicy.isBoostRoute("t.me/boost?c=bad"))
        assertTrue(ChatBoostPolicy.isBoostRoute("tg://boost"))
        assertTrue(ChatBoostPolicy.isBoostRoute("tg://boost?domain="))
        assertTrue(ChatBoostPolicy.isBoostRoute("https://t.me/c/notnum?boost"))
        assertFalse(ChatBoostPolicy.isBoostRoute("https://t.me/my_channel"))
        assertFalse(ChatBoostPolicy.isBoostRoute("https://t.me/giftcode/abc"))
        assertFalse(ChatBoostPolicy.isBoostRoute("tg://resolve?domain=boost"))
        assertFalse(ChatBoostPolicy.isBoostRoute("https://example.com/boost/news"))
    }

    @Test
    fun classifySlotHandlesFreeAppliedReassignableAndLockedStates() {
        val now = 1_700_000_000L
        val targetChatId = -100111L

        val free = ChatBoostPolicy.BoostSlot(slotId = 1, currentlyBoostedChatId = 0L)
        assertEquals(ChatBoostPolicy.SlotState.FREE, ChatBoostPolicy.classifySlot(free, targetChatId, now))

        val appliedHere = ChatBoostPolicy.BoostSlot(slotId = 2, currentlyBoostedChatId = targetChatId, cooldownUntilDate = (now + 3600).toInt())
        assertEquals(ChatBoostPolicy.SlotState.APPLIED_HERE, ChatBoostPolicy.classifySlot(appliedHere, targetChatId, now))

        val locked = ChatBoostPolicy.BoostSlot(slotId = 3, currentlyBoostedChatId = -100222L, cooldownUntilDate = (now + 60).toInt())
        assertEquals(ChatBoostPolicy.SlotState.LOCKED, ChatBoostPolicy.classifySlot(locked, targetChatId, now))

        val reassignableAtBoundary = ChatBoostPolicy.BoostSlot(slotId = 4, currentlyBoostedChatId = -100222L, cooldownUntilDate = now.toInt())
        assertEquals(ChatBoostPolicy.SlotState.REASSIGNABLE, ChatBoostPolicy.classifySlot(reassignableAtBoundary, targetChatId, now))

        val reassignablePast = ChatBoostPolicy.BoostSlot(slotId = 5, currentlyBoostedChatId = -100333L, cooldownUntilDate = (now - 100).toInt())
        assertEquals(ChatBoostPolicy.SlotState.REASSIGNABLE, ChatBoostPolicy.classifySlot(reassignablePast, targetChatId, now))
    }

    @Test
    fun slotLabelsAndConfirmTextIncludeChatNamesAndUnlockDates() {
        val free = ChatBoostPolicy.BoostSlot(slotId = 1)
        assertTrue(ChatBoostPolicy.slotLabel(free, ChatBoostPolicy.SlotState.FREE).contains("Free"))
        assertEquals(
            "Apply boost slot #1 to Tech News?",
            ChatBoostPolicy.confirmBoostText("Tech News", free, ChatBoostPolicy.SlotState.FREE),
        )

        val reassignable = ChatBoostPolicy.BoostSlot(slotId = 2, currentlyBoostedChatId = -100999L)
        val reassignLabel = ChatBoostPolicy.slotLabel(reassignable, ChatBoostPolicy.SlotState.REASSIGNABLE, "Old Channel")
        assertTrue(reassignLabel.contains("Old Channel"))
        val reassignConfirm = ChatBoostPolicy.confirmBoostText("Tech News", reassignable, ChatBoostPolicy.SlotState.REASSIGNABLE, "Old Channel")
        assertTrue(reassignConfirm.contains("Old Channel"))
        assertTrue(reassignConfirm.contains("will lose this boost"))

        val locked = ChatBoostPolicy.BoostSlot(slotId = 3, currentlyBoostedChatId = -100888L, cooldownUntilDate = 1_700_000_000)
        val lockedLabel = ChatBoostPolicy.slotLabel(locked, ChatBoostPolicy.SlotState.LOCKED, "Busy Group")
        assertTrue(lockedLabel.contains("2023-11-14"))
        assertTrue(lockedLabel.contains("Busy Group"))

        val applied = ChatBoostPolicy.BoostSlot(slotId = 4, currentlyBoostedChatId = -100111L)
        assertTrue(ChatBoostPolicy.slotLabel(applied, ChatBoostPolicy.SlotState.APPLIED_HERE).contains("Already boosting"))
    }

    @Test
    fun formatErrorMapsKnownTdlibCodesToPlainText() {
        assertTrue(ChatBoostPolicy.formatError("PREMIUM_ACCOUNT_REQUIRED").contains("Premium", ignoreCase = true))
        assertTrue(ChatBoostPolicy.formatError("NO_BOOST_SLOTS").contains("Premium", ignoreCase = true))
        assertTrue(ChatBoostPolicy.formatError("BOOST_NOT_MODIFIED").contains("already applied", ignoreCase = true))
        assertTrue(ChatBoostPolicy.formatError("BOOST_WAIT_COOLDOWN").contains("cooldown", ignoreCase = true))
        assertTrue(ChatBoostPolicy.formatError("CHAT_INVALID").contains("cannot be boosted", ignoreCase = true))
        assertTrue(ChatBoostPolicy.formatError("BOOST_LINK_INVALID").contains("invalid", ignoreCase = true))
        assertEquals("Connection problem. Check your signal and try again.", ChatBoostPolicy.formatError("NETWORK_TIMEOUT"))
        assertEquals("Could not complete boost action.", ChatBoostPolicy.formatError("CUSTOM_UNKNOWN_CODE"))
        assertEquals("Could not complete boost action.", ChatBoostPolicy.formatError("  "))
    }
}
