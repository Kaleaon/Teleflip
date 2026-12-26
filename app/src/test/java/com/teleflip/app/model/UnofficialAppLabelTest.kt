package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnofficialAppLabelTest {
    @Test
    fun unofficialAppShowsSuffixAndSpokenHint() {
        assertEquals(
            " · unofficial app",
            UnofficialAppLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "uses an unofficial app",
            UnofficialAppLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun officialAppRendersNothing() {
        assertNull(UnofficialAppLabel.metaSuffix(false).resolveForTest())
        assertNull(UnofficialAppLabel.contentDescription(false).resolveForTest())
    }
}
