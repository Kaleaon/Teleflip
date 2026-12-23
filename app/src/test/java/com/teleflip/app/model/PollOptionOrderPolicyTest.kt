package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PollOptionOrderPolicyTest {
    @Test
    fun emptyOrMissingOrderKeepsOriginalOrder() {
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, null),
        )
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf()),
        )
        assertEquals(
            emptyList<Int>(),
            PollOptionOrderPolicy.orderedIndices(0, intArrayOf()),
        )
    }

    @Test
    fun validOrderIsHonored() {
        assertEquals(
            listOf(2, 0, 1),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(2, 0, 1)),
        )
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(0, 1, 2)),
        )
    }

    @Test
    fun malformedOrderFallsBackToOriginalOrder() {
        // Wrong size.
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(2, 0)),
        )
        // Duplicate identifier.
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(2, 2, 1)),
        )
        // Out-of-range identifier.
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(2, 0, 3)),
        )
        assertEquals(
            listOf(0, 1, 2),
            PollOptionOrderPolicy.orderedIndices(3, intArrayOf(2, 0, -1)),
        )
    }

    @Test
    fun optionIdUsesOriginalIndexWhenKnown() {
        val shuffled = PollOption(text = "Tacos", originalIndex = 2)
        assertEquals(2, PollOptionOrderPolicy.optionId(shuffled, 0))
        val legacy = PollOption(text = "Pizza")
        assertEquals(1, PollOptionOrderPolicy.optionId(legacy, 1))
    }
}
