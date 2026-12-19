package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BasicGroupStateLabelTest {
    @Test
    fun inactiveAndUpgradedGroupsShowSuffixAndSpokenHint() {
        assertEquals(1, BasicGroupStateLabel.stateOf(false, 0L))
        assertEquals(2, BasicGroupStateLabel.stateOf(false, 42L))
        assertEquals(2, BasicGroupStateLabel.stateOf(true, 42L))
        assertEquals(
            " · inactive group",
            BasicGroupStateLabel.metaSuffix(1),
        )
        assertEquals(
            " · upgraded to supergroup",
            BasicGroupStateLabel.metaSuffix(2),
        )
        assertEquals(
            "inactive group",
            BasicGroupStateLabel.contentDescription(1),
        )
        assertEquals(
            "group upgraded to a supergroup",
            BasicGroupStateLabel.contentDescription(2),
        )
    }

    @Test
    fun activeGroupRendersNothing() {
        assertEquals(0, BasicGroupStateLabel.stateOf(true, 0L))
        assertNull(BasicGroupStateLabel.metaSuffix(0))
        assertNull(BasicGroupStateLabel.contentDescription(0))
        assertNull(BasicGroupStateLabel.metaSuffix(3))
        assertNull(BasicGroupStateLabel.contentDescription(-1))
    }
}
