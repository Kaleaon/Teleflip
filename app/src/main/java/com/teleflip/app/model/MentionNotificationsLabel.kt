package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat with
 * mention notifications turned
 * off (slice 402).
 * TdApi.ChatNotificationSettings
 * .disableMentionNotifications was
 * only copied around inside the
 * mute flow, so a chat where
 * mentions no longer alert looked
 * exactly like one where they do.
 * Stored positive-only as
 * mentionAlertsOff
 * (only when the chat does not
 * use the default), so unknown or
 * mentions still alerting renders
 * nothing and no chat is falsely
 * marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object MentionNotificationsLabel {
    /** True only when mentions are off by chat choice, not default. */
    fun isOff(s: TdApi.ChatNotificationSettings?): Boolean = s?.let { !it.useDefaultDisableMentionNotifications && it.disableMentionNotifications } ?: false

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(mentionAlertsOff: Boolean): String? = if (mentionAlertsOff) " · mention alerts off" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(mentionAlertsOff: Boolean): String? = if (mentionAlertsOff) "mention notifications are off" else null
}
