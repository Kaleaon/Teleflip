package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JoinByRequestLabelTest {
    @Test
    fun joinByRequestShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 join by request",
            JoinByRequestLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "joining needs admin approval",
            JoinByRequestLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(JoinByRequestLabel.metaSuffix(false).resolveForTest())
        assertNull(JoinByRequestLabel.contentDescription(false).resolveForTest())
    }
}
