package com.teleflip.app.ui

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class ContentDescriptionFormatterTest {
    private val avatarFormatPattern = "%1\$s's avatar"
    private val avatarFallback = "Contact avatar"

    private val photoFormatPattern = "Photo: %1\$s"
    private val photoFallback = "Photo attachment"

    @Test
    fun testFormatAvatarDescription_withValidTitle() {
        val result =
            ContentDescriptionFormatter.formatAvatarDescription(
                title = "Alice Smith",
                formatPattern = avatarFormatPattern,
                fallbackString = avatarFallback,
            )
        assertEquals("Alice Smith's avatar", result)
    }

    @Test
    fun testFormatAvatarDescription_withEmptyOrBlankTitle() {
        val emptyResult =
            ContentDescriptionFormatter.formatAvatarDescription(
                title = "",
                formatPattern = avatarFormatPattern,
                fallbackString = avatarFallback,
            )
        assertEquals(avatarFallback, emptyResult)

        val whitespaceResult =
            ContentDescriptionFormatter.formatAvatarDescription(
                title = "   \n\t  ",
                formatPattern = avatarFormatPattern,
                fallbackString = avatarFallback,
            )
        assertEquals(avatarFallback, whitespaceResult)

        val nullResult =
            ContentDescriptionFormatter.formatAvatarDescription(
                title = null,
                formatPattern = avatarFormatPattern,
                fallbackString = avatarFallback,
            )
        assertEquals(avatarFallback, nullResult)
    }

    @Test
    fun testFormatPhotoDescription_withValidCaption() {
        val result =
            ContentDescriptionFormatter.formatPhotoDescription(
                caption = "Sunset at the beach",
                formatPattern = photoFormatPattern,
                fallbackString = photoFallback,
            )
        assertEquals("Photo: Sunset at the beach", result)
    }

    @Test
    fun testFormatPhotoDescription_withEmptyOrBlankCaption() {
        val emptyResult =
            ContentDescriptionFormatter.formatPhotoDescription(
                caption = "",
                formatPattern = photoFormatPattern,
                fallbackString = photoFallback,
            )
        assertEquals(photoFallback, emptyResult)

        val whitespaceResult =
            ContentDescriptionFormatter.formatPhotoDescription(
                caption = "   ",
                formatPattern = photoFormatPattern,
                fallbackString = photoFallback,
            )
        assertEquals(photoFallback, whitespaceResult)

        val nullResult =
            ContentDescriptionFormatter.formatPhotoDescription(
                caption = null,
                formatPattern = photoFormatPattern,
                fallbackString = photoFallback,
            )
        assertEquals(photoFallback, nullResult)
    }

    @Test
    fun testFormatAvatarDescription_invalidPattern_returnsFallbackSafely() {
        val result =
            ContentDescriptionFormatter.formatAvatarDescription(
                title = "Test User",
                formatPattern = "Invalid pattern %d %s %y",
                fallbackString = avatarFallback,
            )
        assertEquals(avatarFallback, result)
    }

    @Test
    fun testVoiceStateAndZoomFormatting() {
        val context = mock(Context::class.java)
        `when`(context.getString(com.teleflip.app.R.string.cd_voice_state_playing, "1.5x"))
            .thenReturn("Playing at 1.5x speed")
        `when`(context.getString(com.teleflip.app.R.string.cd_voice_state_paused, 12))
            .thenReturn("Paused at 12 seconds")
        `when`(context.getString(com.teleflip.app.R.string.cd_voice_message_format, "Playing", 12))
            .thenReturn("Voice message, Playing, 12 seconds")
        `when`(context.getString(com.teleflip.app.R.string.cd_zoom_scale_format, "1.5x"))
            .thenReturn("Zoom scale 1.5x")

        assertEquals("Playing at 1.5x speed", ContentDescriptionFormatter.getVoiceStateDescription(context, true, "1.5x", 12))
        assertEquals("Paused at 12 seconds", ContentDescriptionFormatter.getVoiceStateDescription(context, false, "1.5x", 12))
        assertEquals("Voice message, Playing, 12 seconds", ContentDescriptionFormatter.getVoiceMessageDescription(context, true, 12))
        assertEquals("Zoom scale 1.5x", ContentDescriptionFormatter.getZoomDescription(context, 1.5f))
    }

    @Test
    fun testGetSymbolDescription_punctuationSymbols() {
        val context = mock(Context::class.java)
        val cases =
            listOf(
                Triple("?", com.teleflip.app.R.string.cd_symbol_question_mark, "Question mark"),
                Triple("!", com.teleflip.app.R.string.cd_symbol_exclamation_mark, "Exclamation mark"),
                Triple("@", com.teleflip.app.R.string.cd_symbol_at_sign, "At sign"),
                Triple("#", com.teleflip.app.R.string.cd_symbol_hash, "Hash"),
                Triple("$", com.teleflip.app.R.string.cd_symbol_dollar, "Dollar sign"),
                Triple("%", com.teleflip.app.R.string.cd_symbol_percent, "Percent"),
                Triple("&", com.teleflip.app.R.string.cd_symbol_ampersand, "Ampersand"),
                Triple("*", com.teleflip.app.R.string.cd_symbol_asterisk, "Asterisk"),
                Triple("(", com.teleflip.app.R.string.cd_symbol_open_parenthesis, "Open parenthesis"),
                Triple(")", com.teleflip.app.R.string.cd_symbol_close_parenthesis, "Close parenthesis"),
                Triple("-", com.teleflip.app.R.string.cd_symbol_hyphen, "Hyphen"),
                Triple("+", com.teleflip.app.R.string.cd_symbol_plus, "Plus sign"),
                Triple("=", com.teleflip.app.R.string.cd_symbol_equals, "Equals sign"),
                Triple("/", com.teleflip.app.R.string.cd_symbol_slash, "Forward slash"),
                Triple(":", com.teleflip.app.R.string.cd_symbol_colon, "Colon"),
                Triple(";", com.teleflip.app.R.string.cd_symbol_semicolon, "Semicolon"),
                Triple("\"", com.teleflip.app.R.string.cd_symbol_quote, "Double quote"),
                Triple("'", com.teleflip.app.R.string.cd_symbol_apostrophe, "Apostrophe"),
                Triple("<", com.teleflip.app.R.string.cd_symbol_less_than, "Less than"),
                Triple(">", com.teleflip.app.R.string.cd_symbol_greater_than, "Greater than"),
                Triple(",", com.teleflip.app.R.string.cd_symbol_comma, "Comma"),
                Triple(".", com.teleflip.app.R.string.cd_symbol_period, "Period"),
                Triple("~", com.teleflip.app.R.string.cd_symbol_tilde, "Tilde"),
                Triple("_", com.teleflip.app.R.string.cd_symbol_underscore, "Underscore"),
                Triple("[", com.teleflip.app.R.string.cd_symbol_open_bracket, "Open square bracket"),
                Triple("]", com.teleflip.app.R.string.cd_symbol_close_bracket, "Close square bracket"),
                Triple("{", com.teleflip.app.R.string.cd_symbol_open_brace, "Open curly brace"),
                Triple("}", com.teleflip.app.R.string.cd_symbol_close_brace, "Close curly brace"),
                Triple("\\", com.teleflip.app.R.string.cd_symbol_backslash, "Backslash"),
                Triple("|", com.teleflip.app.R.string.cd_symbol_pipe, "Vertical bar"),
                Triple("^", com.teleflip.app.R.string.cd_symbol_caret, "Caret"),
                Triple("`", com.teleflip.app.R.string.cd_symbol_backtick, "Backtick"),
            )

        for ((symbol, resId, expected) in cases) {
            `when`(context.getString(resId)).thenReturn(expected)
            assertEquals(expected, ContentDescriptionFormatter.getSymbolDescription(context, symbol))
        }
    }

    @Test
    fun testGetSymbolDescription_emojiSymbols() {
        val context = mock(Context::class.java)
        val cases =
            listOf(
                Triple("😊", com.teleflip.app.R.string.cd_emoji_smiling_face, "Smiling face"),
                Triple("😂", com.teleflip.app.R.string.cd_emoji_joy_face, "Face with tears of joy"),
                Triple("👍", com.teleflip.app.R.string.cd_emoji_thumbs_up, "Thumbs up"),
                Triple("❤️", com.teleflip.app.R.string.cd_emoji_red_heart, "Red heart"),
                Triple("🔥", com.teleflip.app.R.string.cd_emoji_fire, "Fire"),
                Triple("🎉", com.teleflip.app.R.string.cd_emoji_party_popper, "Party popper"),
                Triple("👏", com.teleflip.app.R.string.cd_emoji_clapping_hands, "Clapping hands"),
                Triple("🙏", com.teleflip.app.R.string.cd_emoji_folded_hands, "Folded hands"),
            )

        for ((symbol, resId, expected) in cases) {
            `when`(context.getString(resId)).thenReturn(expected)
            assertEquals(expected, ContentDescriptionFormatter.getSymbolDescription(context, symbol))
        }
    }

    @Test
    fun testGetSymbolDescription_unmappedSymbol_returnsRawSymbol() {
        val context = mock(Context::class.java)
        assertEquals("§", ContentDescriptionFormatter.getSymbolDescription(context, "§"))
        assertEquals("", ContentDescriptionFormatter.getSymbolDescription(context, ""))
    }
}
