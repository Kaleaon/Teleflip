package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner who restricts voice and
 * video-note messages (slice 386).
 * TdApi.UserFullInfo
 * .hasRestrictedVoiceAndVideoNote
 * Messages was dropped everywhere:
 * the FullInfo update only extracted
 * a few flags, so a partner who
 * restricts voice notes looked
 * exactly like one who does not, and
 * a voice-first flip-phone user had
 * no cue before recording. Positive-
 * only -- unrestricted or unknown
 * renders nothing, so no chat is
 * falsely marked. Display only;
 * rendering it never marks anything
 * read or changes the restriction.
 */
object RestrictedVoiceNotesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(voiceNotesRestricted: Boolean): UiText? =
        if (voiceNotesRestricted) {
            UiText.resource(R.string.label_restricted_voice_notes_voice_notes_restricted)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(voiceNotesRestricted: Boolean): UiText? =
        if (voiceNotesRestricted) {
            UiText.resource(R.string.label_restricted_voice_notes_voice_and_video_notes_restricted)
        } else {
            null
        }
}
