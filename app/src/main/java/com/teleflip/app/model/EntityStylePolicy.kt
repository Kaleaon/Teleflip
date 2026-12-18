package com.teleflip.app.model

/**
 * Pure mapping from a [MessageFormatting] kind to the visual style
 * the message renderer applies. Kinds mirror the TDLib text-entity
 * types extractFormatting recognises: tappable entities
 * (links, e-mail, phone, bank card, TON address) are
 * underlined, named entities (mention, hashtag, cashtag, bot
 * command) are bold, and quoted text gets the quote bar.
 * Media timestamps and date-times render as plain text —
 * Joe, Dec 18 2026: they read as links but go nowhere.
 * Spoiler
 * is masked by the renderer itself, and custom emoji keep their
 * fallback glyph unstyled — neither maps to a span here.
 */
object EntityStylePolicy {
    enum class Style { BOLD, ITALIC, UNDERLINE, STRIKE, CODE, QUOTE, NONE }

    fun styleFor(kind: String): Style =
        when (kind) {
            "bold", "mention", "hashtag", "cashtag", "botcommand" -> Style.BOLD
            "italic" -> Style.ITALIC
            "underline", "url", "email", "phone", "bankcard", "ton" -> Style.UNDERLINE
            "strike" -> Style.STRIKE
            "code" -> Style.CODE
            "blockquote" -> Style.QUOTE
            else -> Style.NONE
        }
}
