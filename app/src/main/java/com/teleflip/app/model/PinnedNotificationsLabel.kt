package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat with
 * pinned-message notifications
 * turned off (slice 403).
 * TdApi.ChatNotificationSettings
 * .disablePinnedMessageNotifications
 * was only copied around inside
 * the mute flow, so a chat where
 * pinned messages no longer alert
 * looked exactly like one where
 * they do. Stored positive-only
 * as pinnedAlertsOff (only when
 * the chat does not use the
 * default), so unknown or pinned
 * messages still alerting renders
 * nothing and no chat is falsely
 * marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object PinnedNotificationsLabel {
    /** True only when pinned alerts are off by chat choice, not default. */
    fun isOff(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultDisablePinnedMessageNotifications && s.disablePinnedMessageNotifications

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(pinnedAlertsOff: Boolean): UiText? = if (pinnedAlertsOff) UiText.resource(R.string.label_pinned_notifications_pinned_alerts_off) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(pinnedAlertsOff: Boolean): UiText? =
        if (pinnedAlertsOff) {
            UiText.resource(R.string.label_pinned_notifications_pinned_message_notifications_are_off)
        } else {
            null
        }
}
