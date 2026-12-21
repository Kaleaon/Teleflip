package com.teleflip.app.model

/**
 * Display label for a business
 * greeting message (slice 476).
 * TDLib carries it on
 * `TdApi.UserFullInfo.businessInfo`
 * (`greetingMessageSettings`, a
 * BusinessGreetingMessageSettings
 * with a shortcut, recipients, and
 * an inactivity window); only the
 * presence of business info (slice
 * 396), of a start page (slice 473),
 * of opening hours (slice 474), and
 * of a location (slice 475) were
 * folded, so a business that greets
 * new chats automatically looked
 * exactly like one that does not,
 * and a flip-phone user had no cue
 * before opening the chat. The
 * model stores only whether a
 * greeting message is set (slice
 * 476) and, since slice 498, its
 * inactivity window in days, packed
 * into the same slot. Slice 503
 * also folds the recipients kind
 * (existing / new chats, contacts /
 * non-contacts, or those groups
 * excluded): presence and
 * inactivity never said who the
 * greeting actually goes to, so one
 * aimed only at new chats looked
 * like one sent to everyone. Slice
 * 505 also folds how many specific
 * chats the recipients name (the
 * selected plus excluded chat lists):
 * the kind alone never said whether
 * any individual chat was named at
 * all. The message and the recipient
 * chat ids are never stored. Display
 * only; rendering it never marks
 * anything read.
 */
object BusinessGreetingLabel {
    /**
     * Packed state for ChatModel.businessGreetingState:
     * 0 none, else 1 + (inactivityDays * 33 + recipientsCode)
     * * 1001 + namedChats (slice 505; recipients code 0
     * unknown, else 1..32 as in [recipientsCodeOf];
     * namedChats 0 unknown/none named, else 1..1000 with
     * 1000 meaning 1000 or more). The cache stores presence,
     * days, code, and count as separate fields, so
     * re-encoding the in-memory state loses nothing
     * persisted.
     */
    fun stateOf(
        hasBusinessGreetingMessage: Boolean,
        inactivityDays: Int,
        recipientsCode: Int = 0,
        namedChats: Int = 0,
    ): Int =
        if (!hasBusinessGreetingMessage) {
            0
        } else {
            1 + (inactivityDays.coerceIn(0, 36_500) * 33 + recipientsCode.coerceIn(0, 32)) * 1001 + namedChats.coerceIn(0, 1000)
        }

    /** Inactivity window in days from a packed state, 0 when unknown/none. */
    fun inactivityDaysOf(businessGreetingState: Int): Int = if (businessGreetingState <= 0) 0 else (businessGreetingState - 1) / 1001 / 33

    /**
     * Recipients code (slice 503): 0 unknown, else mask + 1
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

    /** Recipients code from a packed state, 0 when unknown/none. */
    fun recipientsCodeOfState(businessGreetingState: Int): Int = if (businessGreetingState <= 0) 0 else (businessGreetingState - 1) / 1001 % 33

    /** Spoken named-chat form, or null when none named/unknown. */
    fun namedChatsContentDescription(namedChats: Int): String? {
        if (namedChats <= 0) return null
        val count = if (namedChats >= 1000) "1000+" else namedChats.toString()
        return if (namedChats == 1) "business greeting names $count specific chat" else "business greeting names $count specific chats"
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
        return if (mask and 16 != 0) "greeting except $who" else "greeting for $who"
    }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) " · business greeting" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) "business greeting" else null

    /** Meta-line inactivity suffix, or null when unknown. */
    fun inactivityMetaSuffix(inactivityDays: Int): String? = if (inactivityDays > 0) " · greeting after ${inactivityDays}d inactive" else null

    /** Spoken inactivity form, or null when unknown. */
    fun inactivityContentDescription(inactivityDays: Int): String? = if (inactivityDays > 0) "business greeting after $inactivityDays days inactive" else null
}
