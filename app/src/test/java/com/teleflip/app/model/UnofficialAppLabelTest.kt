package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnofficialAppLabelTest {
    @Test
    fun unofficialAppShowsSuffixAndSpokenHint() {
        assertEquals(
            " · unofficial app",
            UnofficialAppLabel.metaSuffix(true),
        )
        assertEquals(
            "uses an unofficial app",
            UnofficialAppLabel.contentDescription(true),
        )
    }

    @Test
    fun officialAppRendersNothing() {
        assertNull(UnofficialAppLabel.metaSuffix(false))
        assertNull(UnofficialAppLabel.contentDescription(false))
    }
}
