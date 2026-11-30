package com.teleflip.app.mcp

/** Summary returned by the `summarize_text` tool (Phase 5e). */
data class SummaryResult(
    val summary: String,
    val isError: Boolean,
    val errorText: String?,
)
