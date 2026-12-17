package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportedMessageLabelTest {
    @Test
    fun notImportedRendersNothing() {
        assertNull(ImportedMessageLabel.metaSuffix("", 0))
        assertNull(ImportedMessageLabel.metaSuffix("   ", 0))
        assertNull(ImportedMessageLabel.contentDescription("", 0))
    }

    @Test
    fun senderAndDateRenderInMetaAndSpokenForm() {
        // 2020-01-02T00:00:00Z
        val date = 1577923200
        assertEquals(
            " · imported from Alice",
            ImportedMessageLabel.metaSuffix("Alice", date),
        )
        assertEquals(
            "imported message from Alice, originally sent 2020-01-02",
            ImportedMessageLabel.contentDescription("Alice", date),
        )
    }

    @Test
    fun dateOnlyAndNameOnlyRender() {
        assertEquals(
            " · imported",
            ImportedMessageLabel.metaSuffix("", 1577923200),
        )
        assertEquals(
            "imported message, originally sent 2020-01-02",
            ImportedMessageLabel.contentDescription("", 1577923200),
        )
        assertEquals(
            "imported message from Bob Smith",
            ImportedMessageLabel.contentDescription("Bob\n  Smith", 0),
        )
    }

    @Test
    fun longSenderNameIsCapped() {
        val suffix =
            ImportedMessageLabel.metaSuffix("x".repeat(100), 0)
        assertTrue(suffix!!.length < 70)
        assertTrue(suffix.endsWith("…"))
    }
}
