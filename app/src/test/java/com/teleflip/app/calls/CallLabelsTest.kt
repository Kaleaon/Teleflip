package com.teleflip.app.calls

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLabelsTest {
    @Test
    fun voiceCallWordingUnchanged() {
        assertEquals("📞 Incoming Telegram Call", CallLabels.incomingTitle(isVideo = false))
        assertEquals("Calling...", CallLabels.pendingStatus(isOutgoing = true, isVideo = false))
        assertEquals(
            "Incoming Telegram Call...",
            CallLabels.pendingStatus(isOutgoing = false, isVideo = false),
        )
        assertEquals("In Call • 01:23", CallLabels.inCallStatus(isVideo = false, durationLabel = "01:23"))
    }

    @Test
    fun videoCallSaysAudioOnly() {
        assertEquals("📹 Incoming Video Call (audio only)", CallLabels.incomingTitle(isVideo = true))
        assertEquals(
            "Incoming Video Call (audio only)...",
            CallLabels.pendingStatus(isOutgoing = false, isVideo = true),
        )
        assertEquals(
            "Calling (video, audio only)...",
            CallLabels.pendingStatus(isOutgoing = true, isVideo = true),
        )
        assertEquals(
            "In Call (audio only) • 01:23",
            CallLabels.inCallStatus(isVideo = true, durationLabel = "01:23"),
        )
    }

    @Test
    fun outcomeForMapsAllDiscardReasons() {
        assertEquals(
            CallOutcome.MISSED,
            CallLabels.outcomeFor(isOutgoing = false, discardReason = TdApi.CallDiscardReasonMissed(), durationSec = 0),
        )
        assertEquals(
            CallOutcome.CANCELLED,
            CallLabels.outcomeFor(isOutgoing = true, discardReason = TdApi.CallDiscardReasonMissed(), durationSec = 0),
        )
        assertEquals(
            CallOutcome.DECLINED,
            CallLabels.outcomeFor(isOutgoing = false, discardReason = TdApi.CallDiscardReasonDeclined(), durationSec = 0),
        )
        assertEquals(
            CallOutcome.DISCONNECTED,
            CallLabels.outcomeFor(isOutgoing = true, discardReason = TdApi.CallDiscardReasonDisconnected(), durationSec = 12),
        )
        assertEquals(
            CallOutcome.COMPLETED,
            CallLabels.outcomeFor(isOutgoing = false, discardReason = TdApi.CallDiscardReasonHungUp(), durationSec = 65),
        )
        assertEquals(
            CallOutcome.COMPLETED,
            CallLabels.outcomeFor(isOutgoing = true, discardReason = TdApi.CallDiscardReasonEmpty(), durationSec = 30),
        )
    }

    @Test
    fun inlineCallMessageTextShowsDirectionOutcomeAndAudioOnlyVideo() {
        assertEquals(
            "📞 Incoming Call (1:05)",
            CallLabels.inlineCallMessageText(
                isOutgoing = false,
                isVideo = false,
                discardReason = TdApi.CallDiscardReasonHungUp(),
                durationSec = 65,
            ),
        )
        assertEquals(
            "📞 Outgoing Call (0:45)",
            CallLabels.inlineCallMessageText(
                isOutgoing = true,
                isVideo = false,
                discardReason = TdApi.CallDiscardReasonHungUp(),
                durationSec = 45,
            ),
        )
        assertEquals(
            "📞 Missed Call",
            CallLabels.inlineCallMessageText(
                isOutgoing = false,
                isVideo = false,
                discardReason = TdApi.CallDiscardReasonMissed(),
                durationSec = 0,
            ),
        )
        assertEquals(
            "📞 Declined Call",
            CallLabels.inlineCallMessageText(
                isOutgoing = false,
                isVideo = false,
                discardReason = TdApi.CallDiscardReasonDeclined(),
                durationSec = 0,
            ),
        )
        val videoMissed =
            CallLabels.inlineCallMessageText(
                isOutgoing = false,
                isVideo = true,
                discardReason = TdApi.CallDiscardReasonMissed(),
                durationSec = 0,
            )
        assertEquals("📹 Missed Video Call (audio only)", videoMissed)
        assertTrue(CallLabels.missedCallNotificationTitle(isVideo = true).contains("audio only"))
        assertTrue(CallLabels.missedCallNotificationText("Alice", isVideo = true).contains("audio only"))
        assertEquals("📞 Missed Telegram Call", CallLabels.missedCallNotificationTitle(isVideo = false))
        assertEquals("Missed call from Alice", CallLabels.missedCallNotificationText("Alice", isVideo = false))
    }

    @Test
    fun formatDurationHandlesSecondsMinutesAndHours() {
        assertEquals("0:00", CallLabels.formatDuration(0))
        assertEquals("0:45", CallLabels.formatDuration(45))
        assertEquals("1:23", CallLabels.formatDuration(83))
        assertEquals("1:01:05", CallLabels.formatDuration(3665))
    }

    @Test
    fun paginationMergeDeduplicatesByMessageIdAndPreservesOrder() {
        val e1 = sampleEntry(101L, "Alice")
        val e2 = sampleEntry(102L, "Bob")
        val e3 = sampleEntry(103L, "Carol")
        val merged = CallLogPagination.mergePage(listOf(e1, e2), listOf(e2, e3))
        assertEquals(listOf(101L, 102L, 103L), merged.map { it.messageId })
    }

    private fun sampleEntry(
        id: Long,
        name: String,
    ) = CallLogEntry(
        messageId = id,
        chatId = id,
        userId = id,
        peerName = name,
        avatarLetters = name.take(2).uppercase(),
        avatarFilePath = null,
        isOutgoing = false,
        isVideo = false,
        outcome = CallOutcome.MISSED,
        durationSec = 0,
        dateSec = 1000,
        timeLabel = "12:00",
    )
}
