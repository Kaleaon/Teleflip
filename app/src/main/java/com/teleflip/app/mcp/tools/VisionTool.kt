package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.VisionImagePreparer
import com.teleflip.app.mcp.VisionOutcome
import java.io.File

/** Largest prepared image the client will upload (1024 px JPEG q85 is typically 50–250 KB). */
const val MAX_IMAGE_BYTES: Long = 1L * 1024L * 1024L

/** MIME type of a prepared image: the prepare step always re-encodes to JPEG. */
const val MIME_TYPE_JPEG = "image/jpeg"

/**
 * Send one local photo file to the `describe_image` tool (Phase 5c).
 *
 * Thin wrapper: the file guards + prepare step live here; the transport,
 * handshake and parsing live in [McpClient]. Never throws — a missing,
 * unreadable or oversized file comes back as a [McpFailure.ToolError]
 * carrying the plain-language line the caller shows. [prepare] is a seam
 * for tests: the default is the real downscale, tests inject a stub.
 */
suspend fun describeImageFile(
    client: McpClient,
    file: File,
    prepare: (File) -> ByteArray? = VisionImagePreparer::prepareImageBytes,
): VisionOutcome {
    if (!file.exists()) {
        return VisionOutcome.Failure(McpFailure.ToolError("Photo not found — it may still be downloading"))
    }
    return try {
        val prepared = prepare(file)
        if (prepared == null) {
            VisionOutcome.Failure(McpFailure.ToolError("Could not read this photo"))
        } else if (prepared.size > MAX_IMAGE_BYTES) {
            VisionOutcome.Failure(McpFailure.ToolError("Photo too large to send"))
        } else {
            client.describeImage(prepared, MIME_TYPE_JPEG)
        }
    } catch (ignored: OutOfMemoryError) {
        VisionOutcome.Failure(McpFailure.ToolError("Not enough memory to send this photo"))
    }
}
