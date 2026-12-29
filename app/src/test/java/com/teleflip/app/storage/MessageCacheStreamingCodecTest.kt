// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MessageCacheStreamingCodecTest {
    private lateinit var root: File
    private lateinit var store: ChatCacheStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("msg-cache-stream-test").toFile()
        store = ChatCacheStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun legacy70FieldJson(msg: CachedMessage): String =
        buildString {
            append("{\"id\":${msg.id},\"chatId\":${msg.chatId},\"senderName\":\"${msg.senderName}\"")
            append(",\"text\":\"${msg.text}\",\"time\":\"${msg.time}\",\"isOutbound\":${msg.isOutbound}")
            append(",\"status\":\"${msg.status.name}\",\"mediaType\":\"${msg.mediaType.name}\"")
            append(",\"mediaCaption\":\"${msg.mediaCaption}\",\"mediaFileId\":${msg.mediaFileId}")
            append(",\"durationSeconds\":${msg.durationSeconds},\"latitude\":${msg.latitude}")
            append(",\"longitude\":${msg.longitude},\"stickerEmoji\":\"${msg.stickerEmoji}\"")
            append(",\"isPremiumSticker\":${msg.isPremiumSticker},\"replyToMessageId\":${msg.replyToMessageId}")
            append(",\"replyToPreview\":\"${msg.replyToPreview}\",\"isEdited\":${msg.isEdited}")
            append(",\"isPinned\":${msg.isPinned},\"reactions\":[],\"canGetAddedReactions\":${msg.canGetAddedReactions}")
            append(",\"forwardedFrom\":\"${msg.forwardedFrom}\",\"pollQuestion\":\"${msg.pollQuestion}\"")
            append(",\"pollOptions\":[],\"pollIsAnonymous\":${msg.pollIsAnonymous}")
            append(",\"pollIsClosed\":${msg.pollIsClosed},\"pollTotalVoters\":${msg.pollTotalVoters}")
            append(",\"pollIsQuiz\":${msg.pollIsQuiz},\"pollCorrectOptionIndex\":${msg.pollCorrectOptionIndex}")
            append(",\"pollExplanation\":\"${msg.pollExplanation}\"")
            append(",\"pollAllowsMultipleAnswers\":${msg.pollAllowsMultipleAnswers}")
            append(",\"pollCanAddOption\":${msg.pollCanAddOption},\"pollDescription\":\"${msg.pollDescription}\"")
            append(",\"pollMediaKind\":\"${msg.pollMediaKind}\",\"pollMembersOnly\":${msg.pollMembersOnly}")
            append(",\"pollVoteRestriction\":\"${msg.pollVoteRestriction}\"")
            append(",\"pollCountryCodes\":\"${msg.pollCountryCodes}\",\"pollAllowsRevoting\":${msg.pollAllowsRevoting}")
            append(",\"pollCanGetVoters\":${msg.pollCanGetVoters},\"pollResultsHidden\":${msg.pollResultsHidden}")
            append(",\"pollCloseDate\":${msg.pollCloseDate},\"videoHasStickers\":${msg.videoHasStickers}")
            append(",\"liveHeadingDegrees\":${msg.liveHeadingDegrees}")
            append(",\"liveProximityRadiusMeters\":${msg.liveProximityRadiusMeters}")
            append(",\"invoiceNeedShippingAddress\":${msg.invoiceNeedShippingAddress}")
            append(",\"locationAccuracyMeters\":${msg.locationAccuracyMeters}")
            append(",\"videoStartTimestampSeconds\":${msg.videoStartTimestampSeconds}")
            append(",\"voiceNoteListened\":${msg.voiceNoteListened},\"videoNoteViewed\":${msg.videoNoteViewed}")
            append(",\"videoSupportsStreaming\":${msg.videoSupportsStreaming}")
            append(",\"messageThreadId\":${msg.messageThreadId},\"selfDestructSeconds\":${msg.selfDestructSeconds}")
            append(",\"transcript\":\"${msg.transcript}\",\"starCount\":${msg.starCount}")
            append(",\"isPaidMediaLocked\":${msg.isPaidMediaLocked},\"mediaMimeType\":\"${msg.mediaMimeType}\"")
            append(",\"stickerFormat\":\"${msg.stickerFormat}\",\"hasBotButtons\":${msg.hasBotButtons}")
            append(",\"mediaFilePath\":\"\",\"senderUserId\":${msg.senderUserId}")
            append(",\"isViewOnce\":${msg.isViewOnce},\"isExpiredMedia\":${msg.isExpiredMedia}")
            append(",\"hasSpoiler\":${msg.hasSpoiler},\"effectId\":${msg.effectId}")
            append(",\"effectEmoji\":\"${msg.effectEmoji}\",\"effectIsPremium\":${msg.effectIsPremium}}")
        }

    @Test
    fun decodeLegacyFlatJsonl_decodesCoreSecondaryNestedArraysAndSkipsUnknownKeys() {
        val legacyLine =
            """{"id":42,"chatId":7,"senderName":"Alice \"A\"","text":"Hello\nWorld","time":"09:30",""" +
                """"isOutbound":true,"status":"READ","mediaType":"POLL","mediaCaption":"cap","mediaFileId":99,""" +
                """"durationSeconds":15,"latitude":40.6936,"longitude":-89.589,"stickerEmoji":"🦊",""" +
                """"isPremiumSticker":false,"replyToMessageId":5,"replyToPreview":"prev","isEdited":true,""" +
                """"isPinned":true,"reactions":[{"key":"❤️","totalCount":3,"isChosen":true,""" +
                """"recentSenderIds":[10,20],"unknownNested":{"x":1}},{"key":"👍","totalCount":1200,"isChosen":false}],""" +
                """"canGetAddedReactions":true,"forwardedFrom":"Channel","pollQuestion":"Lunch?",""" +
                """"pollOptions":[{"text":"Tacos","voterCount":2,"votePercentage":40,"isChosen":false,"id":"o1","originalIndex":1,""" +
                """"extra":"skip"},{"text":"Pizza","voterCount":3,"votePercentage":60,"isChosen":true,"originalIndex":0}],""" +
                """"pollIsAnonymous":false,"pollIsClosed":true,"pollTotalVoters":5,"pollIsQuiz":true,""" +
                """"pollCorrectOptionIndex":0,"pollExplanation":"Pizza wins","pollAllowsMultipleAnswers":true,""" +
                """"pollCanAddOption":true,"pollDescription":"Friday","pollMediaKind":"photo","pollMembersOnly":true,""" +
                """"pollVoteRestriction":"country:US","pollCountryCodes":"US,CA","pollAllowsRevoting":true,""" +
                """"pollCanGetVoters":true,"pollResultsHidden":true,"pollCloseDate":1700000000,""" +
                """"videoHasStickers":true,"liveHeadingDegrees":45,"liveProximityRadiusMeters":500,""" +
                """"invoiceNeedShippingAddress":true,"locationAccuracyMeters":12.5,"videoStartTimestampSeconds":83,""" +
                """"voiceNoteListened":true,"videoNoteViewed":true,"videoSupportsStreaming":true,""" +
                """"messageThreadId":11,"selfDestructSeconds":60,"transcript":"hi","starCount":2,""" +
                """"isPaidMediaLocked":true,"mediaMimeType":"image/jpeg","stickerFormat":"webp","hasBotButtons":true,""" +
                """"mediaFilePath":"/tmp/p.jpg","senderUserId":4242,"isViewOnce":true,"isExpiredMedia":false,""" +
                """"hasSpoiler":true,"viewCount":10,"forwardCount":2,"replyCount":1,"isAutoDelete":true,""" +
                """"effectId":777,"effectEmoji":"🔥","effectIsPremium":true,""" +
                """"futureObj":{"a":[1,2,{"b":true}]},"futureArr":[null,false,3.14]}"""

        val decoded = ChatCacheCodec.decodeMessage(legacyLine)
        assertNotNull(decoded)
        decoded!!
        assertEquals(42L, decoded.id)
        assertEquals(7L, decoded.chatId)
        assertEquals("Alice \"A\"", decoded.senderName)
        assertEquals("Hello\nWorld", decoded.text)
        assertEquals(MessageStatus.READ, decoded.status)
        assertEquals(MediaType.POLL, decoded.mediaType)
        assertEquals("/tmp/p.jpg", decoded.mediaFilePath)
        assertEquals(
            listOf(
                MessageReactionSummary("❤️", totalCount = 3, isChosen = true, recentSenderIds = listOf(10L, 20L)),
                MessageReactionSummary("👍", totalCount = 1200, isChosen = false, recentSenderIds = emptyList()),
            ),
            decoded.reactions,
        )
        assertNotNull(decoded.secondaryMetadata)
        assertEquals(40.6936, decoded.latitude, 0.0001)
        assertEquals(-89.589, decoded.longitude, 0.0001)
        assertEquals("Lunch?", decoded.pollQuestion)
        assertEquals(
            listOf(
                PollOption("Tacos", 2, 40, false, id = "o1", originalIndex = 1),
                PollOption("Pizza", 3, 60, true, id = "", originalIndex = 0),
            ),
            decoded.pollOptions,
        )
        assertFalse(decoded.pollIsAnonymous)
        assertTrue(decoded.pollIsClosed)
        assertEquals(0, decoded.pollCorrectOptionIndex)
        assertTrue(decoded.pollAllowsRevoting)
        assertTrue(decoded.pollCanGetVoters)
        assertTrue(decoded.pollResultsHidden)
        assertEquals(1700000000, decoded.pollCloseDate)
        assertEquals(12.5, decoded.locationAccuracyMeters, 0.001)
        assertEquals(45, decoded.liveHeadingDegrees)
        assertTrue(decoded.invoiceNeedShippingAddress)
    }

    @Test
    fun decodeAllDefaultSecondaryFields_normalizesSecondaryMetadataToNull() {
        val plain =
            CachedMessage(
                id = 10L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hey there!",
                time = "10:00",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
            )
        val legacyLine = legacy70FieldJson(plain)
        val decoded = ChatCacheCodec.decodeMessage(legacyLine)
        assertNotNull(decoded)
        assertNull(decoded!!.secondaryMetadata)
        assertNull(decoded.toModel().secondaryMetadata)
        assertTrue(decoded.pollIsAnonymous)
        assertEquals(-1, decoded.pollCorrectOptionIndex)
    }

    @Test
    fun decodeMalformedLinesAndInvalidEnums_returnsNullWithoutThrowing() {
        assertNull(ChatCacheCodec.decodeMessage(""))
        assertNull(ChatCacheCodec.decodeMessage("{not json"))
        assertNull(ChatCacheCodec.decodeMessage("{\"id\":1,\"text\":\"unterminated"))
        assertNull(ChatCacheCodec.decodeMessage("{\"chatId\":1,\"text\":\"missing id\"}"))
        assertNull(ChatCacheCodec.decodeMessage("[1,2,3]"))
        assertNull(ChatCacheCodec.decodeMessage("{\"id\":1,\"status\":\"INVALID_STATUS\"}"))
        assertNull(ChatCacheCodec.decodeMessage("{\"id\":1,\"mediaType\":\"INVALID_MEDIA\"}"))
    }

    @Test
    fun sparseEncoding_omitsDefaultsAndShrinksPlainTextByAtLeast60Percent() {
        val plain =
            CachedMessage(
                id = 1001L,
                chatId = 42L,
                senderName = "Alice",
                text = "Are we still on for coffee?",
                time = "10:15",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                senderUserId = 9001L,
            )
        val legacyBytes = legacy70FieldJson(plain).toByteArray(Charsets.UTF_8).size
        val sparseLine = ChatCacheCodec.encodeMessage(plain)
        val sparseBytes = sparseLine.toByteArray(Charsets.UTF_8).size

        assertFalse("Default status SENT must be omitted", sparseLine.contains("\"status\""))
        assertFalse("Default mediaType NONE must be omitted", sparseLine.contains("\"mediaType\""))
        assertFalse("Default false flags must be omitted", sparseLine.contains("\"isOutbound\""))
        assertFalse("Default pollIsAnonymous true must be omitted", sparseLine.contains("\"pollIsAnonymous\""))
        assertFalse("Default pollCorrectOptionIndex -1 must be omitted", sparseLine.contains("\"pollCorrectOptionIndex\""))
        assertFalse("Default zero numbers must be omitted", sparseLine.contains("\"latitude\""))
        assertFalse("Default empty lists must be omitted", sparseLine.contains("\"reactions\""))

        val reductionPct = (legacyBytes - sparseBytes) * 100.0 / legacyBytes
        assertTrue(
            "Expected >= 60%% size reduction for plain text message, got $sparseBytes B vs $legacyBytes B (%.1f%%)".format(reductionPct),
            reductionPct >= 60.0,
        )

        val decoded = ChatCacheCodec.decodeMessage(sparseLine)
        assertEquals(plain, decoded)
        assertNull(decoded?.secondaryMetadata)
    }

    @Test
    fun encodeMessageModel_matchesEncodeMessageFromModelByteForByte() {
        val plainModel =
            MessageModel(
                id = 10L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hello world",
                time = "10:00",
                isOutbound = true,
                status = MessageStatus.READ,
                senderUserId = 55L,
            )
        assertEquals(
            ChatCacheCodec.encodeMessage(CachedMessage.fromModel(plainModel)),
            ChatCacheCodec.encodeMessageModel(plainModel),
        )

        val liveOnlyModel =
            plainModel.copy(id = 11L).withSecondaryMetadata {
                it.copy(
                    canBeSaved = false,
                    isEphemeral = true,
                    viaBotUsername = "gif",
                    checklistTitle = "List",
                    invoiceTitle = "Pack",
                    venueTitle = "Cafe",
                )
            }
        assertEquals(
            ChatCacheCodec.encodeMessage(CachedMessage.fromModel(liveOnlyModel)),
            ChatCacheCodec.encodeMessageModel(liveOnlyModel),
        )

        val richModel =
            plainModel.copy(
                id = 12L,
                mediaType = MediaType.POLL,
                reactions =
                    listOf(
                        MessageReactionSummary("❤️", totalCount = 3, isChosen = true, recentSenderIds = listOf(1L, 2L)),
                    ),
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        latitude = 40.6936,
                        longitude = -89.589,
                        pollQuestion = "Best snack?",
                        pollOptions =
                            listOf(
                                PollOption("Tacos", 2, 40, false, id = "a", originalIndex = 1),
                                PollOption("Pizza", 3, 60, true, id = "b", originalIndex = 0),
                            ),
                        pollIsAnonymous = false,
                        pollIsClosed = true,
                        pollTotalVoters = 5,
                        pollIsQuiz = true,
                        pollCorrectOptionIndex = 0,
                        pollExplanation = "Pizza.",
                        pollAllowsMultipleAnswers = true,
                        pollCanAddOption = true,
                        pollDescription = "Friday",
                        pollMediaKind = "photo",
                        pollMembersOnly = true,
                        pollVoteRestriction = "country:US",
                        pollCountryCodes = "US,CA",
                        pollAllowsRevoting = true,
                        pollCanGetVoters = true,
                        pollResultsHidden = true,
                        pollCloseDate = 1700000000,
                        videoHasStickers = true,
                        liveHeadingDegrees = 45,
                        liveProximityRadiusMeters = 500,
                        invoiceNeedShippingAddress = true,
                        locationAccuracyMeters = 12.5,
                        videoStartTimestampSeconds = 83,
                        voiceNoteListened = true,
                        videoNoteViewed = true,
                        videoSupportsStreaming = true,
                        // Live-only fields must be ignored identically by both paths:
                        canBeSaved = false,
                        viaBotUsername = "pollbot",
                        checklistTitle = "Ignored",
                    ),
            )
        assertEquals(
            ChatCacheCodec.encodeMessage(CachedMessage.fromModel(richModel)),
            ChatCacheCodec.encodeMessageModel(richModel),
        )
    }

    @Test
    fun saveMessageModelsAndLoadMessages_benchmark750MessagesAcross15Chats() {
        val chatsCount = 15
        val messagesPerChat = 50
        val modelsByChat = LinkedHashMap<Long, List<MessageModel>>(chatsCount)
        var legacyTotalBytes = 0L

        for (chatIdx in 1..chatsCount) {
            val chatId = chatIdx.toLong() * 100L
            val list =
                (1..messagesPerChat).map { msgIdx ->
                    val id = chatId * 1000L + msgIdx
                    val base =
                        MessageModel(
                            id = id,
                            chatId = chatId,
                            senderName = if (msgIdx % 2 == 0) "You" else "Alice",
                            text = "Message #$msgIdx in chat $chatIdx",
                            time = "12:%02d".format(msgIdx % 60),
                            isOutbound = msgIdx % 2 == 0,
                            status = if (msgIdx % 2 == 0) MessageStatus.READ else MessageStatus.SENT,
                            senderUserId = 1000L + (msgIdx % 5),
                        )
                    val model =
                        when {
                            msgIdx % 20 == 0 ->
                                base.copy(
                                    mediaType = MediaType.POLL,
                                    secondaryMetadata =
                                        MessageSecondaryMetadata(
                                            pollQuestion = "Poll $msgIdx?",
                                            pollOptions =
                                                listOf(
                                                    PollOption("Yes", 3, 60, true),
                                                    PollOption("No", 2, 40, false),
                                                ),
                                            pollIsAnonymous = false,
                                            pollTotalVoters = 5,
                                        ),
                                )
                            msgIdx % 10 == 0 ->
                                base.copy(
                                    reactions =
                                        listOf(
                                            MessageReactionSummary("👍", totalCount = 2, isChosen = true, recentSenderIds = listOf(10L)),
                                        ),
                                )
                            else -> base
                        }
                    legacyTotalBytes += legacy70FieldJson(CachedMessage.fromModel(model)).toByteArray(Charsets.UTF_8).size + 1
                    model
                }
            modelsByChat[chatId] = list
        }

        val writeStart = System.nanoTime()
        for ((chatId, list) in modelsByChat) {
            store.saveMessageModels(chatId, list)
        }
        val writeMs = (System.nanoTime() - writeStart) / 1_000_000.0
        val sparseTotalBytes = store.totalBytes()

        val readStart = System.nanoTime()
        var decodedCount = 0
        var nullSecondaryCount = 0
        for ((chatId, expectedModels) in modelsByChat) {
            val loaded = store.loadMessages(chatId)
            assertEquals(expectedModels.map { CachedMessage.fromModel(it) }, loaded)
            decodedCount += loaded.size
            nullSecondaryCount += loaded.count { it.secondaryMetadata == null }
        }
        val readMs = (System.nanoTime() - readStart) / 1_000_000.0
        val reductionPct = (legacyTotalBytes - sparseTotalBytes) * 100.0 / legacyTotalBytes

        println(
            "Streaming 750-message benchmark (15 chats x 50): " +
                "bytes=%d vs legacy %d (%.1f%% smaller), write=%.2f ms, decode=%.2f ms".format(
                    sparseTotalBytes,
                    legacyTotalBytes,
                    reductionPct,
                    writeMs,
                    readMs,
                ),
        )
        assertEquals(chatsCount * messagesPerChat, decodedCount)
        // 48 of 50 messages per chat have no secondary metadata (only msgIdx 20 and 40 are polls).
        assertEquals(chatsCount * 48, nullSecondaryCount)
        assertTrue(
            "Expected >= 60%% disk byte reduction across 750 messages, got %.1f%%".format(reductionPct),
            reductionPct >= 60.0,
        )
    }
}
