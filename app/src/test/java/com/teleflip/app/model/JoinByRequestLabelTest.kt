package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JoinByRequestLabelTest {
    @Test
    fun joinByRequestShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 join by request",
            JoinByRequestLabel.metaSuffix(true),
        )
        assertEquals(
            "joining needs admin approval",
            JoinByRequestLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(JoinByRequestLabel.metaSuffix(false))
        assertNull(JoinByRequestLabel.contentDescription(false))
    }
}
