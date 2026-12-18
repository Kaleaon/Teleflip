package com.teleflip.app.model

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
    fun metaSuffix(boostLevel: Int): String? = if (boostLevel > 0) " \u00b7 boost level $boostLevel" else null

    /** Spoken form for accessibility, or null when unboosted. */
    fun contentDescription(boostLevel: Int): String? = if (boostLevel > 0) "boost level $boostLevel" else null
}
