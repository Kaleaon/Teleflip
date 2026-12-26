package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat whose photo
 * is animated (slice 448).
 * TdApi.Chat.photo.hasAnimation was
 * dropped everywhere: the populate
 * path only resolved the small photo
 * file for the avatar, so a chat with
 * an animated profile photo looked
 * exactly like one with a still photo
 * -- and on a keypad phone the avatar
 * itself never animates, so without
 * this marker there is no cue at all.
 * Positive-only -- no photo, a still
 * photo, or unknown renders nothing.
 * Display only; rendering it never
 * marks anything read and never
 * downloads or plays the animation.
 * UpdateChatPhoto re-fetches the chat,
 * so the populate path keeps it live.
 */
object AnimatedChatPhotoLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasAnimatedChatPhoto: Boolean): UiText? =
        if (hasAnimatedChatPhoto) {
            UiText.resource(R.string.label_animated_chat_photo_animated_chat_photo)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(hasAnimatedChatPhoto: Boolean): UiText? =
        if (hasAnimatedChatPhoto) {
            UiText.resource(R.string.label_animated_chat_photo_animated_chat_photo_2)
        } else {
            null
        }
}
