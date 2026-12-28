package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat with a
 * custom notification sound
 * (slice 409).
 * TdApi.ChatNotificationSettings
 * .soundId was only copied around
 * inside the mute flow (and shown
 * in the notification-exceptions
 * dialog), so a chat with its own
 * sound looked exactly like one
 * using the default in the chat
 * list and profile. Stored
 * positive-only as hasCustomSound
 * (only when the chat does not
 * use the default and a sound is
 * set; soundId 0 is sound-muted,
 * tracked separately), so unknown
 * or default sound renders
 * nothing and no chat is falsely
 * marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object CustomSoundLabel {
    /** True only when a non-default sound is set for this chat. */
    fun isCustom(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultSound && s.soundId != 0L

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasCustomSound: Boolean): UiText? = if (hasCustomSound) UiText.resource(R.string.label_custom_sound_custom_sound) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasCustomSound: Boolean): UiText? = if (hasCustomSound) UiText.resource(R.string.label_custom_sound_custom_sound_2) else null
}
