package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who has profile audio
 * (slice 394).
 * TdApi.UserFullInfo
 * .firstProfileAudio was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner with a profile audio
 * track looked exactly like one
 * without. Stored positive-only
 * as hasProfileAudio, so unknown
 * or no audio renders nothing and
 * nobody is falsely marked.
 * Display only; rendering it
 * never marks anything read or
 * plays the audio.
 */
object ProfileAudioLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasProfileAudio: Boolean): String? = if (hasProfileAudio) " · profile audio" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasProfileAudio: Boolean): String? = if (hasProfileAudio) "profile audio" else null
}
