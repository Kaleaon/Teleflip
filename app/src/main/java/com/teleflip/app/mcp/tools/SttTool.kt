package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.TranscribeOutcome
import java.io.File

/** Largest clip the client will upload (32 kbps ≈ 4 KB/s, so ~20 minutes). */
const val MAX_AUDIO_BYTES: Long = 5L * 1024L * 1024L

/** MIME type of `VoiceRecorder` output (MPEG-4 container, AAC audio). */
const val MIME_TYPE_M4A = "audio/mp4"

/** True when [file] is past the upload guard. The dialog pre-checks this. */
fun isTooLarge(file: File): Boolean = file.length() > MAX_AUDIO_BYTES

/**
 * Send one recorded file to the `transcribe_audio` tool.
 *
 * Thin wrapper: the size guard lives here; the streaming file read,
 * transport, handshake and result parsing live in [McpClient]. Never throws —
 * a missing, unreadable, oversized, or out-of-memory failure comes back as
 * a [McpFailure.ToolError] carrying the plain-language line the dialog shows.
 */
suspend fun transcribeAudioFile(
    client: McpClient,
    file: File,
    language: String? = "en",
): TranscribeOutcome {
    if (!file.exists()) {
        return TranscribeOutcome.Failure(McpFailure.ToolError("Recording not found — record a clip first"))
    }
    if (isTooLarge(file)) {
        return TranscribeOutcome.Failure(McpFailure.ToolError("Recording too long to send"))
    }
    return try {
        client.transcribeAudioFile(file, MIME_TYPE_M4A, language)
    } catch (ignored: OutOfMemoryError) {
        TranscribeOutcome.Failure(McpFailure.ToolError("Not enough memory to send the recording"))
    }
}
