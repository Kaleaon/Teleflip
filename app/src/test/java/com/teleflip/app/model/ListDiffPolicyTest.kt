package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ListDiffPolicyTest {
    @Test
    fun normalUpdatesDiff() {
        assertEquals(ListDiffPolicy.Strategy.DIFF, ListDiffPolicy.strategy(oldSize = 120, newSize = 121))
        assertEquals(ListDiffPolicy.Strategy.DIFF, ListDiffPolicy.strategy(oldSize = 1, newSize = 1))
    }

    @Test
    fun emptySideReplacesWholesale() {
        assertEquals(ListDiffPolicy.Strategy.FULL_REPLACE, ListDiffPolicy.strategy(oldSize = 0, newSize = 500))
        assertEquals(ListDiffPolicy.Strategy.FULL_REPLACE, ListDiffPolicy.strategy(oldSize = 500, newSize = 0))
        assertEquals(ListDiffPolicy.Strategy.FULL_REPLACE, ListDiffPolicy.strategy(oldSize = 0, newSize = 0))
    }

    @Test
    fun boundaryIsInclusive() {
        val half = ListDiffPolicy.MAX_DIFF_ITEMS / 2
        assertEquals(ListDiffPolicy.Strategy.DIFF, ListDiffPolicy.strategy(oldSize = half, newSize = half))
        assertEquals(
            ListDiffPolicy.Strategy.FULL_REPLACE,
            ListDiffPolicy.strategy(oldSize = half, newSize = half + 1),
        )
    }

    @Test
    fun deepListsNeverDiff() {
        // The crash shape: a ~12k-message conversation re-emitting,
        // and a deep-paged chat list landing another page.
        assertEquals(
            ListDiffPolicy.Strategy.FULL_REPLACE,
            ListDiffPolicy.strategy(oldSize = 12_000, newSize = 12_001),
        )
        assertEquals(
            ListDiffPolicy.Strategy.FULL_REPLACE,
            ListDiffPolicy.strategy(oldSize = 1_500, newSize = 1_600),
        )
    }
}
