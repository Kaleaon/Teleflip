package com.teleflip.app.model

/**
 * Display label for an outgoing live location that
 * someone has viewed. `UpdateMessageLiveLocationViewed`
 * was dropped, so nothing on the message row said the
 * other side had actually looked at the live share --
 * the one privacy signal a keypad user sharing their
 * location most wants. The model stores the raw flag;
 * false renders nothing. Display only; receiving or
 * rendering it never marks anything read.
 */
object LiveLocationViewedLabel {
    /** Row suffix after the live-location label, or null. */
    fun metaSuffix(viewed: Boolean): String? = if (viewed) " \u00b7 viewed" else null

    /**
     * Spoken form for accessibility: the base row label
     * plus the viewed note, or null when not viewed (the
     * row then keeps its default spoken text).
     */
    fun contentDescription(
        viewed: Boolean,
        baseLabel: String,
    ): String? =
        if (viewed) {
            "$baseLabel, live location viewed"
        } else {
            null
        }
}
