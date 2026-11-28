package com.teleflip.app.mcp

/** Description returned by the `describe_image` tool (Phase 5c). */
data class VisionResult(
    val description: String,
    val isError: Boolean,
    val errorText: String?,
)
