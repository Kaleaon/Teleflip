package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a boosted supergroup/channel.
 * `TdApi.Supergroup.boostLevel` was not read
 * anywhere, so a keypad user had no hint of a
 * channel's boost level in the chat list.
 * Display only; rendering it never marks
 * anything read.
 */
object BoostLevelLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(boostLevel: Int): UiText? = if (boostLevel > 0) UiText.resource(R.string.label_boost_level_boost_level, boostLevel) else null

    /** Spoken form for accessibility, or null when unboosted. */
    fun contentDescription(boostLevel: Int): UiText? = if (boostLevel > 0) UiText.resource(R.string.label_boost_level_boost_level_2, boostLevel) else null
}
