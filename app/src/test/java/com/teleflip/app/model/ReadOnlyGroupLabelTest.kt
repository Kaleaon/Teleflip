package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadOnlyGroupLabelTest {
    @Test
    fun readOnlyAddsSuffixAndSpokenNote() {
        assertEquals(
            " \u00b7 read-only",
            ReadOnlyGroupLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "read-only group, cannot send messages",
            ReadOnlyGroupLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun writableRendersNothing() {
        assertNull(ReadOnlyGroupLabel.metaSuffix(false).resolveForTest())
        assertNull(ReadOnlyGroupLabel.contentDescription(false).resolveForTest())
    }
}
