package com.teleflip.app.mcp.control

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class McpFrameReassemblerTest {
    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    @Test
    fun unfragmentedTextPassesThrough() {
        val reassembler = McpFrameReassembler(MAX)
        assertArrayEquals(bytes("hello"), reassembler.accept(fin = true, opcode = TEXT, payload = bytes("hello")))
    }

    @Test
    fun fragmentedTextReassemblesInOrder() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("{\"type\":")))
        assertNull(reassembler.accept(fin = false, opcode = CONTINUATION, payload = bytes("\"status\"")))
        assertArrayEquals(
            bytes("{\"type\":\"status\"}"),
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("}")),
        )
    }

    @Test
    fun interleavedPingLeavesPendingMessageUntouched() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab")))
        assertNull(reassembler.accept(fin = true, opcode = PING, payload = bytes("x")))
        assertArrayEquals(bytes("abcd"), reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("cd")))
    }

    @Test
    fun fragmentedBinaryIsDiscardedAndNextTextIsClean() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = BINARY, payload = bytes("zz")))
        assertNull(reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("zz")))
        assertArrayEquals(bytes("ok"), reassembler.accept(fin = true, opcode = TEXT, payload = bytes("ok")))
    }

    @Test
    fun continuationWithNothingPendingThrows() {
        val reassembler = McpFrameReassembler(MAX)
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("orphan"))
        }
    }

    @Test
    fun newDataFrameWhileFragmentPendingThrows() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab")))
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = TEXT, payload = bytes("cd"))
        }
    }

    @Test
    fun aggregateOverCapThrows() {
        val reassembler = McpFrameReassembler(maxBytes = 4)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("abc")))
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("de"))
        }
    }

    @Test
    fun singleFrameOverCapThrows() {
        val reassembler = McpFrameReassembler(maxBytes = 4)
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = TEXT, payload = bytes("abcde"))
        }
    }

    private companion object {
        const val MAX = 256 * 1024
        const val CONTINUATION = 0
        const val TEXT = 1
        const val BINARY = 2
        const val PING = 9
    }
}
