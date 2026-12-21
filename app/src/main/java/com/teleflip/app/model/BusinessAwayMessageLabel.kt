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
 * recipients are never stored.
 * Slice 497 also folds
 * offlineOnly: presence
 * (slice 477) said an away message
 * exists, never whether it only
 * fires while the owner is offline
 * or also while they are online.
 * Slice 499 folds the schedule
 * kind (always / outside opening
 * hours / custom dates): presence
 * and offline-only never said when
 * the auto-reply is armed, so a
 * business that replies around the
 * clock looked like one that only
 * replies after closing. The
 * custom start/end dates are never
 * stored. Slice 502 folds the
 * recipients kind (existing / new
 * chats, contacts / non-contacts,
 * or those groups excluded):
 * presence, offline-only, and
 * schedule never said who the
 * auto-reply actually goes to, so
 * one aimed only at new chats
 * looked like one sent to everyone.
 * The recipient chat ids are never
 * stored. Display only; rendering
 * it never marks anything read.
 */
object BusinessAwayMessageLabel {
    /**
     * Packed state for ChatModel.businessAwayState:
     * 0 none, 1 set (schedule unknown), 2 offline-only
     * (schedule unknown), 3-5 schedule known (always /
     * outside opening hours / custom), 6-8 the same
     * schedules while offline-only. Schedule codes:
     * 0 unknown, 1 always, 2 outside hours, 3 custom.
     * Slice 502 packs the recipients code above that
     * base: state = base + 9 * recipientsCode, so legacy
     * states 0-8 decode with recipients unknown (code 0).
     */
    fun stateOf(
        hasAwayMessage: Boolean,
        offlineOnly: Boolean,
        scheduleCode: Int = 0,
        recipientsCode: Int = 0,
    ): Int {
        if (!hasAwayMessage) return 0
        val base =
            when {
                scheduleCode !in 1..3 -> if (offlineOnly) 2 else 1
                else -> scheduleCode + 2 + if (offlineOnly) 3 else 0
            }
        return base + 9 * recipientsCode.coerceIn(0, 32)
    }

    /** Schedule code (0 unknown, 1 always, 2 outside hours, 3 custom) from a packed state. */
    fun scheduleCodeOf(businessAwayState: Int): Int = if (businessAwayState % 9 in 3..8) (businessAwayState % 9 - 3) % 3 + 1 else 0

    /**
     * Recipients code (slice 502): 0 unknown, else mask + 1
     * where mask bits are 1 existing chats, 2 new chats,
     * 4 contacts, 8 non-contacts, 16 those groups excluded.
     * Call only when recipients are present; ids never stored.
     */
    fun recipientsCodeOf(
        selectExistingChats: Boolean,
        selectNewChats: Boolean,
        selectContacts: Boolean,
        selectNonContacts: Boolean,
        excludeSelected: Boolean,
    ): Int =
        1 + (if (selectExistingChats) 1 else 0) + (if (selectNewChats) 2 else 0) +
            (if (selectContacts) 4 else 0) + (if (selectNonContacts) 8 else 0) +
            (if (excludeSelected) 16 else 0)

    /** Recipients code from a packed state, 0 when unknown. */
    fun recipientsCodeOfState(businessAwayState: Int): Int = if (businessAwayState % 9 == 0) 0 else (businessAwayState / 9).coerceIn(0, 32)

    /** Spoken recipients form for accessibility, or null when unknown. */
    fun recipientsContentDescription(recipientsCode: Int): String? {
        if (recipientsCode !in 1..32) return null
        val mask = recipientsCode - 1
        val groups =
            listOfNotNull(
                if (mask and 1 != 0) "existing chats" else null,
                if (mask and 2 != 0) "new chats" else null,
                if (mask and 4 != 0) "contacts" else null,
                if (mask and 8 != 0) "non-contacts" else null,
            )
        val who = if (groups.isEmpty()) "selected chats" else groups.joinToString(", ")
        return if (mask and 16 != 0) "away message except $who" else "away message for $who"
    }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessAwayMessage: Boolean): String? = if (hasBusinessAwayMessage) " · business away message" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessAwayMessage: Boolean): String? = if (hasBusinessAwayMessage) "business away message" else null

    /** Meta-line suffix when the away message is offline-only (slice 497), or null. */
    fun offlineOnlyMetaSuffix(businessAwayOfflineOnly: Boolean): String? = if (businessAwayOfflineOnly) " \u00b7 away message offline only" else null

    /** Meta-line suffix for the away schedule kind (slice 499), or null when unknown. */
    fun scheduleMetaSuffix(scheduleCode: Int): String? =
        when (scheduleCode) {
            1 -> " · away message always on"
            2 -> " · away message outside business hours"
            3 -> " · away message on custom schedule"
            else -> null
        }

    /** Spoken schedule form for accessibility, or null when unknown. */
    fun scheduleContentDescription(scheduleCode: Int): String? =
        when (scheduleCode) {
            1 -> "away message always on"
            2 -> "away message outside business hours"
            3 -> "away message on custom schedule"
            else -> null
        }
}
