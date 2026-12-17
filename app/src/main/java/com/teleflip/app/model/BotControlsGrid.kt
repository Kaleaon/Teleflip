package com.teleflip.app.model

/**
 * Bot controls grid (Joe, Dec 15 2026): a pop-up bot keyboard
 * (inline keyboard or reply keyboard) keeps the rows the bot
 * sent instead of flattening into one long list, and the D-pad
 * walks it like a grid — Left/Right move along a row and wrap
 * onto the neighbouring row, Up/Down move to the same column
 * in the row above/below (clamped to that row's length).
 * Pure focus maths over row sizes; the dialog owns the views.
 */
object BotControlsGrid {
    enum class Direction { LEFT, RIGHT, UP, DOWN }

    private const val MAX_LCM_SPAN_COUNT = 60

    /** Empty rows carry no controls and never take focus. */
    fun normalizedRowSizes(rowSizes: List<Int>): List<Int> = rowSizes.filter { it > 0 }

    /**
     * Grid columns: LCM of distinct normalized row sizes so every logical row can
     * divide evenly across the full width, falling back to the widest row if the
     * LCM would exceed the safe cap or overflow [Int]. Always at least one.
     */
    fun spanCount(rowSizes: List<Int>): Int {
        val rows = normalizedRowSizes(rowSizes)
        if (rows.isEmpty()) return 1
        val widest = rows.max()
        val cap = maxOf(MAX_LCM_SPAN_COUNT, widest)
        var lcm = 1
        for (size in rows.distinct()) {
            val step = lcm / gcd(lcm, size)
            if (step > cap / size) return widest
            lcm = step * size
        }
        return lcm
    }

    /**
     * Span size for the flat item at [position] so every logical row sums to
     * [spanCount]. Gives equal widths when [spanCount] is divisible by the row
     * size, and distributes any remainder across the row under the fallback cap.
     */
    fun spanSize(
        rowSizes: List<Int>,
        position: Int,
    ): Int {
        val rows = normalizedRowSizes(rowSizes)
        if (rows.isEmpty() || position < 0) return 1
        var rowStart = 0
        for (rowSize in rows) {
            if (position < rowStart + rowSize) {
                val totalSpan = spanCount(rows)
                val column = position - rowStart
                val base = totalSpan / rowSize
                val remainder = totalSpan % rowSize
                return base + if (column < remainder) 1 else 0
            }
            rowStart += rowSize
        }
        return 1
    }

    fun totalCount(rowSizes: List<Int>): Int = normalizedRowSizes(rowSizes).sum()

    private fun gcd(
        a: Int,
        b: Int,
    ): Int {
        var x = a
        var y = b
        while (y != 0) {
            val rem = x % y
            x = y
            y = rem
        }
        return x
    }

    /**
     * Flat index focus lands on after one D-pad step from
     * [focus]. Stays put at the first/last control and on the
     * top/bottom row; an out-of-range [focus] clamps first.
     */
    fun move(
        rowSizes: List<Int>,
        focus: Int,
        direction: Direction,
    ): Int {
        val rows = normalizedRowSizes(rowSizes)
        if (rows.isEmpty()) return 0
        val current = focus.coerceIn(0, rows.sum() - 1)
        var row = 0
        var rowStart = 0
        while (current >= rowStart + rows[row]) {
            rowStart += rows[row]
            row++
        }
        val column = current - rowStart
        return when (direction) {
            Direction.LEFT -> if (current > 0) current - 1 else current
            Direction.RIGHT -> if (current < rows.sum() - 1) current + 1 else current
            Direction.UP ->
                if (row == 0) {
                    current
                } else {
                    rowStart - rows[row - 1] + minOf(column, rows[row - 1] - 1)
                }
            Direction.DOWN ->
                if (row == rows.lastIndex) {
                    current
                } else {
                    rowStart + rows[row] + minOf(column, rows[row + 1] - 1)
                }
        }
    }
}
