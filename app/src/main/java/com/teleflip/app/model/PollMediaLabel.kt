// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Attached-media label for a poll itself
 * (slice 581). TdApi.MessagePoll.media
 * was dropped in every poll mapping, so a
 * poll carrying its own photo, video or
 * link looked exactly like a plain poll --
 * on a keypad phone with no thumbnails in
 * the bubble, nothing told Joe the poll
 * had an attachment. Kind only: no URL
 * or file is stored or shown. Empty (no
 * attachment, unknown, legacy cache)
 * renders nothing; an unrecognised kind
 * still says media is attached. UpdatePoll
 * carries no MessagePoll, so the extracted
 * kind rides through poll updates. Display
 * only; rendering it never fetches, opens,
 * votes or marks anything read. Pure,
 * plain-JUnit testable.
 */
object PollMediaLabel {
    private val knownKinds =
        setOf(
            "photo",
            "video",
            "animation",
            "audio",
            "document",
            "link",
            "location",
            "venue",
            "sticker",
        )

    /** Bubble line under the question, or null. */
    fun line(mediaKind: String): UiText? {
        val kind = mediaKind.trim().lowercase()
        if (kind.isEmpty()) return null
        return if (kind in knownKinds) UiText.resource(R.string.label_poll_media_attached, kind) else UiText.resource(R.string.label_poll_media_attached_media)
    }
}
