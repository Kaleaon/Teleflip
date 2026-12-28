// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.RevenueStateLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ChatCacheStreamingCodecTest {
    private lateinit var root: File
    private lateinit var store: ChatCacheStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("chat-cache-stream-test").toFile()
        store = ChatCacheStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun decodeLegacyFlatJsonl_decodesCoreSecondaryPackedAndSkipsUnknownKeys() {
        val legacyLine =
            """{"id":42,"title":"Legacy \"Chat\"","lastMessage":"Hi","time":"09:30",""" +
                """"unreadCount":5,"chatType":"GROUP","avatarLetters":"LC","isPinned":true,""" +
                """"verificationWarningState":1,"paidMessageStarCount":15,""" +
                """"publicUsername":"legacy_grp","memberCount":120,"isVerified":true,""" +
                """"hasBusinessInfo":true,"hasBusinessStartPage":true,"hasBusinessStartPageSticker":true,""" +
                """"hasBusinessOpeningHours":true,"businessOpeningHoursIntervalCount":4,""" +
                """"businessOpeningHoursDaysCovered":5,"businessOpeningHoursWeeklyQuarterHours":160,""" +
                """"hasBusinessLocation":true,"businessLocationDetailCode":2,""" +
                """"revenueWithdrawalEnabled":true,"hasAvailableRevenue":true,""" +
                """"botHasMediaPreviews":true,"botHasMenuButton":true,""" +
                """"futureNestedObj":{"a":[1,2,{"b":true}],"c":"str"},"futureArr":[null,false,3.14]}"""

        val decoded = ChatCacheCodec.decodeChat(legacyLine)
        assertNotNull(decoded)
        decoded!!
        assertEquals(42L, decoded.id)
        assertEquals("Legacy \"Chat\"", decoded.title)
        assertEquals(5, decoded.unreadCount)
        assertEquals(ChatType.GROUP, decoded.chatType)
        assertEquals(1, decoded.verificationWarningState)
        assertEquals(15L, decoded.paidMessageStarCount)
        assertNotNull(decoded.secondaryMetadata)
        assertEquals("legacy_grp", decoded.publicUsername)
        assertEquals(120, decoded.memberCount)
        assertTrue(decoded.isVerified)
        assertTrue(decoded.hasBusinessInfo)
        assertTrue(decoded.hasBusinessStartPage)
        assertTrue(decoded.hasBusinessStartPageSticker)
        assertTrue(decoded.hasBusinessOpeningHours)
        assertEquals(4, decoded.businessOpeningHoursIntervalCount)
        assertEquals(5, decoded.businessOpeningHoursDaysCovered)
        assertEquals(160, decoded.businessOpeningHoursWeeklyQuarterHours)
        assertTrue(decoded.hasBusinessLocation)
        assertEquals(2, decoded.businessLocationDetailCode)
        assertTrue(decoded.revenueWithdrawalEnabled)
        assertTrue(decoded.hasAvailableRevenue)
        assertTrue(decoded.botHasMediaPreviews)
        assertTrue(decoded.botHasMenuButton)
    }

    @Test
    fun decodeAllDefaultSecondaryFields_normalizesSecondaryMetadataToNull() {
        val line =
            """{"id":7,"title":"Plain","lastMessage":"","time":"","unreadCount":0,""" +
                """"chatType":"DIRECT","avatarLetters":"P","isVerified":false,"memberCount":0,"publicUsername":""}"""
        val decoded = ChatCacheCodec.decodeChat(line)
        assertNotNull(decoded)
        assertNull(decoded!!.secondaryMetadata)
    }

    @Test
    fun decodeMalformedLines_returnsNullWithoutThrowing() {
        assertNull(ChatCacheCodec.decodeChat(""))
        assertNull(ChatCacheCodec.decodeChat("{not json"))
        assertNull(ChatCacheCodec.decodeChat("{\"id\":1,\"title\":\"unterminated"))
        assertNull(ChatCacheCodec.decodeChat("{\"title\":\"missing id\"}"))
        assertNull(ChatCacheCodec.decodeChat("[1,2,3]"))
    }

    @Test
    fun encodeChatModel_matchesEncodeChatFromModelByteForByte() {
        val plainModel =
            ChatModel(
                id = 10L,
                title = "Plain",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 2,
                chatType = ChatType.DIRECT,
                avatarLetters = "P",
                isPinned = true,
                verificationWarningState = 1,
                paidMessageStarCount = 5L,
            )
        assertEquals(
            ChatCacheCodec.encodeChat(CachedChat.fromModel(plainModel)),
            ChatCacheCodec.encodeChatModel(plainModel),
        )

        val richModel =
            plainModel.copy(
                id = 20L,
                title = "Rich Group",
                chatType = ChatType.GROUP,
                secondaryMetadata =
                    ChatSecondaryMetadata(
                        // live-only, must be omitted by both paths
                        onlineMemberCount = 99,
                        memberCount = 250,
                        isVerified = true,
                        publicUsername = "rich_group",
                        botInfoState = BotInfoStateLabel.stateOf(true, false, true, false, true),
                        businessInfoState = BusinessInfoLabel.stateOf(true, true, false),
                        businessLocationState = BusinessLocationLabel.stateOfDetail(true, 3),
                        businessOpeningHoursState = BusinessOpeningHoursLabel.stateOf(true, 3, 5, 120),
                        businessGreetingState = BusinessGreetingLabel.stateOf(true, 7, 2, 3),
                        businessAwayState = BusinessAwayMessageLabel.stateOf(true, true, 1, 2, 4, 10),
                        revenueState = RevenueStateLabel.stateOf(true, true, false, true),
                    ),
            )
        val encodedViaCachedChat = ChatCacheCodec.encodeChat(CachedChat.fromModel(richModel))
        val encodedDirect = ChatCacheCodec.encodeChatModel(richModel)
        assertEquals(encodedViaCachedChat, encodedDirect)
    }

    @Test
    fun saveChatModelsAndLoadChats_roundTrips500ChatsFast() {
        val models =
            (1..500).map { idx ->
                val base =
                    ChatModel(
                        id = idx.toLong(),
                        title = "Chat $idx",
                        lastMessage = "Message body $idx",
                        time = "12:00",
                        unreadCount = idx % 7,
                        chatType = if (idx % 3 == 0) ChatType.GROUP else ChatType.DIRECT,
                        avatarLetters = "C",
                        order = 1_000_000L - idx,
                    )
                if (idx % 10 == 0) {
                    base.withSecondaryMetadata {
                        it.copy(
                            isVerified = true,
                            memberCount = idx * 3,
                            publicUsername = "chat_$idx",
                        )
                    }
                } else {
                    base
                }
            }

        val writeStart = System.nanoTime()
        store.saveChatModels(models)
        val writeMs = (System.nanoTime() - writeStart) / 1_000_000.0

        val readStart = System.nanoTime()
        val loaded = store.loadChats()
        val readMs = (System.nanoTime() - readStart) / 1_000_000.0

        println("Streaming 500-chat snapshot: write=%.2f ms, decode=%.2f ms".format(writeMs, readMs))
        assertEquals(500, loaded.size)
        assertEquals(models.map { CachedChat.fromModel(it) }, loaded)
        // 90% of chats have null secondaryMetadata.
        assertEquals(450, loaded.count { it.secondaryMetadata == null })
        assertEquals(50, loaded.count { it.secondaryMetadata != null })
    }
}
