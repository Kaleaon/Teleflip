package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoostLevelLabelTest {
    @Test
    fun boostedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 boost level 3",
            BoostLevelLabel.metaSuffix(3),
        )
        assertEquals(
            "boost level 3",
            BoostLevelLabel.contentDescription(3),
        )
    }

    @Test
    fun unboostedChatRendersNothing() {
        assertNull(BoostLevelLabel.metaSuffix(0))
        assertNull(BoostLevelLabel.contentDescription(0))
        assertNull(BoostLevelLabel.metaSuffix(-1))
        assertNull(BoostLevelLabel.contentDescription(-1))
    }
}
