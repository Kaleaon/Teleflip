package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup with aggressive
 * anti-spam enabled (slice 354).
 * TdApi.SupergroupFullInfo
 * .hasAggressiveAntiSpamEnabled was dropped
 * everywhere: UpdateSupergroupFullInfo only
 * extracted slow-mode, paid-message stars and
 * hidden members, so a group where Telegram's
 * aggressive filtering can auto-delete posts
 * without an admin acting looked exactly like
 * an ordinarily moderated one. Positive-only --
 * ordinary anti-spam is the common case and
 * renders nothing. Display only; rendering it
 * never marks anything read.
 */
object AggressiveAntiSpamLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasAggressiveAntiSpamEnabled: Boolean): UiText? =
        if (hasAggressiveAntiSpamEnabled) {
            UiText.resource(R.string.label_aggressive_anti_spam_aggressive_anti_spam)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when ordinary. */
    fun contentDescription(hasAggressiveAntiSpamEnabled: Boolean): UiText? =
        if (hasAggressiveAntiSpamEnabled) UiText.resource(R.string.label_aggressive_anti_spam_aggressive_anti_spam_enabled) else null
}
