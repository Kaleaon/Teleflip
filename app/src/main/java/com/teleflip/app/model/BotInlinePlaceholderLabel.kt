package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot's inline-query
 * placeholder (slice 426).
 * TdApi.UserTypeBot.inlineQueryPlaceholder
 * was dropped everywhere: only the other
 * bot markers (slices 413-424) were folded
 * in, so an inline bot gave no hint what
 * query it expects before it is opened.
 * On a keypad phone there is no bot profile
 * page to glance at, so the chat
 * list/profile carries the placeholder.
 * Positive-only -- unknown, not a bot, or
 * a blank placeholder renders nothing.
 * Display only; rendering it never marks
 * anything read, never opens the bot, and
 * never sends an inline query.
 */
object BotInlinePlaceholderLabel {
    /** Stored placeholder: trimmed, one line. */
    fun normalize(placeholder: String?): String = placeholder?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botInlinePlaceholder: String): UiText? = contentDescription(botInlinePlaceholder)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botInlinePlaceholder: String): UiText? =
        normalize(botInlinePlaceholder)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_bot_inline_placeholder_inline, it) }
}
