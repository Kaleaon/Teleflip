// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Last-message date label for a forum
 * topic (slice 528). TdApi.ForumTopic
 * .lastMessage was dropped everywhere:
 * unread counts and server order were
 * folded in, but never when the topic
 * last saw a message, so a dormant
 * topic looked exactly like an active
 * one. Positive-only -- 0 or negative
 * (no last message / unknown) renders
 * nothing. Date only: the message text
 * and sender are never stored or shown
 * here. Shown in the Topic Actions
 * title rather than the D-pad row so
 * every row does not carry a date.
 * Display only; rendering it never
 * marks anything read, opens the topic,
 * or changes a setting. Pure: zone and
 * locale arrive as parameters, plain-
 * JUnit testable.
 */
object ForumTopicLastMessageLabel {
    private val formatterPattern = "MMM d, yyyy"

    /** "(last message Dec 22, 2026)", or null when unknown. */
    fun label(
        lastMessageDateSeconds: Int,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.US,
    ): UiText? {
        if (lastMessageDateSeconds <= 0) return null
        val date = Instant.ofEpochSecond(lastMessageDateSeconds.toLong()).atZone(zone).toLocalDate()
        val formatted = date.format(DateTimeFormatter.ofPattern(formatterPattern, locale))
        return UiText.resource(R.string.label_forum_topic_last_message_last_message, formatted)
    }
}
