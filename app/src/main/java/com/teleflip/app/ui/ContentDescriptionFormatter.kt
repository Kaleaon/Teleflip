package com.teleflip.app.ui

import android.content.Context
import com.teleflip.app.R
import java.util.Locale

object ContentDescriptionFormatter {
    fun formatAvatarDescription(
        title: String?,
        formatPattern: String,
        fallbackString: String,
    ): String {
        val trimmed = title?.trim().orEmpty()
        return if (trimmed.isNotEmpty()) {
            try {
                String.format(formatPattern, trimmed)
            } catch (e: Exception) {
                fallbackString
            }
        } else {
            fallbackString
        }
    }

    fun formatPhotoDescription(
        caption: String?,
        formatPattern: String,
        fallbackString: String,
    ): String {
        val trimmed = caption?.trim().orEmpty()
        return if (trimmed.isNotEmpty()) {
            try {
                String.format(formatPattern, trimmed)
            } catch (e: Exception) {
                fallbackString
            }
        } else {
            fallbackString
        }
    }

    fun getAvatarDescription(
        context: Context,
        title: String?,
    ): String {
        return formatAvatarDescription(
            title = title,
            formatPattern = context.getString(R.string.cd_avatar_format),
            fallbackString = context.getString(R.string.cd_contact_avatar),
        )
    }

    fun getPhotoDescription(
        context: Context,
        caption: String?,
    ): String {
        return formatPhotoDescription(
            caption = caption,
            formatPattern = context.getString(R.string.cd_photo_attachment_format),
            fallbackString = context.getString(R.string.cd_photo_attachment),
        )
    }

    fun getVoiceStateDescription(
        context: Context,
        isPlaying: Boolean,
        speedStr: String,
        durationSeconds: Int,
    ): String {
        return if (isPlaying) {
            context.getString(R.string.cd_voice_state_playing, speedStr)
        } else {
            context.getString(R.string.cd_voice_state_paused, durationSeconds)
        }
    }

    fun getVoiceMessageDescription(
        context: Context,
        isPlaying: Boolean,
        durationSeconds: Int,
    ): String {
        val stateText = if (isPlaying) "Playing" else "Paused"
        return context.getString(R.string.cd_voice_message_format, stateText, durationSeconds)
    }

    fun getZoomDescription(
        context: Context,
        zoomLevel: Float,
    ): String {
        val zoomStr = String.format(Locale.US, "%.1fx", zoomLevel)
        return context.getString(R.string.cd_zoom_scale_format, zoomStr)
    }

    private val symbolDescriptionResIds: Map<String, Int> =
        mapOf(
            "?" to R.string.cd_symbol_question_mark,
            "!" to R.string.cd_symbol_exclamation_mark,
            "@" to R.string.cd_symbol_at_sign,
            "#" to R.string.cd_symbol_hash,
            "$" to R.string.cd_symbol_dollar,
            "%" to R.string.cd_symbol_percent,
            "&" to R.string.cd_symbol_ampersand,
            "*" to R.string.cd_symbol_asterisk,
            "(" to R.string.cd_symbol_open_parenthesis,
            ")" to R.string.cd_symbol_close_parenthesis,
            "-" to R.string.cd_symbol_hyphen,
            "+" to R.string.cd_symbol_plus,
            "=" to R.string.cd_symbol_equals,
            "/" to R.string.cd_symbol_slash,
            ":" to R.string.cd_symbol_colon,
            ";" to R.string.cd_symbol_semicolon,
            "\"" to R.string.cd_symbol_quote,
            "'" to R.string.cd_symbol_apostrophe,
            "<" to R.string.cd_symbol_less_than,
            ">" to R.string.cd_symbol_greater_than,
            "," to R.string.cd_symbol_comma,
            "." to R.string.cd_symbol_period,
            "~" to R.string.cd_symbol_tilde,
            "_" to R.string.cd_symbol_underscore,
            "[" to R.string.cd_symbol_open_bracket,
            "]" to R.string.cd_symbol_close_bracket,
            "{" to R.string.cd_symbol_open_brace,
            "}" to R.string.cd_symbol_close_brace,
            "\\" to R.string.cd_symbol_backslash,
            "|" to R.string.cd_symbol_pipe,
            "^" to R.string.cd_symbol_caret,
            "`" to R.string.cd_symbol_backtick,
            "😊" to R.string.cd_emoji_smiling_face,
            "😂" to R.string.cd_emoji_joy_face,
            "👍" to R.string.cd_emoji_thumbs_up,
            "❤️" to R.string.cd_emoji_red_heart,
            "🔥" to R.string.cd_emoji_fire,
            "🎉" to R.string.cd_emoji_party_popper,
            "👏" to R.string.cd_emoji_clapping_hands,
            "🙏" to R.string.cd_emoji_folded_hands,
        )

    fun getSymbolDescription(
        context: Context,
        symbol: String,
    ): String {
        val resId = symbolDescriptionResIds[symbol]
        return if (resId != null) context.getString(resId) else symbol
    }
}
