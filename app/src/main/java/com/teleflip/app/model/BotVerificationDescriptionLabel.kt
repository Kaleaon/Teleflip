package com.teleflip.app.model

/**
 * Display label for a bot verification's
 * custom description (slice 494).
 * TdApi.BotVerification.customDescription
 * was dropped everywhere: the FullInfo
 * folds only kept that a bot verified the
 * chat (slice 382), never what the
 * verification says, so a chat verified
 * as an official channel and one verified
 * as a fan community looked identical and
 * a flip-phone user had no way to read
 * the distinction before trusting it.
 * Positive-only -- unknown, not
 * bot-verified, or a blank description
 * renders nothing. Display only;
 * rendering it never marks anything read,
 * never opens the chat, and never
 * contacts the verifying bot.
 */
object BotVerificationDescriptionLabel {
    /** Stored description: trimmed, one line. */
    fun normalize(description: String?): String = description?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botVerificationDescription: String): String? = contentDescription(botVerificationDescription)?.let { " \u00b7 $it" }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botVerificationDescription: String): String? =
        normalize(botVerificationDescription)
            .takeIf { it.isNotEmpty() }
            ?.let { "verification description: $it" }
}
