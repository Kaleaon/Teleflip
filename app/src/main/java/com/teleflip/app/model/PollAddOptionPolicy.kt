package com.teleflip.app.model

/**
 * Whether an "add an option" row belongs on a poll, and
 * whether a typed option may be sent (slice 564).
 * TDLib's `AddPollOption` existed with no caller, and
 * `InputPollTypeRegular.allowAddingOptions` was hardcoded
 * false at creation, so no TeleFlip poll could ever gain
 * an option after posting. A received poll carries no
 * allow-adding flag in this TDLib version, so the row is
 * offered on every open regular poll and the server's
 * answer is reported truthfully by the caller; quizzes
 * and closed polls never offer it.
 */
object PollAddOptionPolicy {
    fun canOffer(
        isQuiz: Boolean,
        isClosed: Boolean,
    ): Boolean = !isQuiz && !isClosed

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
