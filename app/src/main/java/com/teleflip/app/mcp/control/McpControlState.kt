package com.teleflip.app.mcp.control

/**
 * Lightweight active-state flag for [McpControl] so startup and lifecycle
 * hooks can check whether MCP controls are active without initializing
 * [McpControl] or its lazily allocated caches and executors.
 */
internal object McpControlState {
    @Volatile
    var isActive: Boolean = false
}
