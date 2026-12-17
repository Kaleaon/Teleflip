package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BotControlsGridTest {
    // A typical pop-up bot keyboard: rows of 2, 3, 1.
    private val rows = listOf(2, 3, 1)

    @Test
    fun spanCountUsesLcmAndTotalCountsPositiveRows() {
        assertEquals(6, BotControlsGrid.spanCount(rows))
        assertEquals(12, BotControlsGrid.spanCount(listOf(2, 4, 3)))
        assertEquals(6, BotControlsGrid.totalCount(rows))
        assertEquals(1, BotControlsGrid.spanCount(emptyList()))
        assertEquals(1, BotControlsGrid.spanCount(listOf(0, -1)))
        assertEquals(0, BotControlsGrid.totalCount(listOf(0, 0)))
        assertEquals(6, BotControlsGrid.spanCount(listOf(0, 2, 0, 3, 0)))
    }

    @Test
    fun spanSizeBalancesEachLogicalRowAndFiltersEmptyRows() {
        val expected = listOf(3, 3, 2, 2, 2, 6)
        assertEquals(expected, (0 until 6).map { BotControlsGrid.spanSize(rows, it) })

        val withEmptyRows = listOf(0, 2, 0, 3, 0, 1, 0)
        assertEquals(expected, (0 until 6).map { BotControlsGrid.spanSize(withEmptyRows, it) })

        // Out-of-range positions and empty grids fall back safely to 1.
        assertEquals(1, BotControlsGrid.spanSize(rows, -1))
        assertEquals(1, BotControlsGrid.spanSize(rows, 6))
        assertEquals(1, BotControlsGrid.spanSize(emptyList(), 0))
    }

    @Test
    fun spanCountFallsBackToWidestRowForLargeCoprimeRowsAndPreservesRowSums() {
        val coprimeRows = listOf(5, 7, 11)
        val spanCount = BotControlsGrid.spanCount(coprimeRows)
        assertEquals(11, spanCount)

        var offset = 0
        for (rowSize in coprimeRows) {
            val rowSpans = (offset until offset + rowSize).map { BotControlsGrid.spanSize(coprimeRows, it) }
            assertTrue(rowSpans.all { it in 1..spanCount })
            assertEquals(spanCount, rowSpans.sum())
            offset += rowSize
        }

        val largeCoprimeRows = listOf(7, 11, 13)
        assertEquals(13, BotControlsGrid.spanCount(largeCoprimeRows))
        assertEquals(Int.MAX_VALUE, BotControlsGrid.spanCount(listOf(Int.MAX_VALUE, Int.MAX_VALUE - 1)))
    }

    @Test
    fun leftRightWalkRowsAndWrapOntoNeighbours() {
        assertEquals(1, BotControlsGrid.move(rows, 0, BotControlsGrid.Direction.RIGHT))
        // End of row 1 wraps to the start of row 2.
        assertEquals(2, BotControlsGrid.move(rows, 1, BotControlsGrid.Direction.RIGHT))
        assertEquals(1, BotControlsGrid.move(rows, 2, BotControlsGrid.Direction.LEFT))
        // First and last controls stay put.
        assertEquals(0, BotControlsGrid.move(rows, 0, BotControlsGrid.Direction.LEFT))
        assertEquals(5, BotControlsGrid.move(rows, 5, BotControlsGrid.Direction.RIGHT))
    }

    @Test
    fun upDownKeepColumnClampedToRowLength() {
        // Row 2 col 3 (index 4) down to the single-button row.
        assertEquals(5, BotControlsGrid.move(rows, 4, BotControlsGrid.Direction.DOWN))
        // Single-button row up lands on row 2 col 1.
        assertEquals(2, BotControlsGrid.move(rows, 5, BotControlsGrid.Direction.UP))
        // Row 2 col 3 up clamps to row 1 col 2.
        assertEquals(1, BotControlsGrid.move(rows, 4, BotControlsGrid.Direction.UP))
        // Top and bottom rows stay put.
        assertEquals(0, BotControlsGrid.move(rows, 0, BotControlsGrid.Direction.UP))
        assertEquals(5, BotControlsGrid.move(rows, 5, BotControlsGrid.Direction.DOWN))
    }

    @Test
    fun emptyRowsAndStaleFocusAreSafe() {
        assertEquals(0, BotControlsGrid.move(emptyList(), 3, BotControlsGrid.Direction.RIGHT))
        // Empty rows are skipped: rows of 0, 2, 0 act as one row of 2.
        assertEquals(1, BotControlsGrid.move(listOf(0, 2, 0), 0, BotControlsGrid.Direction.RIGHT))
        // Out-of-range focus clamps before moving.
        assertEquals(5, BotControlsGrid.move(rows, 99, BotControlsGrid.Direction.RIGHT))
        assertEquals(0, BotControlsGrid.move(rows, -4, BotControlsGrid.Direction.LEFT))
    }
}
