package com.teleflip.app.model

/**
 * Display label for a user you have a
 * private note on (slice 467).
 * TdApi.UserFullInfo.note was dropped
 * everywhere: the UpdateUserFullInfo
 * fold never read it, so a contact you
 * had written a note about looked
 * exactly like one you had not, and the
 * note was undiscoverable from the
 * chat list or profile. Presence only:
 * the note text itself is never stored,
 * shown, or fetched here. Positive-only
 * -- no note, a blank note, or unknown
 * renders nothing. Display only;
 * rendering it never marks anything
 * read and never edits the note.
 */
object UserNoteLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasUserNote: Boolean): String? = if (hasUserNote) " · you have a note" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(hasUserNote: Boolean): String? = if (hasUserNote) "you have a note on this contact" else null
}
