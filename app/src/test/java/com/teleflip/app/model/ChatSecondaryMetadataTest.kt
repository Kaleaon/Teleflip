// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class ChatSecondaryMetadataTest {
    private fun baseChat(
        id: Long = 100L,
        title: String = "Alice",
        chatType: ChatType = ChatType.DIRECT,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Hello",
            time = "12:00",
            unreadCount = 0,
            chatType = chatType,
            avatarLetters = "A",
        )

    @Test
    fun defaultChatModel_hasNullSecondaryMetadata() {
        val chat = baseChat()
        assertNull(chat.secondaryMetadata)
        assertEquals("", chat.publicUsername)
        assertEquals(0, chat.memberCount)
        assertEquals(false, chat.isVerified)
        assertEquals(false, chat.isBot)
    }

    @Test
    fun withSecondaryMetadata_normalizesBackToNullWhenResetToDefaults() {
        val initial = baseChat()
        assertNull(initial.secondaryMetadata)

        // Transforming to default values preserves exact identity.
        val unchanged = initial.withSecondaryMetadata { it }
        assertSame(initial, unchanged)
        assertNull(unchanged.secondaryMetadata)

        // Setting a secondary field allocates secondaryMetadata.
        val verified = initial.withSecondaryMetadata { it.copy(isVerified = true, publicUsername = "alice") }
        assertNotNull(verified.secondaryMetadata)
        assertEquals(true, verified.isVerified)
        assertEquals("alice", verified.publicUsername)

        // No-op mutation on populated secondaryMetadata preserves exact identity.
        val stillVerified = verified.withSecondaryMetadata { it.copy(isVerified = true) }
        assertSame(verified, stillVerified)

        // Resetting all secondary fields back to defaults normalizes secondaryMetadata to null.
        val reset = verified.withSecondaryMetadata { it.copy(isVerified = false, publicUsername = "") }
        assertNull(reset.secondaryMetadata)
        assertEquals(initial, reset)
    }

    @Test
    fun orNullIfEmpty_returnsNullForEmptyAndSelfForNonEmpty() {
        assertNull(ChatSecondaryMetadata.EMPTY.orNullIfEmpty())
        assertNull(ChatSecondaryMetadata().orNullIfEmpty())
        val nonEmpty = ChatSecondaryMetadata(memberCount = 5)
        assertSame(nonEmpty, nonEmpty.orNullIfEmpty())
    }

    @Test
    fun criticalWarning_worksWithNullSecondaryMetadata() {
        val scamChat = baseChat().copy(verificationWarningState = 1)
        assertNull(scamChat.secondaryMetadata)
        assertTrue(ChatMetadataPolicy.criticalWarning(scamChat)?.suffix.resolveForTest()?.contains("Scam") == true)

        val paidChat = baseChat().copy(paidMessageStarCount = 10L)
        assertNull(paidChat.secondaryMetadata)
        assertTrue(ChatMetadataPolicy.criticalWarning(paidChat)?.suffix.resolveForTest()?.contains("10") == true)

        val deletedChat = baseChat().copy(isDeletedAccount = true)
        assertNull(deletedChat.secondaryMetadata)
        assertTrue(ChatMetadataPolicy.criticalWarning(deletedChat)?.suffix.resolveForTest()?.contains("Deleted") == true)

        val blockedChat = baseChat().copy(blockListState = 1)
        assertNull(blockedChat.secondaryMetadata)
        assertTrue(ChatMetadataPolicy.criticalWarning(blockedChat)?.suffix.resolveForTest()?.contains("Blocked") == true)
    }

    @Test
    fun activeMetadataLabels_matchesNullAndEmptySecondaryMetadata() {
        val nullMetaChat = baseChat(chatType = ChatType.GROUP)
        val emptyMetaChat = nullMetaChat.copy(secondaryMetadata = ChatSecondaryMetadata.EMPTY)
        assertEquals(
            ChatMetadataPolicy.activeMetadataLabels(nullMetaChat),
            ChatMetadataPolicy.activeMetadataLabels(emptyMetaChat),
        )

        val populated =
            nullMetaChat.withSecondaryMetadata {
                it.copy(
                    isVerified = true,
                    memberCount = 42,
                    hasProtectedContent = true,
                    publicUsername = "flip_group",
                )
            }
        val labels = ChatMetadataPolicy.activeMetadataLabels(populated).map { it.resolveForTest() }
        assertTrue(labels.any { it.contains("Verified", ignoreCase = true) })
        assertTrue(labels.any { it.contains("42") })
        assertTrue(labels.any { it.contains("Protected", ignoreCase = true) })
        assertTrue(labels.any { it.contains("flip_group") })
    }

    @Test
    fun chatModelShallowSizeOn32BitArt_dropsAtLeast45PercentFromBaseline() {
        // Pre-extraction baseline on 32-bit ART was 552 bytes (233 flat fields).
        val baselineBytes = 552
        val instanceFields =
            ChatModel::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
        var fieldBytes = 0
        for (field in instanceFields) {
            fieldBytes +=
                when (field.type) {
                    Long::class.javaPrimitiveType, Double::class.javaPrimitiveType -> 8
                    Int::class.javaPrimitiveType, Float::class.javaPrimitiveType -> 4
                    Short::class.javaPrimitiveType, Char::class.javaPrimitiveType -> 2
                    Boolean::class.javaPrimitiveType, Byte::class.javaPrimitiveType -> 1
                    else -> 4 // 32-bit ART object reference
                }
        }
        // 8-byte ART object header, rounded up to 8-byte alignment.
        val shallowBytes = ((8 + fieldBytes + 7) / 8) * 8
        val reductionPct = (baselineBytes - shallowBytes) * 100.0 / baselineBytes
        assertTrue(
            "Expected ChatModel 32-bit ART shallow size reduction >= 45%, got " +
                "$shallowBytes B vs $baselineBytes B (%.1f%% reduction)".format(reductionPct),
            reductionPct >= 45.0,
        )
    }
}
