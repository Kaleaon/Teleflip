package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BotControlsGridTest {
    // A typical pop-up bot keyboard: rows of 2, 3, 1.
    private val rows = listOf(2, 3, 1)

    @Test
    fun spanAndTotalFollowWidestRow() {
        assertEquals(3, BotControlsGrid.spanCount(rows))
        assertEquals(6, BotControlsGrid.totalCount(rows))
        assertEquals(1, BotControlsGrid.spanCount(emptyList()))
        assertEquals(0, BotControlsGrid.totalCount(listOf(0, 0)))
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
