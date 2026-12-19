package com.teleflip.app.mcp.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpControlBlockTest {
    @Test
    fun blockCarriesInternetRelayAndToken() {
        val block = McpControlBlock.format("TeleFlip", "1.2.3", "roomABC1234567890", "tokenXYZ")
        val lines = block.lines()
        assertEquals("TeleFlip MCP connection", lines[0])
        assertTrue(lines.any { it == "Relay: wss://linkpoint-mcp-relay.kalaeon.workers.dev/relay/roomABC1234567890?role=client" })
        assertTrue(lines.any { it == "Token: tokenXYZ" })
        assertTrue(lines.any { it == "Auth: Authorization: Bearer tokenXYZ" })
        assertTrue(block.contains("no messages can be read or sent"))
    }

    @Test
    fun onlyNavigationActionsAllowed() {
        assertTrue(McpControlBlock.isAllowedAction("open_chats"))
        assertTrue(McpControlBlock.isAllowedAction("open_settings"))
        assertTrue(McpControlBlock.isAllowedAction("open_calls"))
        assertTrue(McpControlBlock.isAllowedAction("back"))
        assertFalse(McpControlBlock.isAllowedAction("send_message"))
        assertFalse(McpControlBlock.isAllowedAction("read_messages"))
        assertFalse(McpControlBlock.isAllowedAction(""))
    }

    @Test
    fun relayUrlRoles() {
        assertTrue(McpControlBlock.relayUrl("r", "app").endsWith("?role=app"))
        assertTrue(McpControlBlock.relayUrl("r", "client").endsWith("?role=client"))
    }
}
