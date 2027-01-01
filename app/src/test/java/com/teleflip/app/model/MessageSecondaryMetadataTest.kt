// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class MessageSecondaryMetadataTest {
    private fun baseMessage(
        id: Long = 100L,
        chatId: Long = 10L,
        text: String = "Hello",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "12:00",
            isOutbound = false,
        )

    @Test
    fun defaultMessageModel_hasNullSecondaryMetadataAndPreservesNonZeroDefaults() {
        val msg = baseMessage()
        assertNull(msg.secondaryMetadata)
        assertTrue(msg.pollIsAnonymous)
        assertEquals(-1, msg.pollCorrectOptionIndex)
        assertTrue(msg.canBeSaved)
        assertEquals("", msg.pollQuestion)
        assertTrue(msg.pollOptions.isEmpty())
        assertEquals(0.0, msg.latitude, 0.0)
        assertEquals(0.0, msg.longitude, 0.0)
        assertTrue(msg.checklistTasks.isEmpty())
        assertTrue(msg.paidReactors.isEmpty())
        assertFalse(msg.isEphemeral)
    }

    @Test
    fun withSecondaryMetadata_normalizesBackToNullWhenResetToDefaults() {
        val initial = baseMessage()
        assertNull(initial.secondaryMetadata)

        // No-op transform preserves exact identity and stays null.
        val unchanged = initial.withSecondaryMetadata { it }
        assertSame(initial, unchanged)
        assertNull(unchanged.secondaryMetadata)

        // Setting rare fields allocates secondaryMetadata.
        val populated =
            initial.withSecondaryMetadata {
                it.copy(
                    pollQuestion = "Best snack?",
                    pollIsAnonymous = false,
                    pollCorrectOptionIndex = 1,
                    canBeSaved = false,
                )
            }
        assertNotNull(populated.secondaryMetadata)
        assertEquals("Best snack?", populated.pollQuestion)
        assertFalse(populated.pollIsAnonymous)
        assertEquals(1, populated.pollCorrectOptionIndex)
        assertFalse(populated.canBeSaved)

        // No-op mutation on populated secondaryMetadata preserves exact identity.
        val stillPopulated = populated.withSecondaryMetadata { it.copy(pollQuestion = "Best snack?") }
        assertSame(populated, stillPopulated)

        // Resetting back to defaults (including non-zero defaults) normalizes back to null.
        val reset =
            populated.withSecondaryMetadata {
                it.copy(
                    pollQuestion = "",
                    pollIsAnonymous = true,
                    pollCorrectOptionIndex = -1,
                    canBeSaved = true,
                )
            }
        assertNull(reset.secondaryMetadata)
        assertEquals(initial, reset)
    }

    @Test
    fun orNullIfEmpty_andWithoutLiveOnlyFields_normalizeCorrectly() {
        assertNull(MessageSecondaryMetadata.EMPTY.orNullIfEmpty())
        assertNull(MessageSecondaryMetadata().orNullIfEmpty())
        assertNull(
            MessageSecondaryMetadata(
                pollIsAnonymous = true,
                pollCorrectOptionIndex = -1,
                canBeSaved = true,
            ).orNullIfEmpty(),
        )

        val persisted = MessageSecondaryMetadata(latitude = 37.7749, longitude = -122.4194)
        assertSame(persisted, persisted.orNullIfEmpty())
        assertEquals(persisted, persisted.withoutLiveOnlyFields())

        val liveOnly =
            MessageSecondaryMetadata(
                canBeSaved = false,
                isEphemeral = true,
                viaBotUsername = "gif",
                checklistTitle = "Groceries",
                invoiceTitle = "Pack",
                venueTitle = "Cafe",
                containsUnreadMention = true,
            )
        assertNotNull(liveOnly.orNullIfEmpty())
        assertNull(liveOnly.withoutLiveOnlyFields())

        val mixed =
            liveOnly.copy(
                pollQuestion = "Lunch?",
                liveHeadingDegrees = 90,
            )
        val stripped = mixed.withoutLiveOnlyFields()
        assertNotNull(stripped)
        assertEquals("Lunch?", stripped!!.pollQuestion)
        assertEquals(90, stripped.liveHeadingDegrees)
        assertTrue(stripped.canBeSaved)
        assertFalse(stripped.isEphemeral)
        assertEquals("", stripped.viaBotUsername)
        assertEquals("", stripped.checklistTitle)
        assertEquals("", stripped.invoiceTitle)
        assertEquals("", stripped.venueTitle)
        assertFalse(stripped.containsUnreadMention)
    }

    @Test
    fun messageModelShallowSizeOn32BitArt_dropsAtLeast50PercentFromBaseline() {
        // Pre-extraction baseline on 32-bit ART had 130 flat fields (~512 bytes).
        val baselineBytes = 512
        val instanceFields =
            MessageModel::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }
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
            "Expected MessageModel 32-bit ART shallow size reduction >= 50%, got " +
                "$shallowBytes B vs $baselineBytes B (%.1f%% reduction)".format(reductionPct),
            reductionPct >= 50.0,
        )
    }
}
