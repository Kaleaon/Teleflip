// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBoostFeaturesTest {
    @Test
    fun getChatBoostStatusSendsQueryAndValidatesChatId() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val expected = TdApi.ChatBoostStatus("https://t.me/boost/news", intArrayOf(1), 2, 0, 5, 2, 10, 3, 25.0, emptyArray())
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                done(expected)
            }

        var invalidResult: Result<TdApi.ChatBoostStatus>? = null
        features.getChatBoostStatus(0L) { invalidResult = it }
        assertTrue(invalidResult!!.isFailure)
        assertTrue(requests.isEmpty())

        var validResult: Result<TdApi.ChatBoostStatus>? = null
        features.getChatBoostStatus(-10055L) { validResult = it }
        assertTrue(validResult!!.isSuccess)
        assertEquals(2, validResult!!.getOrThrow().level)
        val sent = requests.single() as TdApi.GetChatBoostStatus
        assertEquals(-10055L, sent.chatId)
    }

    @Test
    fun getChatBoostSlotsSendsGetAvailableChatBoostSlots() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val slot = TdApi.ChatBoostSlot(1, 0L, 0, 0, 0)
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                done(TdApi.ChatBoostSlots(arrayOf(slot)))
            }

        var result: Result<TdApi.ChatBoostSlots>? = null
        features.getChatBoostSlots { result = it }
        assertTrue(result!!.isSuccess)
        assertEquals(1, result!!.getOrThrow().slots.size)
        assertTrue(requests.single() is TdApi.GetAvailableChatBoostSlots)
    }

    @Test
    fun boostChatValidatesArgumentsAndSendsBoostChatQuery() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                done(TdApi.ChatBoostSlots(emptyArray()))
            }

        var badChat: Result<TdApi.ChatBoostSlots>? = null
        features.boostChat(0L, intArrayOf(1)) { badChat = it }
        assertTrue(badChat!!.isFailure)

        var emptySlots: Result<TdApi.ChatBoostSlots>? = null
        features.boostChat(-10055L, intArrayOf()) { emptySlots = it }
        assertTrue(emptySlots!!.isFailure)
        assertTrue(requests.isEmpty())

        var okResult: Result<TdApi.ChatBoostSlots>? = null
        features.boostChat(-10055L, intArrayOf(3, 4)) { okResult = it }
        assertTrue(okResult!!.isSuccess)
        val sent = requests.single() as TdApi.BoostChat
        assertEquals(-10055L, sent.chatId)
        assertArrayEquals(intArrayOf(3, 4), sent.slotIds)
    }

    @Test
    fun getChatBoostLinkInfoTrimsUrlAndPropagatesTdError() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val features =
            TelegramFeatures { req, done ->
                requests.add(req)
                val infoReq = req as TdApi.GetChatBoostLinkInfo
                if (infoReq.url.contains("missing")) {
                    done(TdApi.Error(400, "BOOST_LINK_INVALID"))
                } else {
                    done(TdApi.ChatBoostLinkInfo(true, -10077L))
                }
            }

        var blankResult: Result<TdApi.ChatBoostLinkInfo>? = null
        features.getChatBoostLinkInfo("   ") { blankResult = it }
        assertTrue(blankResult!!.isFailure)
        assertTrue(requests.isEmpty())

        var okResult: Result<TdApi.ChatBoostLinkInfo>? = null
        features.getChatBoostLinkInfo("  https://t.me/boost/news  ") { okResult = it }
        assertTrue(okResult!!.isSuccess)
        assertEquals(-10077L, okResult!!.getOrThrow().chatId)
        assertEquals("https://t.me/boost/news", (requests.last() as TdApi.GetChatBoostLinkInfo).url)

        var errResult: Result<TdApi.ChatBoostLinkInfo>? = null
        features.getChatBoostLinkInfo("https://t.me/boost/missing") { errResult = it }
        assertTrue(errResult!!.isFailure)
        assertEquals("BOOST_LINK_INVALID", errResult!!.exceptionOrNull()?.message)
    }
}
