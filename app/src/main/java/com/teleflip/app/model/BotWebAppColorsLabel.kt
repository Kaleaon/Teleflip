package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a bot that set
 * custom web app colors (slice 447).
 * TdApi.UserFullInfo.botInfo's four
 * webApp background/header colors
 * (light and dark) were dropped
 * everywhere, so a bot with a branded
 * web app looked exactly like one
 * using the defaults. On a keypad
 * phone there is no bot profile page
 * to glance at, so the chat
 * list/profile carries the marker.
 * Presence only -- no color values
 * are stored, shown, or applied.
 * Positive-only -- unknown, not a
 * bot, or all defaults renders
 * nothing. Display only; rendering
 * it never marks anything read and
 * never opens the bot or its web app.
 */
object BotWebAppColorsLabel {
    /**
     * True when any web app color is set.
     * TDLib reports an unset color as -1
     * (RGB format otherwise, so 0 is a
     * real black and counts as set).
     */
    fun hasCustomColors(botInfo: TdApi.BotInfo?): Boolean =
        botInfo != null &&
            (
                botInfo.webAppBackgroundLightColor != -1 ||
                    botInfo.webAppBackgroundDarkColor != -1 ||
                    botInfo.webAppHeaderLightColor != -1 ||
                    botInfo.webAppHeaderDarkColor != -1
            )

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasWebAppColors: Boolean): UiText? =
        if (botHasWebAppColors) {
            UiText.resource(R.string.label_bot_web_app_colors_custom_bot_web_app_colors)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasWebAppColors: Boolean): UiText? =
        if (botHasWebAppColors) {
            UiText.resource(R.string.label_bot_web_app_colors_custom_bot_web_app_colors_2)
        } else {
            null
        }
}
