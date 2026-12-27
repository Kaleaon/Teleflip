package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberJoinedLabelTest {
    @Test
    fun knownJoinedDateShowsLabelAndTitleSuffix() {
        val epoch = 1_700_000_000
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(epoch * 1000L))
        assertEquals("joined $date", MemberJoinedLabel.joinedLabel(epoch).resolveForTest())
        assertEquals(" (joined $date)", MemberJoinedLabel.titleSuffix(epoch).resolveForTest())
    }

    @Test
    fun unknownJoinedDateRendersNothing() {
        assertNull(MemberJoinedLabel.joinedLabel(0).resolveForTest())
        assertNull(MemberJoinedLabel.titleSuffix(0).resolveForTest())
        assertNull(MemberJoinedLabel.joinedLabel(-5).resolveForTest())
        assertNull(MemberJoinedLabel.titleSuffix(-5).resolveForTest())
    }

    @Test
    fun groupMemberDefaultsToUnknownJoinedDate() {
        val member = GroupMember(userId = 7, name = "Ada")
        assertEquals(0, member.joinedChatDate)
        val dated = member.copy(joinedChatDate = 1_700_000_000)
        assertTrue(MemberJoinedLabel.titleSuffix(dated.joinedChatDate).resolveForTest()!!.startsWith(" (joined "))
    }
}
