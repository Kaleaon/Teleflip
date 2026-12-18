package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingJoinRequestsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PendingJoinRequestsLabel.metaSuffix(0))
        assertNull(PendingJoinRequestsLabel.contentDescription(0))
        assertNull(PendingJoinRequestsLabel.metaSuffix(-1))
        assertNull(PendingJoinRequestsLabel.contentDescription(-3))
    }

    @Test
    fun oneRendersSingularSuffixAndSpokenForm() {
        assertEquals(
            " · 1 join request",
            PendingJoinRequestsLabel.metaSuffix(1),
        )
        assertEquals(
            "1 pending join request",
            PendingJoinRequestsLabel.contentDescription(1),
        )
    }

    @Test
    fun manyRendersPluralSuffixAndSpokenForm() {
        assertEquals(
            " · 7 join requests",
            PendingJoinRequestsLabel.metaSuffix(7),
        )
        assertEquals(
            "7 pending join requests",
            PendingJoinRequestsLabel.contentDescription(7),
        )
    }
}
