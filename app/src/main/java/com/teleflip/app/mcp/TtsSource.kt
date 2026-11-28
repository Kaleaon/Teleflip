package com.teleflip.app.mcp

/** Read-aloud voice source (Phase 5b). Stored as its name in [com.teleflip.app.storage.McpStorage]. */
enum class TtsSource {
    /** Server when configured, device engine as fallback. */
    AUTO,

    /** Speech server only, never the device engine. */
    SERVER,

    /** On-device engine only, never the server. */
    DEVICE,
}
