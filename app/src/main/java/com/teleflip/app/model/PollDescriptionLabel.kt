// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Description text for a poll (slice 580).
 * TdApi.MessagePoll.description was dropped
 * in every poll mapping, so a poll whose
 * creator wrote explanatory text under the
 * question showed only the question and the
 * options -- on a keypad phone Joe could not
 * see what the vote was actually about.
 * Stored as pollDescription; "" means none,
 * unknown, or a legacy cache, so no line is
 * ever invented. UpdatePoll carries no
 * MessagePoll, so the extracted text rides
 * through poll updates. Display only;
 * rendering it never votes or marks
 * anything read. Pure, plain-JUnit testable.
 */
object PollDescriptionLabel {
    /**
     * Trimmed description for storage, or ""
     * when there is none. Inner line breaks
     * are kept: a multi-line description
     * stays multi-line in the bubble.
     */
    fun normalize(text: String?): String = text?.trim().orEmpty()

    /** Bubble line under the question, or null. */
    fun line(description: String): UiText? = normalize(description).ifEmpty { null }?.let { UiText.of(it) }
}
