package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasProfileAudio: Boolean): UiText? = if (hasProfileAudio) UiText.resource(R.string.label_profile_audio_profile_audio) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasProfileAudio: Boolean): UiText? = if (hasProfileAudio) UiText.resource(R.string.label_profile_audio_profile_audio_2) else null
}
