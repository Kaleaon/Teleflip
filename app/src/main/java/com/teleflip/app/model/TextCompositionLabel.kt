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
 * before sending. Slice 450 also stores the
 * parameters' fixText flag: AI compose being on
 * did not say whether outgoing text is set to
 * be corrected. Slice 451 also stores the
 * parameters' addEmojis flag: AI compose
 * being on did not say whether outgoing
 * text is set to have emojis added.
 * Display only; the parameters
 * themselves are not edited here, and rendering
 * never marks read or sends anything.
 */
object TextCompositionLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasTextComposition: Boolean): String? = if (hasTextComposition) " · AI compose" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasTextComposition: Boolean): String? = if (hasTextComposition) "AI text composition on" else null

    /** Chat-list meta suffix for fix-text, or null. */
    fun fixTextMetaSuffix(textCompositionFixText: Boolean): String? = if (textCompositionFixText) " · AI fixes text" else null

    /** Spoken form for fix-text, or null when none. */
    fun fixTextContentDescription(textCompositionFixText: Boolean): String? = if (textCompositionFixText) "AI composition fixes text" else null

    /** Chat-list meta suffix for add-emojis, or null. */
    fun addEmojisMetaSuffix(textCompositionAddEmojis: Boolean): String? = if (textCompositionAddEmojis) " · AI adds emojis" else null

    /** Spoken form for add-emojis, or null when none. */
    fun addEmojisContentDescription(textCompositionAddEmojis: Boolean): String? = if (textCompositionAddEmojis) "AI composition adds emojis" else null
}
