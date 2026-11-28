package com.teleflip.app.mcp

/**
 * Pure decision: which engine reads a message aloud, given what is known
 * (Phase 5b). No Android imports, so this is covered by plain-JUnit tests.
 *
 * Fallback rule: a server failure only ever falls back to the device engine
 * in [TtsSource.AUTO], and only for transport/protocol failures — never for
 * a [McpFailure.ToolError], which is an input error the device engine
 * would hit identically. The caller passes `serverFailed = true` for
 * that second decision; the selector itself never sees a failure value.
 */
object TtsSourceSelector {
    enum class Choice { SERVER, DEVICE, NONE }

    /**
     * [serverConfigured] — `McpConfig.isConfigured(config)`.
     * [deviceAvailable] — `DeviceTts` readiness (not yet probed counts as
     * false; the caller re-asks after `ensureReady`).
     * [serverFailed] — a previous server attempt in this read returned a
     * transport/protocol failure.
     */
    fun choose(
        source: TtsSource,
        serverConfigured: Boolean,
        deviceAvailable: Boolean,
        serverFailed: Boolean = false,
    ): Choice =
        when (source) {
            TtsSource.SERVER -> if (serverConfigured) Choice.SERVER else Choice.NONE
            TtsSource.DEVICE -> if (deviceAvailable) Choice.DEVICE else Choice.NONE
            TtsSource.AUTO ->
                when {
                    serverFailed -> if (deviceAvailable) Choice.DEVICE else Choice.NONE
                    serverConfigured -> Choice.SERVER
                    deviceAvailable -> Choice.DEVICE
                    else -> Choice.NONE
                }
        }
}
