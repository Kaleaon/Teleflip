package com.teleflip.app.calls

import org.junit.Assert.assertEquals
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
}
