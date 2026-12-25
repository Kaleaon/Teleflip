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
            OP_CLOSE, OP_PING, OP_PONG -> null
            else -> error("unknown opcode: $opcode")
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
        const val OP_CLOSE = 8
        const val OP_PING = 9
        const val OP_PONG = 10
    }
}

/**
 * Validate one server-to-client frame header (RFC 6455 sections
 * 5.1, 5.2 and 5.5). No extensions were negotiated, so the RSV
 * bits must be clear; a server must never mask its frames;
 * control frames (close/ping/pong) must not be fragmented and
 * carry at most 125 payload bytes; reserved opcodes are a
 * protocol error. Before this check a fragmented or oversized
 * ping was answered with an equally invalid oversized pong,
 * masked server frames were silently unmasked, and unknown
 * opcodes were ignored -- each leaves the stream in a state
 * the relay can legitimately drop, with no local trace of why.
 * Throws [IllegalStateException], which the relay loop already
 * treats as a lost connection and reconnects from.
 */
internal fun validateMcpServerFrame(
    firstByte: Int,
    masked: Boolean,
    payloadLength: Long,
) {
    check(firstByte and 0x70 == 0) { "reserved bits set" }
    check(!masked) { "masked server frame" }
    check(payloadLength >= 0) { "negative frame length" }
    when (val opcode = firstByte and 0x0F) {
        0, 1, 2 -> Unit
        8, 9, 10 -> {
            check(firstByte and 0x80 != 0) { "fragmented control frame" }
            check(payloadLength <= 125) { "oversized control frame" }
        }
        else -> error("unknown opcode: $opcode")
    }
}
