package com.teleflip.app.mcp

import com.teleflip.app.mcp.tools.transcribeAudioFile
import com.teleflip.app.media.DeviceStt
import java.io.File

/**
 * Dictation into a text field (Phase 4a).
 *
 * One action: record a clip with the existing [com.teleflip.app.media.VoiceRecorder],
 * send it to the `transcribe_audio` tool, insert the transcript at the cursor.
 * The transcript is never auto-sent — the user reviews it and presses Send.
 *
 * The pure part ([planInsert]) is plain-JUnit tested. The [com.teleflip.app.MainActivity]
 * call site owns the [android.widget.EditText] / `KeypadInputEngine` pair and
 * passes it in by calling [planInsert] then `insertText` — the helper never
 * touches a View, so browser address/search dictation later is one call site,
 * not a second helper.
 */
object McpVoiceInputHelper {
    suspend fun transcribeClip(
        client: McpClient,
        file: File,
    ): TranscribeOutcome = transcribeAudioFile(client, file, "en")

    /**
     * On-device twin of [transcribeClip] (B10 slice 3): the clip is
     * raw PCM from [com.teleflip.app.media.PcmRecorder] and Vosk
     * transcribes it on the phone — same outcome shape, so the
     * insert/error handling below the call is shared. Blocking;
     * call off the main thread.
     */
    fun transcribeClipOffline(
        deviceStt: DeviceStt,
        file: File,
    ): TranscribeOutcome {
        if (!file.exists()) {
            return TranscribeOutcome.Failure(McpFailure.ToolError("Recording not found — record a clip first"))
        }
        if (file.length() == 0L) {
            return TranscribeOutcome.Failure(McpFailure.ToolError("Recording is empty"))
        }
        val transcript =
            deviceStt.transcribePcmFile(file)
                ?: return TranscribeOutcome.Failure(
                    McpFailure.ToolError("On-device dictation failed — the voice model may be damaged"),
                )
        return TranscribeOutcome.Success(SttResult(transcript, "en", isError = false, errorText = null))
    }

    /** Text to insert plus the cursor offset after insertion. */
    data class InsertPlan(
        val text: String,
        val cursorOffset: Int,
    )

    /**
     * Plan inserting [transcript] at the selection in [existing].
     *
     * The space rule: when the character immediately before the insertion
     * point exists and is not whitespace, and the transcript does not start
     * with whitespace, one space is prepended so "hello" + "world" becomes
     * "hello world", never "helloworld". A blank transcript is a no-op plan.
     * The cursor lands after the inserted text; a selection is replaced.
     */
    fun planInsert(
        existing: String,
        selectionStart: Int,
        selectionEnd: Int,
        transcript: String,
    ): InsertPlan {
        val anchor = insertionAnchor(existing, selectionStart, selectionEnd)
        if (transcript.isBlank()) return InsertPlan("", anchor)
        val needsSpace =
            anchor > 0 && !existing[anchor - 1].isWhitespace() && !transcript.first().isWhitespace()
        val text = if (needsSpace) " $transcript" else transcript
        return InsertPlan(text, anchor + text.length)
    }

    /** Insertion point: the selection minimum, or the end of the text when there is no selection. */
    private fun insertionAnchor(
        existing: String,
        selectionStart: Int,
        selectionEnd: Int,
    ): Int {
        if (selectionStart < 0 || selectionEnd < 0) return existing.length
        return minOf(selectionStart, selectionEnd).coerceIn(0, existing.length)
    }
}
