package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat whose
 * notification previews are
 * hidden (slice 405).
 * TdApi.ChatNotificationSettings
 * .showPreview was only copied
 * around inside the mute flow,
 * so a chat where previews no
 * longer show looked exactly
 * like one where they do. Stored
 * positive-only as previewHidden
 * (only when the chat does not
 * use the default), so unknown
 * or previews still showing
 * renders nothing and no chat is
 * falsely marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object PreviewHiddenLabel {
    /** True only when previews are hidden by chat choice, not default. */
    fun isHidden(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultShowPreview && !s.showPreview

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(previewHidden: Boolean): UiText? = if (previewHidden) UiText.resource(R.string.label_preview_hidden_preview_hidden) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(previewHidden: Boolean): UiText? =
        if (previewHidden) {
            UiText.resource(R.string.label_preview_hidden_notification_previews_are_hidden)
        } else {
            null
        }
}
