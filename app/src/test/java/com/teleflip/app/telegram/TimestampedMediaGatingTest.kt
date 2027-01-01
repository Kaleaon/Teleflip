package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.resolveForTest
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Joe, Jan 1 2027: "timestamp links" showed when it shouldn't.
 * TDLib's hasTimestampedMedia only discriminates own media from
 * the replied-to message's; the stored label flag must also
 * require an actual media-timestamp entity in the content.
 */
class TimestampedMediaGatingTest {
    private val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })

    private fun createModelFlow(messages: MutableStateFlow<Map<Long, List<MessageModel>>> = MutableStateFlow(emptyMap())): MessageModelFlow =
        MessageModelFlow(
            messages = messages,
            findChatById = { null },
            availableMessageEffectIds = MutableStateFlow(emptyList()),
            messageExtractFlow = extractFlow,
            extractMediaFileInfo = { Pair(0, null) },
            extractLinkPreview = { null },
            fileReferenceIndex = FileReferenceIndex(),
            downloadedFilePaths = BoundedCache(16),
            userCache = BoundedCache(16),
            messageEffectCache = BoundedCache(16),
            messageEffectPending = mutableSetOf(),
            lastReadOutboxIds = BoundedCache(16),
            replacedMessageIds = BoundedCache(16),
            pollMessageIds = BoundedCache(16),
            tdClient = { null },
            resultHandler = Client.ResultHandler {},
            getSenderDisplayName = { "Alex" },
            formatTime = { "19:43" },
        )

    private fun timestampEntity(
        offset: Int,
        length: Int,
    ): TdApi.TextEntity = TdApi.TextEntity(offset, length, TdApi.TextEntityTypeMediaTimestamp(83))

    private fun videoMessage(caption: TdApi.FormattedText): TdApi.Message =
        TdApi.Message().apply {
            id = 101L
            chatId = 50L
            hasTimestampedMedia = true
            content =
                TdApi.MessageVideo().apply {
                    video = TdApi.Video()
                    this.caption = caption
                }
        }

    @Test
    fun mediaWithoutTimestampEntityIsNotLabelled() {
        val msg = videoMessage(TdApi.FormattedText("just a clip", emptyArray()))
        assertFalse(createModelFlow().toMessageModel(msg).hasTimestampedMedia)
    }

    @Test
    fun mediaWithCaptionTimestampEntityIsLabelled() {
        val caption =
            TdApi.FormattedText(
                "intro 1:23 here",
                arrayOf(timestampEntity(6, 4)),
            )
        assertTrue(createModelFlow().toMessageModel(videoMessage(caption)).hasTimestampedMedia)
    }

    @Test
    fun repliedToTimestampIsNotLabelledAsOwnMedia() {
        val msg =
            TdApi.Message().apply {
                id = 102L
                chatId = 50L
                // Timestamp points at the replied-to message's media.
                hasTimestampedMedia = false
                content =
                    TdApi.MessageText(
                        TdApi.FormattedText("see 1:23", arrayOf(timestampEntity(4, 4))),
                        null,
                        null,
                    )
            }
        assertFalse(createModelFlow().toMessageModel(msg).hasTimestampedMedia)
    }

    @Test
    fun linkPreviewDescriptionTimestampEntityCounts() {
        val preview =
            TdApi.LinkPreview().apply {
                description =
                    TdApi.FormattedText(
                        "chapters 1:23",
                        arrayOf(timestampEntity(9, 4)),
                    )
            }
        val msg =
            TdApi.Message().apply {
                id = 103L
                chatId = 50L
                hasTimestampedMedia = true
                content =
                    TdApi.MessageText(
                        TdApi.FormattedText("watch this", emptyArray()),
                        preview,
                        null,
                    )
            }
        assertTrue(createModelFlow().toMessageModel(msg).hasTimestampedMedia)
    }

    @Test
    fun contentUpdateRemovingTimestampClearsLabelAndAddingCaptionTimestampSetsIt() {
        val initial =
            MessageModel(
                id = 200L,
                chatId = 77L,
                senderName = "Alex",
                text = "🎬 [Video]",
                time = "19:43",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                secondaryMetadata = MessageSecondaryMetadata(hasTimestampedMedia = true),
            )
        val messages = MutableStateFlow(mapOf(77L to listOf(initial)))
        val flow = createModelFlow(messages)

        flow.handleMessageContentUpdated(
            77L,
            200L,
            TdApi.MessageVideo().apply {
                video = TdApi.Video()
                caption = TdApi.FormattedText("no stamps now", emptyArray())
            },
        )
        assertFalse(messages.value[77L]!!.single().hasTimestampedMedia)

        flow.handleMessageContentUpdated(
            77L,
            200L,
            TdApi.MessageVideo().apply {
                video = TdApi.Video()
                caption =
                    TdApi.FormattedText(
                        "back at 1:23",
                        arrayOf(timestampEntity(8, 4)),
                    )
            },
        )
        assertTrue(messages.value[77L]!!.single().hasTimestampedMedia)
    }

    @Test
    fun textEditKeepsStoredDiscriminatorAndOutOfBoundsPreviewEntityIsIgnored() {
        val initial =
            MessageModel(
                id = 400L,
                chatId = 99L,
                senderName = "Alex",
                text = "see 1:23",
                time = "19:43",
                isOutbound = false,
                secondaryMetadata = MessageSecondaryMetadata(hasTimestampedMedia = true),
            )
        val messages = MutableStateFlow(mapOf(99L to listOf(initial)))
        val flow = createModelFlow(messages)

        // Keeping the timestamp preserves the stored discriminator.
        flow.handleMessageContentUpdated(
            99L,
            400L,
            TdApi.MessageText(
                TdApi.FormattedText("still 1:23", arrayOf(timestampEntity(6, 4))),
                null,
                null,
            ),
        )
        assertTrue(messages.value[99L]!!.single().hasTimestampedMedia)

        // Removing it clears the label.
        flow.handleMessageContentUpdated(
            99L,
            400L,
            TdApi.MessageText(
                TdApi.FormattedText("no stamps", emptyArray()),
                null,
                null,
            ),
        )
        assertFalse(messages.value[99L]!!.single().hasTimestampedMedia)

        // An out-of-bounds preview-description entity does not count.
        val preview =
            TdApi.LinkPreview().apply {
                description =
                    TdApi.FormattedText(
                        "short",
                        arrayOf(timestampEntity(9, 4)),
                    )
            }
        val msg =
            TdApi.Message().apply {
                id = 401L
                chatId = 99L
                hasTimestampedMedia = true
                content =
                    TdApi.MessageText(
                        TdApi.FormattedText("watch", emptyArray()),
                        preview,
                        null,
                    )
            }
        assertFalse(flow.toMessageModel(msg).hasTimestampedMedia)
    }

    @Test
    fun ephemeralDiscriminatorWithoutEntityIsNotLabelled() {
        val initial =
            MessageModel(
                id = 300L,
                chatId = 88L,
                senderName = "Alex",
                text = "hi",
                time = "19:43",
                isOutbound = false,
            )
        val messages = MutableStateFlow(mapOf(88L to listOf(initial)))
        val flow = createModelFlow(messages)

        flow.handleMessageEphemeralContentUpdated(
            88L,
            300L,
            TdApi.EphemeralMessageContent().apply {
                canBeSaved = true
                hasTimestampedMedia = true
                content =
                    TdApi.MessageText(
                        TdApi.FormattedText("only for you", emptyArray()),
                        null,
                        null,
                    )
            },
        )
        assertFalse(messages.value[88L]!!.single().hasTimestampedMedia)

        flow.handleMessageEphemeralContentUpdated(
            88L,
            300L,
            TdApi.EphemeralMessageContent().apply {
                canBeSaved = true
                hasTimestampedMedia = true
                content =
                    TdApi.MessageVideo().apply {
                        video = TdApi.Video()
                        caption =
                            TdApi.FormattedText(
                                "at 1:23",
                                arrayOf(timestampEntity(3, 4)),
                            )
                    }
            },
        )
        assertTrue(messages.value[88L]!!.single().hasTimestampedMedia)
    }
}
