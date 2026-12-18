package com.teleflip.app.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretChatKeyFormatterTest {
    @Test
    fun formatHexLinesHandlesEmptyInput() {
        assertTrue(SecretChatKeyFormatter.formatHexLines(ByteArray(0)).isEmpty())
        assertEquals("", SecretChatKeyFormatter.formatHexFingerprint(ByteArray(0)))
    }

    @Test
    fun formatHexLinesFormats16ByteKeyIntoTwoRowsOfFourGroups() {
        val key16 = ByteArray(16) { idx -> (idx + 1).toByte() }
        val lines = SecretChatKeyFormatter.formatHexLines(key16)
        assertEquals(
            listOf(
                "0102 0304 0506 0708",
                "090A 0B0C 0D0E 0F10",
            ),
            lines,
        )
        assertEquals("0102 0304 0506 0708\n090A 0B0C 0D0E 0F10", SecretChatKeyFormatter.formatHexFingerprint(key16))
    }

    @Test
    fun formatHexLinesFormats20ByteKeyIntoThreeRows() {
        val key20 = ByteArray(20) { idx -> (0xA0 + idx).toByte() }
        val lines = SecretChatKeyFormatter.formatHexLines(key20)
        assertEquals(3, lines.size)
        assertEquals("A0A1 A2A3 A4A5 A6A7", lines[0])
        assertEquals("A8A9 AAAB ACAD AEAF", lines[1])
        assertEquals("B0B1 B2B3", lines[2])
    }

    @Test
    fun formatHexLinesFormats36ByteKeyIntoFiveRows() {
        val key36 = ByteArray(36) { idx -> (idx * 7).toByte() }
        val lines = SecretChatKeyFormatter.formatHexLines(key36)
        assertEquals(5, lines.size)
        assertEquals(4, lines[0].split(" ").size)
        assertEquals(4, lines[1].split(" ").size)
        assertEquals(4, lines[2].split(" ").size)
        assertEquals(4, lines[3].split(" ").size)
        assertEquals(2, lines[4].split(" ").size)
        assertTrue(lines.all { line -> line.all { ch -> ch == ' ' || ch in '0'..'9' || ch in 'A'..'F' } })
    }

    @Test
    fun buildIdenticonGridHandlesEmptyAndInvalidGridSize() {
        assertEquals(0, SecretChatKeyFormatter.buildIdenticonGrid(ByteArray(0)).size)
        assertEquals(0, SecretChatKeyFormatter.buildIdenticonGrid(ByteArray(16) { 1 }, gridSize = 0).size)
    }

    @Test
    fun buildIdenticonGridIsDeterministicFor16Byte20ByteAnd36ByteKeys() {
        val palette = SecretChatKeyFormatter.IDENTICON_COLORS.toSet()
        val key16 = ByteArray(16) { idx -> (idx * 13 + 5).toByte() }
        val key20 = ByteArray(20) { idx -> (idx * 17 + 3).toByte() }
        val key36 = ByteArray(36) { idx -> (idx * 29 + 11).toByte() }

        val grid8 = SecretChatKeyFormatter.buildIdenticonGrid(key16, gridSize = 8)
        assertEquals(8, grid8.size)
        assertTrue(grid8.all { row -> row.size == 8 && row.all { color -> color in palette } })

        val grid12From20 = SecretChatKeyFormatter.buildIdenticonGrid(key20)
        assertEquals(12, grid12From20.size)
        assertTrue(grid12From20.all { row -> row.size == 12 && row.all { color -> color in palette } })

        val grid12A = SecretChatKeyFormatter.buildIdenticonGrid(key36)
        val grid12B = SecretChatKeyFormatter.buildIdenticonGrid(key36.copyOf())
        assertEquals(12, grid12A.size)
        for (row in grid12A.indices) {
            assertArrayEquals(grid12A[row], grid12B[row])
        }

        val flippedKey = key36.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val gridFlipped = SecretChatKeyFormatter.buildIdenticonGrid(flippedKey)
        assertFalse(grid12A[0].contentEquals(gridFlipped[0]))
    }
}
