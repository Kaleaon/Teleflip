package com.teleflip.app.model

/**
 * Display label for a direct chat whose user
 * (a bot) is added to the attachment menu.
 * `TdApi.User.addedToAttachmentMenu` was
 * dropped everywhere, so the chat list could
 * not tell a bot Joe pinned into the
 * attachment menu from an ordinary bot.
 * Display only; rendering it never marks
 * anything read.
 */
object AttachmentMenuLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(addedToAttachmentMenu: Boolean): String? = if (addedToAttachmentMenu) " · attachment menu" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(addedToAttachmentMenu: Boolean): String? = if (addedToAttachmentMenu) "added to attachment menu" else null
}
