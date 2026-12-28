// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Own-invite-links label for a chat
 * folder (slice 531). TdApi
 * .ChatFolderInfo.hasMyInviteLinks was
 * dropped everywhere: the folder list
 * folded in color, icon and isShareable,
 * but never whether Joe had already
 * created invite links for the folder,
 * so a folder he is actively sharing
 * looked exactly like one he merely
 * could share. Positive-only -- false
 * (no links of his, or unknown) renders
 * nothing. Presence only: link text is
 * never stored in the model or shown
 * here. Shown in the folder manager row
 * summary and its spoken description.
 * Display only; rendering it never
 * fetches, creates, or opens a link.
 * Pure, plain-JUnit testable.
 */
object ChatFolderInviteLinksLabel {
    /** Row-summary suffix, or null when absent. */
    fun summarySuffix(hasMyInviteLinks: Boolean): UiText? =
        if (hasMyInviteLinks) {
            UiText.resource(R.string.label_chat_folder_invite_links_your_invite_links)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(hasMyInviteLinks: Boolean): UiText? =
        if (hasMyInviteLinks) {
            UiText.resource(R.string.label_chat_folder_invite_links_has_your_invite_links)
        } else {
            null
        }
}
