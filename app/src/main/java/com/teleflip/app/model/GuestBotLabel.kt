package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for messages sent by a guest bot.
 * TDLib carries this in `Message.guestBotCallerId` (the
 * user or chat that used a guest bot to send the message,
 * null if none); it was dropped everywhere, so a guest
 * bot's post looked like an ordinary message from the bot.
 * Display only.
 */
object GuestBotLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · via guest bot" — or null when not guest-sent.
     */
    fun metaSuffix(hasGuestBotCaller: Boolean): UiText? = if (hasGuestBotCaller) UiText.resource(R.string.label_guest_bot_via_guest_bot) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(hasGuestBotCaller: Boolean): UiText? =
        if (hasGuestBotCaller) {
            UiText.resource(R.string.label_guest_bot_sent_by_a_guest_bot)
        } else {
            null
        }
}
