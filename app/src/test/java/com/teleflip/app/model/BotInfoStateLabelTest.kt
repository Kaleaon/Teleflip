package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BotInfoStateLabelTest {
    @Test
    fun maskRoundTripsEachFlag() {
        assertEquals(0, BotInfoStateLabel.stateOf(false, false, false, false, false))
        assertEquals(31, BotInfoStateLabel.stateOf(true, true, true, true, true))
        val state = BotInfoStateLabel.stateOf(true, false, true, false, true)
        assertTrue(BotInfoStateLabel.hasMediaPreviewsOf(state))
        assertFalse(BotInfoStateLabel.canManageEmojiStatusOf(state))
        assertTrue(BotInfoStateLabel.hasMenuButtonOf(state))
        assertFalse(BotInfoStateLabel.hasAffiliateProgramOf(state))
        assertTrue(BotInfoStateLabel.canVerifyAccountsOf(state))
    }

    @Test
    fun zeroStateHasNoFlags() {
        assertFalse(BotInfoStateLabel.hasMediaPreviewsOf(0))
        assertFalse(BotInfoStateLabel.canManageEmojiStatusOf(0))
        assertFalse(BotInfoStateLabel.hasMenuButtonOf(0))
        assertFalse(BotInfoStateLabel.hasAffiliateProgramOf(0))
        assertFalse(BotInfoStateLabel.canVerifyAccountsOf(0))
    }
}
