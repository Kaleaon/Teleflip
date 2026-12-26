package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(signMessages: Boolean): UiText? = if (signMessages) UiText.resource(R.string.label_signed_posts_signed_posts) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(signMessages: Boolean): UiText? =
        if (signMessages) {
            UiText.resource(R.string.label_signed_posts_signed_posts_2)
        } else {
            null
        }
}
