package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat with a
 * custom story notification sound
 * (slice 408).
 * TdApi.ChatNotificationSettings
 * .storySoundId was only copied
 * around inside the mute flow, so
 * a chat with its own story sound
 * looked exactly like one using
 * the default. Stored
 * positive-only as
 * hasCustomStorySound (only when
 * the chat does not use the
 * default and a sound is set), so
 * unknown or default sound
 * renders nothing and no chat is
 * falsely marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object CustomStorySoundLabel {
    /** True only when a non-default story sound is set for this chat. */
    fun isCustom(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultStorySound && s.storySoundId != 0L

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasCustomStorySound: Boolean): UiText? =
        if (hasCustomStorySound) {
            UiText.resource(R.string.label_custom_story_sound_custom_story_sound)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasCustomStorySound: Boolean): UiText? =
        if (hasCustomStorySound) {
            UiText.resource(R.string.label_custom_story_sound_custom_story_sound_2)
        } else {
            null
        }
}
