package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot's short
 * description (slice 441).
 * TdApi.UserFullInfo.botInfo
 * .shortDescription was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL, manager marker,
 * media previews, emoji-status capability,
 * menu button, affiliate program,
 * verification parameters, default
 * group/channel administrator rights and
 * edit links (slices 427-428, 433-440), so
 * what a bot says it does was invisible
 * before opening it. On a keypad phone
 * there is no bot profile page to glance
 * at, so the chat list/profile carries the
 * description as text. Positive-only --
 * unknown, not a bot, or a blank
 * description renders nothing. Display
 * only; rendering it never marks anything
 * read and never opens the bot.
 */
object BotShortDescriptionLabel {
    /** Stored description: trimmed, one line. */
    fun normalize(description: String?): String = description?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botShortDescription: String): UiText? = contentDescription(botShortDescription)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botShortDescription: String): UiText? =
        normalize(botShortDescription)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_bot_short_description_bot_description, it) }
}
