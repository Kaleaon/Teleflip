package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingJoinRequestsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PendingJoinRequestsLabel.metaSuffix(0).resolveForTest())
        assertNull(PendingJoinRequestsLabel.contentDescription(0).resolveForTest())
        assertNull(PendingJoinRequestsLabel.metaSuffix(-1).resolveForTest())
        assertNull(PendingJoinRequestsLabel.contentDescription(-3).resolveForTest())
    }

    @Test
    fun oneRendersSingularSuffixAndSpokenForm() {
        assertEquals(
            " · 1 join request",
            PendingJoinRequestsLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "1 pending join request",
            PendingJoinRequestsLabel.contentDescription(1).resolveForTest(),
        )
    }

    @Test
    fun manyRendersPluralSuffixAndSpokenForm() {
        assertEquals(
            " · 7 join requests",
            PendingJoinRequestsLabel.metaSuffix(7).resolveForTest(),
        )
        assertEquals(
            "7 pending join requests",
            PendingJoinRequestsLabel.contentDescription(7).resolveForTest(),
        )
    }
}
