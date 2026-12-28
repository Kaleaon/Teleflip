package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot's privacy-policy
 * URL (slice 427).
 * TdApi.UserFullInfo.botInfo
 * .privacyPolicyUrl was dropped
 * everywhere: BotInfo was never read, so
 * a bot's stated privacy policy was
 * invisible before it is opened. On a
 * keypad phone there is no bot profile
 * page to glance at, so the chat
 * list/profile carries the URL as text.
 * Positive-only -- unknown, not a bot, or
 * a blank URL renders nothing. Display
 * only; rendering it never marks anything
 * read, never opens the bot, and never
 * fetches the URL.
 */
object BotPrivacyPolicyLabel {
    /** Stored URL: trimmed, one line. */
    fun normalize(url: String?): String = url?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botPrivacyPolicyUrl: String): UiText? = contentDescription(botPrivacyPolicyUrl)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botPrivacyPolicyUrl: String): UiText? =
        normalize(botPrivacyPolicyUrl)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_bot_privacy_policy_privacy_policy, it) }
}
