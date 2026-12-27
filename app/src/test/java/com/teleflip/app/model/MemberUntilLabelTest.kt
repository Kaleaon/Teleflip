package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberUntilLabelTest {
    @Test
    fun endingMembershipShowsCountdownSuffixAndSpokenHint() {
        val status = TdApi.ChatMemberStatusMember().apply { memberUntilDate = 2000000000 }
        assertEquals(2000000000, MemberUntilLabel.untilOf(status))
        assertEquals(
            " · your membership ends in 2 days",
            MemberUntilLabel.metaSuffix(2000000000, nowSeconds = 2000000000L - 2L * 86400L).resolveForTest(),
        )
        assertEquals(
            "your membership ends in 1 hour",
            MemberUntilLabel.contentDescription(2000000000, nowSeconds = 2000000000L - 3600L).resolveForTest(),
        )
    }

    @Test
    fun absentPermanentOrPastRendersNothing() {
        assertEquals(0, MemberUntilLabel.untilOf(null))
        assertEquals(0, MemberUntilLabel.untilOf(TdApi.ChatMemberStatusMember()))
        assertEquals(0, MemberUntilLabel.untilOf(TdApi.ChatMemberStatusCreator()))
        assertNull(MemberUntilLabel.metaSuffix(0, nowSeconds = 2000000000L).resolveForTest())
        assertNull(MemberUntilLabel.contentDescription(1999999999, nowSeconds = 2000000000L).resolveForTest())
    }
}
