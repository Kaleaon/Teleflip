package com.teleflip.app.model

import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardNavigationPolicyTest {
    private fun baseMessage(
        forwardedFrom: String = "",
        forwardSourceChatId: Long = 0L,
        forwardSourceMessageId: Long = 0L,
        forwardOriginUserId: Long = 0L,
    ): MessageModel =
        MessageModel(
            id = 10L,
            chatId = 1L,
            senderName = "You",
            text = "Saved note",
            time = "14:22",
            isOutbound = true,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
            forwardedFrom = forwardedFrom,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    forwardSourceChatId = forwardSourceChatId,
                    forwardSourceMessageId = forwardSourceMessageId,
                    forwardOriginUserId = forwardOriginUserId,
                ).orNullIfEmpty(),
        )

    @Test
    fun prefersExactChatAndMessageJumpOverDirectUserOrigin() {
        val msg =
            baseMessage(
                forwardedFrom = "Alice",
                forwardSourceChatId = -10012345L,
                forwardSourceMessageId = 999L,
                forwardOriginUserId = 42L,
            )

        val target = ForwardNavigationPolicy.resolveTarget(msg)
        assertEquals(ForwardJumpTarget.Message(chatId = -10012345L, messageId = 999L), target)
        assertTrue(ForwardNavigationPolicy.isNavigable(msg))
    }

    @Test
    fun resolvesChatOnlyTargetWhenMessageIdMissing() {
        val msg =
            baseMessage(
                forwardedFrom = "Announcements",
                forwardSourceChatId = -100777L,
                forwardSourceMessageId = 0L,
                forwardOriginUserId = 42L,
            )

        val target = ForwardNavigationPolicy.resolveTarget(msg)
        assertEquals(ForwardJumpTarget.Chat(chatId = -100777L), target)
        assertTrue(ForwardNavigationPolicy.isNavigable(msg))
    }

    @Test
    fun resolvesDirectUserTargetWhenOnlyOriginUserIdPresent() {
        val msg =
            baseMessage(
                forwardedFrom = "Alice",
                forwardOriginUserId = 42L,
            )

        val target = ForwardNavigationPolicy.resolveTarget(msg)
        assertEquals(ForwardJumpTarget.DirectUser(userId = 42L), target)
        assertTrue(ForwardNavigationPolicy.isNavigable(msg))
    }

    @Test
    fun hiddenUserAndNonForwardedReturnNullTarget() {
        val hidden = baseMessage(forwardedFrom = "Hidden User")
        val plain = baseMessage()

        assertNull(ForwardNavigationPolicy.resolveTarget(hidden))
        assertFalse(ForwardNavigationPolicy.isNavigable(hidden))
        assertNull(ForwardNavigationPolicy.resolveTarget(plain))
        assertFalse(ForwardNavigationPolicy.isNavigable(plain))
    }

    @Test
    fun chatCacheRoundTripsForwardIdsAndDefaultsLegacyLinesToZero() {
        val model =
            baseMessage(
                forwardedFrom = "Tech News Daily",
                forwardSourceChatId = -100999888L,
                forwardSourceMessageId = 54321L,
                forwardOriginUserId = 77L,
            )

        val encoded = ChatCacheCodec.encodeMessage(CachedMessage.fromModel(model))
        val decoded = ChatCacheCodec.decodeMessage(encoded)?.toModel()

        assertEquals("Tech News Daily", decoded?.forwardedFrom)
        assertEquals(-100999888L, decoded?.forwardSourceChatId)
        assertEquals(54321L, decoded?.forwardSourceMessageId)
        assertEquals(77L, decoded?.forwardOriginUserId)

        val legacyLine =
            """{"id":10,"chatId":1,"senderName":"You","text":"hi","time":"10:00",""" +
                """"isOutbound":true,"status":"READ","mediaType":"NONE","forwardedFrom":"Legacy"}"""
        val legacyDecoded = ChatCacheCodec.decodeMessage(legacyLine)?.toModel()
        assertEquals("Legacy", legacyDecoded?.forwardedFrom)
        assertEquals(0L, legacyDecoded?.forwardSourceChatId)
        assertEquals(0L, legacyDecoded?.forwardSourceMessageId)
        assertEquals(0L, legacyDecoded?.forwardOriginUserId)
    }
}
