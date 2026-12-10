package com.teleflip.app.calls

/**
 * Honest call wording (parity queue B1). TeleFlip's call transport is
 * audio-only, so an incoming video call is answered as audio: the UI
 * and notification must say so instead of presenting it as a plain
 * voice call. Pure so the wording is unit-tested off-device.
 */
object CallLabels {
    fun incomingTitle(isVideo: Boolean): String =
        if (isVideo) {
            "📹 Incoming Video Call (audio only)"
        } else {
            "📞 Incoming Telegram Call"
        }

    fun pendingStatus(
        isOutgoing: Boolean,
        isVideo: Boolean,
    ): String =
        when {
            isOutgoing && isVideo -> "Calling (video, audio only)..."
            isOutgoing -> "Calling..."
            isVideo -> "Incoming Video Call (audio only)..."
            else -> "Incoming Telegram Call..."
        }

    fun inCallStatus(
        isVideo: Boolean,
        durationLabel: String,
    ): String =
        if (isVideo) {
            "In Call (audio only) • $durationLabel"
        } else {
            "In Call • $durationLabel"
        }
}
