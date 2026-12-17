package com.teleflip.app.model

/**
 * Display label for inline-bot attribution. TDLib carries the
 * bot that produced a message in `Message.viaBotUserId`; it was
 * dropped everywhere, so a message sent through an inline bot
 * looked like the sender typed it. The username is resolved at
 * extraction; blank (not via a bot, or not yet resolved) renders
 * nothing. Display only.
 */
object ViaBotLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · via @gif" — or null if there is no bot name.
     */
    fun metaSuffix(viaBotUsername: String): String? {
        val name = clean(viaBotUsername) ?: return null
        return " · via @$name"
    }

    /** Spoken form for accessibility, or null if no bot name. */
    fun contentDescription(viaBotUsername: String): String? {
        val name = clean(viaBotUsername) ?: return null
        return "via bot @$name"
    }

    private fun clean(username: String): String? {
        val flat =
            username
                .replace(Regex("\\s+"), " ")
                .trim()
                .removePrefix("@")
                .trim()
        return flat.ifEmpty { null }
    }
}
