package com.teleflip.app.model

/**
 * Display label for a chat's AI text-composition
 * settings. `TdApi.Chat.textCompositionParameters`
 * (null when none are set) and
 * `UpdateChatTextCompositionParameters` were both
 * dropped, so nothing in the list warned that
 * outgoing text in this chat is set to be
 * translated, restyled, emoji-added, or fixed by
 * AI composition — exactly the kind of silent
 * rewriting a keypad user needs to know about
 * before sending. Display only; the parameters
 * themselves are not edited here.
 */
object TextCompositionLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasTextComposition: Boolean): String? = if (hasTextComposition) " · AI compose" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasTextComposition: Boolean): String? = if (hasTextComposition) "AI text composition on" else null
}
