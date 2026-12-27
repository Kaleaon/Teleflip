package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoostLevelLabelTest {
    @Test
    fun boostedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 boost level 3",
            BoostLevelLabel.metaSuffix(3).resolveForTest(),
        )
        assertEquals(
            "boost level 3",
            BoostLevelLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun unboostedChatRendersNothing() {
        assertNull(BoostLevelLabel.metaSuffix(0).resolveForTest())
        assertNull(BoostLevelLabel.contentDescription(0).resolveForTest())
        assertNull(BoostLevelLabel.metaSuffix(-1).resolveForTest())
        assertNull(BoostLevelLabel.contentDescription(-1).resolveForTest())
    }
}
