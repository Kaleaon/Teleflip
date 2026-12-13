package com.teleflip.app.calls

import org.drinkless.tdlib.TdApi
import java.util.Locale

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

    fun outcomeFor(
        isOutgoing: Boolean,
        discardReason: TdApi.CallDiscardReason?,
        durationSec: Int,
    ): CallOutcome =
        when (discardReason) {
            is TdApi.CallDiscardReasonMissed -> if (isOutgoing) CallOutcome.CANCELLED else CallOutcome.MISSED
            is TdApi.CallDiscardReasonDeclined -> CallOutcome.DECLINED
            is TdApi.CallDiscardReasonDisconnected -> CallOutcome.DISCONNECTED
            is TdApi.CallDiscardReasonHungUp -> CallOutcome.COMPLETED
            else ->
                if (durationSec > 0) {
                    CallOutcome.COMPLETED
                } else if (isOutgoing) {
                    CallOutcome.CANCELLED
                } else {
                    CallOutcome.MISSED
                }
        }

    fun formatDuration(durationSec: Int): String {
        val safeSec = durationSec.coerceAtLeast(0)
        val hours = safeSec / 3600
        val minutes = (safeSec % 3600) / 60
        val seconds = safeSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun historyStatusLabel(
        isOutgoing: Boolean,
        isVideo: Boolean,
        outcome: CallOutcome,
        durationSec: Int,
    ): String {
        val icon = if (isVideo) "📹" else "📞"
        val kind = if (isVideo) "Video Call (audio only)" else "Call"
        val status =
            when (outcome) {
                CallOutcome.MISSED -> "Missed $kind"
                CallOutcome.DECLINED -> "Declined $kind"
                CallOutcome.CANCELLED -> if (isOutgoing) "Cancelled Outgoing $kind" else "Cancelled $kind"
                CallOutcome.DISCONNECTED ->
                    if (isOutgoing) "Outgoing $kind (Disconnected)" else "Incoming $kind (Disconnected)"
                CallOutcome.COMPLETED -> if (isOutgoing) "Outgoing $kind" else "Incoming $kind"
            }
        val durationSuffix = if (durationSec > 0) " (${formatDuration(durationSec)})" else ""
        return "$icon $status$durationSuffix"
    }

    fun inlineCallMessageText(
        isOutgoing: Boolean,
        isVideo: Boolean,
        discardReason: TdApi.CallDiscardReason?,
        durationSec: Int,
    ): String {
        val outcome = outcomeFor(isOutgoing, discardReason, durationSec)
        return historyStatusLabel(isOutgoing, isVideo, outcome, durationSec)
    }

    fun missedCallNotificationTitle(isVideo: Boolean): String =
        if (isVideo) {
            "📹 Missed Video Call (audio only)"
        } else {
            "📞 Missed Telegram Call"
        }

    fun missedCallNotificationText(
        callerName: String,
        isVideo: Boolean,
    ): String =
        if (isVideo) {
            "Missed video call (audio only) from $callerName"
        } else {
            "Missed call from $callerName"
        }
}
