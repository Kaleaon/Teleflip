package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollVoteRestrictionLabelTest {
    @Test
    fun allowedPollRendersNothing() {
        assertEquals("", PollVoteRestrictionLabel.encode(null))
        assertNull(PollVoteRestrictionLabel.badgeSuffix("").resolveForTest())
        assertNull(PollVoteRestrictionLabel.contentDescription("").resolveForTest())
    }

    @Test
    fun countryRestrictionIsNamed() {
        val encoded =
            PollVoteRestrictionLabel.encode(
                TdApi.PollVoteRestrictionReasonCountryRestricted("US"),
            )
        assertEquals("country:US", encoded)
        assertEquals(
            " · Can't vote in US",
            PollVoteRestrictionLabel.badgeSuffix(encoded).resolveForTest(),
        )
        assertEquals(
            "can't vote in us",
            PollVoteRestrictionLabel.contentDescription(encoded).resolveForTest(),
        )
    }

    @Test
    fun membershipAndOtherRestrictionsAreNamed() {
        assertEquals(
            "membership",
            PollVoteRestrictionLabel.encode(
                TdApi.PollVoteRestrictionReasonMembershipRequired(42L),
            ),
        )
        assertEquals(
            " · Can't vote: join required",
            PollVoteRestrictionLabel.badgeSuffix("membership").resolveForTest(),
        )
        assertEquals(
            "other",
            PollVoteRestrictionLabel.encode(
                TdApi.PollVoteRestrictionReasonOther(),
            ),
        )
        assertEquals(
            " · Can't vote",
            PollVoteRestrictionLabel.badgeSuffix("other").resolveForTest(),
        )
    }
}
