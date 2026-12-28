// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Own-last-message-read label for a forum
 * topic (slice 530). TdApi.ForumTopic
 * .lastReadOutboxMessageId was dropped
 * everywhere, so whether anyone had read
 * Joe's latest message in a topic was
 * invisible outside opening it. Chat-level
 * read ticks are per-message inside a
 * conversation and a chat's outbox can
 * come from a sibling topic, so the
 * per-topic state is not duplicative.
 * lastReadInboxMessageId is deliberately
 * not used: it would duplicate
 * unreadCount. Positive-only -- false
 * (someone else's last message, unread,
 * or unknown) renders nothing. Raw
 * message ids are never stored in the
 * model or shown. Shown in the Topic
 * Actions title rather than the D-pad
 * row. Display only; rendering it never
 * marks anything read. Pure, plain-JUnit
 * testable.
 */
object ForumTopicOwnReadLabel {
    /**
     * True only when the topic's last message
     * is Joe's own and the outbox read marker
     * has reached it.
     */
    fun isOwnLastMessageRead(
        lastMessageId: Long,
        lastMessageIsOutgoing: Boolean,
        lastReadOutboxMessageId: Long,
    ): Boolean =
        lastMessageIsOutgoing &&
            lastMessageId > 0L &&
            lastReadOutboxMessageId >= lastMessageId

    /** "(your last message was read)", or null otherwise. */
    fun label(isOwnLastMessageRead: Boolean): UiText? =
        if (isOwnLastMessageRead) {
            UiText.resource(R.string.label_forum_topic_own_read_your_last_message_was_read)
        } else {
            null
        }
}
