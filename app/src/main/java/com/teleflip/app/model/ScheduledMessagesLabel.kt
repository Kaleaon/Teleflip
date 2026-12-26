package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat with scheduled messages waiting to
 * send. TDLib carries the flag on `TdApi.Chat`
 * (`hasScheduledMessages`) and keeps it live with
 * `UpdateChatHasScheduledMessages`; it was dropped everywhere,
 * so a chat with a message queued for later looked like any
 * other chat in the list. Display only.
 */
object ScheduledMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(scheduled: Boolean): UiText? = if (scheduled) UiText.resource(R.string.label_scheduled_messages_scheduled) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(scheduled: Boolean): UiText? = if (scheduled) UiText.resource(R.string.label_scheduled_messages_has_scheduled_messages) else null
}
