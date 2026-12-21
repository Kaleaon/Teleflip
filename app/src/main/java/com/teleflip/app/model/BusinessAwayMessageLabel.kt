package com.teleflip.app.model

/**
 * Display label for a business
 * away message (slice 477).
 * TDLib carries it on
 * `TdApi.UserFullInfo.businessInfo`
 * (`awayMessageSettings`, a
 * BusinessAwayMessageSettings
 * with a shortcut, recipients, a
 * schedule, and an offline-only
 * flag); only the presence of
 * business info (slice 396), of a
 * start page (slice 473), of
 * opening hours (slice 474), of a
 * location (slice 475), and of a
 * greeting message (slice 476)
 * were folded, so a business that
 * auto-replies while away looked
 * exactly like one that does not,
 * and a flip-phone user had no cue
 * before opening the chat. The
 * model stores only whether an
 * away message is set, so other
 * chats stay unmarked; the message,
 * recipients, and schedule are
 * never stored. Slice 497 also
 * folds offlineOnly: presence
 * (slice 477) said an away message
 * exists, never whether it only
 * fires while the owner is offline
 * or also while they are online.
 * Display only; rendering it never
 * marks anything read.
 */
object BusinessAwayMessageLabel {
    /** Packed state for ChatModel.businessAwayState: 0 none, 1 set, 2 offline-only. */
    fun stateOf(
        hasAwayMessage: Boolean,
        offlineOnly: Boolean,
    ): Int =
        when {
            !hasAwayMessage -> 0
            offlineOnly -> 2
            else -> 1
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessAwayMessage: Boolean): String? = if (hasBusinessAwayMessage) " · business away message" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessAwayMessage: Boolean): String? = if (hasBusinessAwayMessage) "business away message" else null

    /** Meta-line suffix when the away message is offline-only (slice 497), or null. */
    fun offlineOnlyMetaSuffix(businessAwayOfflineOnly: Boolean): String? = if (businessAwayOfflineOnly) " \u00b7 away message offline only" else null

    /** Spoken offline-only form for accessibility, or null when none. */
    fun offlineOnlyContentDescription(businessAwayOfflineOnly: Boolean): String? = if (businessAwayOfflineOnly) "away message offline only" else null
}
