package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpgradedGroupLabelTest {
    @Test
    fun upgradedShowsSuffixAndSpokenHint() {
        assertEquals(
            " · upgraded group",
            UpgradedGroupLabel.metaSuffix(true),
        )
        assertEquals(
            "upgraded group",
            UpgradedGroupLabel.contentDescription(true),
        )
    }

    @Test
    fun notUpgradedOrUnknownRendersNothing() {
        assertNull(UpgradedGroupLabel.metaSuffix(false))
        assertNull(UpgradedGroupLabel.contentDescription(false))
    }
}
