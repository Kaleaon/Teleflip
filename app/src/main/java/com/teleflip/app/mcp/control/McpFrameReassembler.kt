package com.teleflip.app.mcp.control

import java.io.ByteArrayOutputStream

/**
 * Reassembles fragmented WebSocket data messages for the MCP
 * relay client (RFC 6455 section 5.4). The relay may split a
 * text message into a FIN=0 text frame plus continuation
 * frames; without reassembly the first fragment was handed to
 * the JSON parser as if complete and every continuation was
 * dropped, so the command silently never ran.
 *
 * Control frames (ping/pong/close) may legally interleave
 * between fragments and leave the pending message untouched.
 * Fragmented binary messages are buffered and discarded: the
 * relay protocol is text-only, but a binary message must not
 * corrupt the fragment state of a later text message. The
 * aggregate size is capped at [maxBytes]; a protocol violation
 * (continuation with nothing pending, a new data frame while
 * one is pending, or an over-cap message) throws
 * [IllegalStateException], which the relay loop already treats
 * as a lost connection and reconnects from.
 */
internal class McpFrameReassembler(
    private val maxBytes: Int,
) {
    private var pendingOpcode: Int = NO_PENDING
    private var pending: ByteArrayOutputStream? = null

    /**
     * Feed one frame. Returns the complete text payload when a
     * text message finishes (fragmented or not), otherwise null.
     */
    fun accept(
        fin: Boolean,
        opcode: Int,
        payload: ByteArray,
    ): ByteArray? =
        when (opcode) {
            OP_CONTINUATION -> acceptContinuation(fin, payload)
            OP_TEXT, OP_BINARY -> acceptData(fin, opcode, payload)
            else -> null
        }

    private fun acceptData(
        fin: Boolean,
        opcode: Int,
        payload: ByteArray,
    ): ByteArray? {
        check(pending == null) { "data frame while fragmented message pending" }
        if (payload.size > maxBytes) error("frame too large")
        if (fin) return payload.takeIf { opcode == OP_TEXT }
        pendingOpcode = opcode
        pending = ByteArrayOutputStream().apply { write(payload) }
        return null
    }

    private fun acceptContinuation(
        fin: Boolean,
        payload: ByteArray,
    ): ByteArray? {
        val buffer = pending ?: error("continuation frame with no pending message")
        if (buffer.size() + payload.size > maxBytes) error("frame too large")
        buffer.write(payload)
        if (!fin) return null
        val complete = buffer.toByteArray()
        val wasText = pendingOpcode == OP_TEXT
        pending = null
        pendingOpcode = NO_PENDING
        return complete.takeIf { wasText }
    }

    private companion object {
        const val NO_PENDING = -1
        const val OP_CONTINUATION = 0
        const val OP_TEXT = 1
        const val OP_BINARY = 2
    }
}
