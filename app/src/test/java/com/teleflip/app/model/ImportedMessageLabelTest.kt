package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportedMessageLabelTest {
    @Test
    fun notImportedRendersNothing() {
        assertNull(ImportedMessageLabel.metaSuffix("", 0).resolveForTest())
        assertNull(ImportedMessageLabel.metaSuffix("   ", 0).resolveForTest())
        assertNull(ImportedMessageLabel.contentDescription("", 0).resolveForTest())
    }

    @Test
    fun senderAndDateRenderInMetaAndSpokenForm() {
        // 2020-01-02T00:00:00Z
        val date = 1577923200
        assertEquals(
            " · imported from Alice",
            ImportedMessageLabel.metaSuffix("Alice", date).resolveForTest(),
        )
        assertEquals(
            "imported message from Alice, originally sent 2020-01-02",
            ImportedMessageLabel.contentDescription("Alice", date).resolveForTest(),
        )
    }

    @Test
    fun dateOnlyAndNameOnlyRender() {
        assertEquals(
            " · imported",
            ImportedMessageLabel.metaSuffix("", 1577923200).resolveForTest(),
        )
        assertEquals(
            "imported message, originally sent 2020-01-02",
            ImportedMessageLabel.contentDescription("", 1577923200).resolveForTest(),
        )
        assertEquals(
            "imported message from Bob Smith",
            ImportedMessageLabel.contentDescription("Bob\n  Smith", 0).resolveForTest(),
        )
    }

    @Test
    fun longSenderNameIsCapped() {
        val suffix =
            ImportedMessageLabel.metaSuffix("x".repeat(100), 0).resolveForTest()
        assertTrue(suffix!!.length < 70)
        assertTrue(suffix.endsWith("…"))
    }
}
