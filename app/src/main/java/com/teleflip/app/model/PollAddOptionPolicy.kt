package com.teleflip.app.model

/**
 * Whether an "add an option" row belongs on a poll, and
 * whether a typed option may be sent (slice 564).
 * TDLib's `AddPollOption` existed with no caller, and
 * `InputPollTypeRegular.allowAddingOptions` was hardcoded
 * false at creation, so no TeleFlip poll could ever gain
 * an option after posting. Slice 579: a received poll
 * does carry the flag -- MessagePoll.canAddOption --
 * and it was dropped, so the row was offered on every
 * open regular poll and most taps ended in a server
 * refusal. Now the row is offered only when TDLib says
 * this user may add an option; quizzes and closed
 * polls never offer it, and the server's answer is
 * still reported truthfully by the caller.
 */
object PollAddOptionPolicy {
    fun canOffer(
        isQuiz: Boolean,
        isClosed: Boolean,
        canAddOption: Boolean,
    ): Boolean = !isQuiz && !isClosed && canAddOption

    /** Trimmed option text, as it should be sent. */
    fun normalized(text: String): String = text.trim()

    /**
     * Why [text] must not be sent, or null when it may be.
     * Blank and already-present (case-insensitive) options
     * are refused locally so no doomed request is sent.
     */
    fun errorFor(
        text: String,
        existingTexts: List<String>,
    ): String? {
        val clean = normalized(text)
        return when {
            clean.isEmpty() -> "Option cannot be empty"
            existingTexts.any { it.trim().equals(clean, ignoreCase = true) } ->
                "That option is already on the poll"
            else -> null
        }
    }
}
