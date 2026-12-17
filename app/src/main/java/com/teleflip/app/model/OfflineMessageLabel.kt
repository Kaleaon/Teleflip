package com.teleflip.app.model

/**
 * Display label for a message sent by a scheduled action
 * while the sender was offline, e.g. an away or greeting
 * message. TDLib carries this in `Message.isFromOffline`;
 * the flag was dropped everywhere, so an auto-sent reply
 * looked hand-typed. Display only.
 */
object OfflineMessageLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · auto-sent" — or null for a hand-sent message.
     */
    fun metaSuffix(isFromOffline: Boolean): String? = if (isFromOffline) " · auto-sent" else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(isFromOffline: Boolean): String? =
        if (isFromOffline) {
            "auto-sent while the sender was offline"
        } else {
            null
        }
}
