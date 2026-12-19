package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedThemeLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · has shared theme",
            SharedThemeLabel.metaSuffix(true),
        )
        assertEquals(
            "has a shared theme",
            SharedThemeLabel.contentDescription(true),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(SharedThemeLabel.metaSuffix(false))
        assertNull(SharedThemeLabel.contentDescription(false))
    }
}
