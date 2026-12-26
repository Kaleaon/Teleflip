package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasUserNote: Boolean): UiText? = if (hasUserNote) UiText.resource(R.string.label_user_note_you_have_a_note) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(hasUserNote: Boolean): UiText? = if (hasUserNote) UiText.resource(R.string.label_user_note_you_have_a_note_on) else null
}
