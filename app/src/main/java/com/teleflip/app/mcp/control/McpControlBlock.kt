package com.teleflip.app.mcp.control

/**
 * Copy-paste MCP connection block (Joe, Dec 18 2026): one block Joe
 * copies with a center-button press and pastes to whichever agent
 * should reach TeleFlip. Shared shape across FlipPipe / TeleFlip /
 * Linkpoint: app line, internet relay address, token, protocol.
 *
 * The relay address is internet-reachable from anywhere (the app
 * dials out to the relay; no PC, no home Wi-Fi, no port forwarding).
 * Room and token are minted fresh on every enable, so toggling the
 * setting off revokes the block Joe pasted.
 */
object McpControlBlock {
    const val RELAY_HOST = "linkpoint-mcp-relay.kalaeon.workers.dev"

    /** In-app navigation actions an agent may ask for. Nothing else. */
    val ACTIONS = listOf("open_chats", "open_settings", "open_calls", "back")

    fun isAllowedAction(action: String): Boolean = action in ACTIONS

    fun relayUrl(
        room: String,
        role: String,
    ): String = "wss://$RELAY_HOST/relay/$room?role=$role"

    fun format(
        appName: String,
        versionName: String,
        room: String,
        token: String,
    ): String =
        listOf(
            "$appName MCP connection",
            "App: $appName $versionName (Android)",
            "Relay: ${relayUrl(room, "client")}",
            "Token: $token",
            "Auth: Authorization: Bearer $token",
            "Protocol: JSON-RPC 2.0 over WebSocket - methods: initialize, status, events, " +
                "command {\"action\":\"${ACTIONS.joinToString("|")}\"}, tools/list, tools/call. " +
                "Status and in-app navigation only; no messages can be read or sent.",
        ).joinToString("\n")
}
