package com.teleflip.app.model

/**
 * Display label for a channel/group whose posts
 * are signed with the sender's name.
 * `TdApi.Supergroup.signMessages` was not read
 * anywhere, so a keypad user had no hint posts
 * here carry author names. Display only;
 * rendering it never marks anything read.
 */
object SignedPostsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(signMessages: Boolean): String? = if (signMessages) " \u00b7 signed posts" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(signMessages: Boolean): String? =
        if (signMessages) {
            "signed posts"
        } else {
            null
        }
}
