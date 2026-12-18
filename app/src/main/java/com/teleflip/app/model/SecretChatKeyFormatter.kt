package com.teleflip.app.model

/**
 * Pure Kotlin helper for formatting Telegram secret chat encryption key hashes
 * into readable grouped hex lines and deterministic identicon color grids.
 */
object SecretChatKeyFormatter {
    const val DEFAULT_GRID_SIZE = 12
    private const val BYTES_PER_GROUP = 2
    private const val GROUPS_PER_LINE = 4
    private const val BITS_PER_CELL = 2
    private const val HEX_CHARS = "0123456789ABCDEF"

    /**
     * Four-shade blue palette matching the approved Encryption Key verification
     * mockup (deep navy, Telegram blue, bright cyan, ice-white).
     */
    val IDENTICON_COLORS: IntArray =
        intArrayOf(
            0xFF001F28.toInt(),
            0xFF005E74.toInt(),
            0xFF69D9FF.toInt(),
            0xFFB8EAFF.toInt(),
        )

    /**
     * Converts [keyHash] into uppercase 4-hex-char groups arranged into lines
     * of up to 4 groups each (e.g. `A4F2 9C18 7E03 B651`) for small screens.
     */
    fun formatHexLines(keyHash: ByteArray): List<String> {
        if (keyHash.isEmpty()) return emptyList()
        val groups = ArrayList<String>((keyHash.size + BYTES_PER_GROUP - 1) / BYTES_PER_GROUP)
        var index = 0
        while (index < keyHash.size) {
            val end = minOf(index + BYTES_PER_GROUP, keyHash.size)
            val sb = StringBuilder((end - index) * 2)
            for (i in index until end) {
                val value = keyHash[i].toInt() and 0xFF
                sb.append(HEX_CHARS[value ushr 4])
                sb.append(HEX_CHARS[value and 0x0F])
            }
            groups.add(sb.toString())
            index = end
        }
        return groups.chunked(GROUPS_PER_LINE) { chunk -> chunk.joinToString(" ") }
    }

    /**
     * Returns [formatHexLines] joined with newlines, or an empty string for empty input.
     */
    fun formatHexFingerprint(keyHash: ByteArray): String = formatHexLines(keyHash).joinToString("\n")

    /**
     * Deterministically maps 2-bit slices of [keyHash] into a [gridSize] x [gridSize]
     * matrix of ARGB colors from [IDENTICON_COLORS]. Returns an empty array when
     * [keyHash] is empty or [gridSize] <= 0.
     */
    fun buildIdenticonGrid(
        keyHash: ByteArray,
        gridSize: Int = DEFAULT_GRID_SIZE,
    ): Array<IntArray> {
        if (keyHash.isEmpty() || gridSize <= 0) return emptyArray()
        val totalBits = keyHash.size * 8
        return Array(gridSize) { row ->
            IntArray(gridSize) { col ->
                val cellIndex = row * gridSize + col
                val bitOffset = (cellIndex * BITS_PER_CELL) % totalBits
                val colorIndex = extractTwoBits(keyHash, bitOffset, totalBits)
                IDENTICON_COLORS[colorIndex]
            }
        }
    }

    private fun extractTwoBits(
        bytes: ByteArray,
        bitOffset: Int,
        totalBits: Int,
    ): Int {
        val highBit = readBit(bytes, bitOffset % totalBits)
        val lowBit = readBit(bytes, (bitOffset + 1) % totalBits)
        return (highBit shl 1) or lowBit
    }

    private fun readBit(
        bytes: ByteArray,
        bitIndex: Int,
    ): Int {
        val byteIndex = bitIndex / 8
        val shift = 7 - (bitIndex % 8)
        return (bytes[byteIndex].toInt() ushr shift) and 1
    }
}
