package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SenderBoostLabelTest {
    @Test
    fun unboostedSenderRendersNothing() {
        assertNull(SenderBoostLabel.metaSuffix(0).resolveForTest())
        assertNull(SenderBoostLabel.contentDescription(0).resolveForTest())
        assertNull(SenderBoostLabel.metaSuffix(-2).resolveForTest())
    }

    @Test
    fun boostedSenderRendersOnMetaLineAndSpokenForm() {
        assertEquals(" · 🚀 3", SenderBoostLabel.metaSuffix(3).resolveForTest())
        assertEquals(
            "sender boosted this chat 3 times",
            SenderBoostLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun singleBoostIsSingular() {
        assertEquals(" · 🚀 1", SenderBoostLabel.metaSuffix(1).resolveForTest())
        assertEquals(
            "sender boosted this chat 1 time",
            SenderBoostLabel.contentDescription(1).resolveForTest(),
        )
    }
}
