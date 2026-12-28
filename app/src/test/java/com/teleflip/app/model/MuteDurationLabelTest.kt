package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuteDurationLabelTest {
    @Test
    fun noneDefaultOrExpiredRendersNothing() {
        val now = 1_700_000_000L
        assertEquals(0L, MuteDurationLabel.untilEpochSeconds(null, now))
        val settings = TdApi.ChatNotificationSettings()
        settings.useDefaultMuteFor = true
        settings.muteFor = 3600
        assertEquals(0L, MuteDurationLabel.untilEpochSeconds(settings, now))
        settings.useDefaultMuteFor = false
        settings.muteFor = 0
        assertEquals(0L, MuteDurationLabel.untilEpochSeconds(settings, now))
        assertNull(MuteDurationLabel.metaSuffix(0L, now).resolveForTest())
        assertNull(MuteDurationLabel.metaSuffix(now - 1L, now).resolveForTest())
        assertNull(MuteDurationLabel.contentDescription(now, now).resolveForTest())
    }

    @Test
    fun customMuteRendersRemainingAndIndefinite() {
        val now = 1_700_000_000L
        val settings = TdApi.ChatNotificationSettings()
        settings.useDefaultMuteFor = false
        settings.muteFor = 8 * 3600
        val until = MuteDurationLabel.untilEpochSeconds(settings, now)
        assertEquals(now + 8L * 3600L, until)
        assertEquals(" · muted for 8 hours", MuteDurationLabel.metaSuffix(until, now).resolveForTest())
        assertEquals(
            "notifications muted for 8 hours",
            MuteDurationLabel.contentDescription(until, now).resolveForTest(),
        )
        assertEquals(
            " · muted indefinitely",
            MuteDurationLabel.metaSuffix(now + 365L * 86400L, now).resolveForTest(),
        )
        assertEquals(
            " · muted for 2 days",
            MuteDurationLabel.metaSuffix(now + 47L * 3600L, now).resolveForTest(),
        )
    }
}
