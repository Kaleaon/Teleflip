package com.teleflip.app.model

import com.teleflip.app.R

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
 * text is set to have emojis added. Slice 452
 * also stores translateToLanguageCode: AI
 * compose being on did not say outgoing text
 * is set to be translated, or to what.
 * Slice 458 also stores styleName: AI compose
 * being on did not say outgoing text is set
 * to be restyled, or in what style.
 * Display only; the parameters
 * themselves are not edited here, and rendering
 * never marks read or sends anything.
 */
object TextCompositionLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasTextComposition: Boolean): UiText? = if (hasTextComposition) UiText.resource(R.string.label_text_composition_ai_compose) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasTextComposition: Boolean): UiText? =
        if (hasTextComposition) {
            UiText.resource(R.string.label_text_composition_ai_text_composition_on)
        } else {
            null
        }

    /** Chat-list meta suffix for fix-text, or null. */
    fun fixTextMetaSuffix(textCompositionFixText: Boolean): UiText? =
        if (textCompositionFixText) {
            UiText.resource(R.string.label_text_composition_ai_fixes_text)
        } else {
            null
        }

    /** Spoken form for fix-text, or null when none. */
    fun fixTextContentDescription(textCompositionFixText: Boolean): UiText? =
        if (textCompositionFixText) {
            UiText.resource(R.string.label_text_composition_ai_composition_fixes_text)
        } else {
            null
        }

    /** Chat-list meta suffix for add-emojis, or null. */
    fun addEmojisMetaSuffix(textCompositionAddEmojis: Boolean): UiText? =
        if (textCompositionAddEmojis) {
            UiText.resource(R.string.label_text_composition_ai_adds_emojis)
        } else {
            null
        }

    /** Spoken form for add-emojis, or null when none. */
    fun addEmojisContentDescription(textCompositionAddEmojis: Boolean): UiText? =
        if (textCompositionAddEmojis) {
            UiText.resource(R.string.label_text_composition_ai_composition_adds_emojis)
        } else {
            null
        }

    /** Safe language code, or empty when unusable. */
    fun normalizeLanguage(code: String?): String {
        val clean = code?.trim()?.lowercase().orEmpty()
        return if (clean.matches(Regex("[a-z]{2,3}(-[a-z0-9]{2,8})?"))) clean else ""
    }

    /** Chat-list meta suffix for translate-to, or null. */
    fun translateMetaSuffix(language: String): UiText? {
        return normalizeLanguage(language).takeIf { it.isNotEmpty() }?.let { UiText.resource(R.string.label_text_composition_ai_translates_to, it) }
    }

    /** Spoken form for translate-to, or null when none. */
    fun translateContentDescription(language: String): UiText? {
        return normalizeLanguage(language).takeIf { it.isNotEmpty() }?.let { UiText.resource(R.string.label_text_composition_ai_composition_translates_to, it) }
    }

    /** Chat-list meta suffix for style, or null. */
    fun styleMetaSuffix(styleName: String): UiText? {
        return normalizeAiStyleName(styleName).takeIf { it.isNotEmpty() }?.let { UiText.resource(R.string.label_text_composition_ai_style, it) }
    }
}

/** Safe AI style name, or empty when unusable. */
fun normalizeAiStyleName(name: String?): String {
    val clean = name.orEmpty().replace(Regex("\\s+"), " ").trim()
    return if (clean.length in 1..32 && clean.matches(Regex("[A-Za-z0-9][A-Za-z0-9 '_-]*"))) clean else ""
}
