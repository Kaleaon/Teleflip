// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Creation-date label for a forum topic
 * (slice 523). TdApi.ForumTopicInfo
 * .creationDate was dropped everywhere:
 * name, closed/hidden/general/outgoing and
 * implicit-name state were folded in, but
 * never when the topic was created, so a
 * brand-new topic looked exactly like a
 * years-old one. Positive-only -- 0 or
 * negative (unknown) renders nothing.
 * Shown in the Topic Actions title rather
 * than the D-pad row so every row does not
 * carry a date. Display only; rendering it
 * never marks anything read, opens the
 * topic, or changes a setting. Pure:
 * zone/locale arrive as parameters,
 * plain-JUnit testable.
 */
object ForumTopicCreationLabel {
    private val formatterPattern = "MMM d, yyyy"

    /** "(created Dec 22, 2026)", or null when unknown. */
    fun label(
        creationDateSeconds: Int,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.US,
    ): UiText? {
        if (creationDateSeconds <= 0) return null
        val date = Instant.ofEpochSecond(creationDateSeconds.toLong()).atZone(zone).toLocalDate()
        val formatted = date.format(DateTimeFormatter.ofPattern(formatterPattern, locale))
        return UiText.resource(R.string.label_forum_topic_creation_created, formatted)
    }
}
