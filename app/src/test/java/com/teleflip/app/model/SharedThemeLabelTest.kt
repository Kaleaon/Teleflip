package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedThemeLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · has shared theme",
            SharedThemeLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has a shared theme",
            SharedThemeLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(SharedThemeLabel.metaSuffix(false).resolveForTest())
        assertNull(SharedThemeLabel.contentDescription(false).resolveForTest())
    }
}
