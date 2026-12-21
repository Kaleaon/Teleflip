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
 * stored. Slice 506 also folds how
 * many specific chats the recipients
 * name (the selected plus excluded
 * chat lists): the kind alone never
 * said whether any individual chat
 * was named at all. Slice 507 folds
 * the custom schedule's window length
 * in days (end minus start): the
 * schedule kind alone never said
 * whether the custom window runs a
 * weekend or a season. The start and
 * end dates themselves are never
 * stored. Display only;
 * rendering
 * it never marks anything read.
 */
object BusinessAwayMessageLabel {
    /**
     * Packed state for ChatModel.businessAwayState:
     * 0 none, else 1 + namedChats + 1001 * (core +
     * 264 * customWindowDays), where core is
     * (base - 1) + 8 * recipientsCode (at most 263, so
     * the window packs above it and a zero window keeps
     * the slice-506 encoding). Base: 1 set
     * (schedule unknown), 2 offline-only (schedule
     * unknown), 3-5 schedule known (always / outside
     * opening hours / custom), 6-8 the same schedules
     * while offline-only. Schedule codes: 0 unknown,
     * 1 always, 2 outside hours, 3 custom. Recipients
     * code 0 unknown, else 1..32 as in [recipientsCodeOf];
     * namedChats 0 unknown/none named, else 1..1000 with
     * 1000 meaning 1000 or more; customWindowDays 0
     * unknown/not custom, else 1..1000 with 1000 meaning
     * 1000 or more. The cache stores presence,
     * offline-only, schedule, code, count, and window as
     * separate fields, so re-encoding the in-memory state
     * loses nothing persisted.
     */
    fun stateOf(
        hasAwayMessage: Boolean,
        offlineOnly: Boolean,
        scheduleCode: Int = 0,
        recipientsCode: Int = 0,
        namedChats: Int = 0,
        customWindowDays: Int = 0,
    ): Int {
        if (!hasAwayMessage) return 0
        val base =
            when {
                scheduleCode !in 1..3 -> if (offlineOnly) 2 else 1
                else -> scheduleCode + 2 + if (offlineOnly) 3 else 0
            }
        val window = if (scheduleCode == 3) customWindowDays.coerceIn(0, 1000) else 0
        val core = (base - 1) + 8 * recipientsCode.coerceIn(0, 32) + 264 * window
        return 1 + namedChats.coerceIn(0, 1000) + 1001 * core
    }

    /** Schedule code (0 unknown, 1 always, 2 outside hours, 3 custom) from a packed state. */
    fun scheduleCodeOf(businessAwayState: Int): Int {
        if (businessAwayState <= 0) return 0
        val base = ((businessAwayState - 1) / 1001) % 8 + 1
        return if (base in 3..8) (base - 3) % 3 + 1 else 0
    }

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
    fun recipientsCodeOfState(businessAwayState: Int): Int = if (businessAwayState <= 0) 0 else (((businessAwayState - 1) / 1001) % 264 / 8).coerceIn(0, 32)

    /** Spoken custom-window form, or null when unknown/not custom. */
    fun customWindowContentDescription(customWindowDays: Int): String? {
        if (customWindowDays <= 0) return null
        val count = if (customWindowDays >= 1000) "1000+" else customWindowDays.toString()
        return if (customWindowDays == 1) "away message custom window $count day" else "away message custom window $count days"
    }

    /** Spoken named-chat form, or null when none named/unknown. */
    fun namedChatsContentDescription(namedChats: Int): String? {
        if (namedChats <= 0) return null
        val count = if (namedChats >= 1000) "1000+" else namedChats.toString()
        return if (namedChats == 1) "away message names $count specific chat" else "away message names $count specific chats"
    }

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

    /** Spoken form for accessibility, or null when none; the meta suffix derives from it. */
    fun contentDescription(hasBusinessAwayMessage: Boolean): String? = if (hasBusinessAwayMessage) "business away message" else null

    /** Meta-line suffix when the away message is offline-only (slice 497), or null. */
    fun offlineOnlyMetaSuffix(businessAwayOfflineOnly: Boolean): String? = if (businessAwayOfflineOnly) " \u00b7 away message offline only" else null

    /** Spoken schedule form for accessibility, or null when unknown. */
    fun scheduleContentDescription(scheduleCode: Int): String? =
        when (scheduleCode) {
            1 -> "away message always on"
            2 -> "away message outside business hours"
            3 -> "away message on custom schedule"
            else -> null
        }
}
