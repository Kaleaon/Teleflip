package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineMembersLabelTest {
    @Test
    fun oneOnlineIsSingular() {
        assertEquals(
            " \u00b7 1 online",
            OnlineMembersLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "1 member online",
            OnlineMembersLabel.contentDescription(1).resolveForTest(),
        )
    }

    @Test
    fun manyOnlineAreCounted() {
        assertEquals(
            " \u00b7 12 online",
            OnlineMembersLabel.metaSuffix(12).resolveForTest(),
        )
        assertEquals(
            "12 members online",
            OnlineMembersLabel.contentDescription(12).resolveForTest(),
        )
    }

    @Test
    fun noneReportedRendersNothing() {
        assertNull(OnlineMembersLabel.metaSuffix(0).resolveForTest())
        assertNull(OnlineMembersLabel.contentDescription(0).resolveForTest())
        assertNull(OnlineMembersLabel.metaSuffix(-1).resolveForTest())
        assertNull(OnlineMembersLabel.contentDescription(-1).resolveForTest())
    }
}
