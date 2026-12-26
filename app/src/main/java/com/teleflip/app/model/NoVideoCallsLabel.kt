package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner who does not support
 * video calls (slice 393).
 * TdApi.UserFullInfo
 * .supportsVideoCalls was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner who can be called by
 * voice but not video looked
 * exactly like one who supports
 * video. Stored inverted as
 * noVideoCalls, so video-capable
 * or unknown renders nothing and
 * nobody is falsely marked; bots
 * and cannot-be-called partners
 * are suppressed at display so
 * the tags never double up.
 * Display only; rendering it
 * never marks anything read or
 * places a call.
 */
object NoVideoCallsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(noVideoCalls: Boolean): UiText? = if (noVideoCalls) UiText.resource(R.string.label_no_video_calls_no_video_calls) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(noVideoCalls: Boolean): UiText? = if (noVideoCalls) UiText.resource(R.string.label_no_video_calls_no_video_calls_2) else null
}
