// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Attached-media label for a poll option
 * (slice 573). TdApi.PollOption.media
 * was dropped in every poll mapping, so
 * an option carrying a photo, video or
 * link looked exactly like a plain-text
 * option -- on a keypad phone with no
 * thumbnails in the bubble, nothing told
 * Joe the option had more to it. Kind
 * only: no URL or file is stored or
 * shown. Empty (no attachment, unknown,
 * legacy cache) renders nothing; an
 * unrecognised kind still says media is
 * attached. Shown as a suffix on the
 * option's line in the poll bubble.
 * Display only; rendering it never
 * fetches, votes or marks anything
 * read. Pure, plain-JUnit testable.
 */
object PollOptionMediaLabel {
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

    /** "has photo" and kin, or null when no media. */
    fun mediaLabel(mediaKind: String): UiText? {
        val kind = mediaKind.trim().lowercase()
        if (kind.isEmpty()) return null
        return if (kind in knownKinds) {
            UiText.resource(
                R.string.label_poll_option_media_has,
                kind,
            )
        } else {
            UiText.resource(R.string.label_poll_option_media_has_media)
        }
    }

    /** Bubble-line suffix, or empty when no media. */
    fun lineSuffix(mediaKind: String): UiText = mediaLabel(mediaKind)?.let { UiText.resource(R.string.label_meta_suffix, it) } ?: UiText.of("")
}
