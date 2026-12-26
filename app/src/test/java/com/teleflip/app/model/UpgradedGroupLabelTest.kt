package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpgradedGroupLabelTest {
    @Test
    fun upgradedShowsSuffixAndSpokenHint() {
        assertEquals(
            " · upgraded group",
            UpgradedGroupLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "upgraded group",
            UpgradedGroupLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun notUpgradedOrUnknownRendersNothing() {
        assertNull(UpgradedGroupLabel.metaSuffix(false).resolveForTest())
        assertNull(UpgradedGroupLabel.contentDescription(false).resolveForTest())
    }
}
