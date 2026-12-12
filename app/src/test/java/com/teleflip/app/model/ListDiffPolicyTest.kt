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
    fun rangePlanTrimsCommonPrefixAndSuffix() {
        val old = (1..12_000).toList()
        // One appended row in a deep conversation: insert at the end,
        // not a wholesale replace.
        assertEquals(
            ListDiffPolicy.RangePlan(prefix = 12_000, oldMiddle = 0, newMiddle = 1),
            ListDiffPolicy.rangePlan(old, old + 12_001) { a, b -> a == b },
        )
        // One edited row in the middle.
        val edited = old.toMutableList().also { it[5_000] = -1 }
        assertEquals(
            ListDiffPolicy.RangePlan(prefix = 5_000, oldMiddle = 1, newMiddle = 1),
            ListDiffPolicy.rangePlan(old, edited) { a, b -> a == b },
        )
        // Prepended page.
        assertEquals(
            ListDiffPolicy.RangePlan(prefix = 0, oldMiddle = 0, newMiddle = 30),
            ListDiffPolicy.rangePlan(old, (-30..-1).toList() + old) { a, b -> a == b },
        )
        // Identical lists plan no work.
        assertEquals(
            ListDiffPolicy.RangePlan(prefix = 12_000, oldMiddle = 0, newMiddle = 0),
            ListDiffPolicy.rangePlan(old, old) { a, b -> a == b },
        )
    }

    @Test
    fun rangePlanRefusesWholesaleChange() {
        val old = (1..5_000).toList()
        val new = (10_001..15_000).toList()
        assertEquals(null, ListDiffPolicy.rangePlan(old, new) { a, b -> a == b })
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
