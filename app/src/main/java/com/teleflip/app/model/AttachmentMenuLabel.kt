package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(addedToAttachmentMenu: Boolean): UiText? =
        if (addedToAttachmentMenu) {
            UiText.resource(R.string.label_attachment_menu_attachment_menu)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(addedToAttachmentMenu: Boolean): UiText? =
        if (addedToAttachmentMenu) {
            UiText.resource(R.string.label_attachment_menu_added_to_attachment_menu)
        } else {
            null
        }
}
