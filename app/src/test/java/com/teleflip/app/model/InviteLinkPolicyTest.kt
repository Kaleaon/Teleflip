package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteLinkPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
        adminInvite: Boolean = false,
        memberInvite: Boolean = false,
        groupOrChannel: Boolean = true,
    ): String? =
        InviteLinkPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers = adminInvite,
            memberCanInviteUsers = memberInvite,
            isGroupOrChannel = groupOrChannel,
        )

    @Test
    fun creatorInviteAdminAndAllowedMemberMayManageLinks() {
        assertNull(reason())
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminInvite = true,
            ),
        )
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.MEMBER,
                memberInvite = true,
            ),
        )
    }

    @Test
    fun othersAndNonGroupsAreRefused() {
        assertNotNull(
            reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR),
        )
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.MEMBER))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.OTHER))
        assertTrue(reason(groupOrChannel = false)!!.contains("groups and channels"))
    }

    @Test
    fun cleanNameTrimsAndCapsAt32() {
        assertEquals("Den crew", InviteLinkPolicy.cleanName("  Den crew  "))
        assertEquals("", InviteLinkPolicy.cleanName("   "))
        assertNull(InviteLinkPolicy.cleanName("x".repeat(33)))
    }

    @Test
    fun linkLabelShowsNameJoinsAndRequests() {
        val named =
            InviteLinkPolicy.InviteLinkInfo(
                link = "https://t.me/+abc",
                name = "Den crew",
                memberCount = 3,
                memberLimit = 10,
                createsJoinRequest = true,
                pendingJoinRequestCount = 2,
            )
        assertEquals(
            "Den crew • 3/10 joined • join requests • 2 waiting",
            InviteLinkPolicy.linkLabel(named),
        )
        val primary =
            InviteLinkPolicy.InviteLinkInfo(
                link = "https://t.me/+xyz",
                isPrimary = true,
            )
        assertEquals("Primary link • 0 joined", InviteLinkPolicy.linkLabel(primary))
    }

    @Test
    fun revokeTitlesSpellOutTheEffect() {
        val primary =
            InviteLinkPolicy.InviteLinkInfo(link = "l", isPrimary = true)
        assertTrue(
            InviteLinkPolicy.revokeConfirmTitle(primary)
                .contains("new primary link replaces it"),
        )
        val plain = InviteLinkPolicy.InviteLinkInfo(link = "l")
        assertTrue(
            InviteLinkPolicy.revokeConfirmTitle(plain)
                .contains("can no longer join"),
        )
    }

    @Test
    fun canEditBlocksPrimaryLinksOnly() {
        val primary = InviteLinkPolicy.InviteLinkInfo(link = "l", isPrimary = true)
        val secondary = InviteLinkPolicy.InviteLinkInfo(link = "l", isPrimary = false)
        assertFalse(InviteLinkPolicy.canEdit(primary))
        assertTrue(InviteLinkPolicy.canEdit(secondary))
    }

    @Test
    fun memberLimitValidationAndParsingRespectBounds() {
        assertTrue(InviteLinkPolicy.isValidMemberLimit(0))
        assertTrue(InviteLinkPolicy.isValidMemberLimit(1))
        assertTrue(InviteLinkPolicy.isValidMemberLimit(99_999))
        assertFalse(InviteLinkPolicy.isValidMemberLimit(-1))
        assertFalse(InviteLinkPolicy.isValidMemberLimit(100_000))

        assertEquals(0, InviteLinkPolicy.parseMemberLimit(""))
        assertEquals(0, InviteLinkPolicy.parseMemberLimit("   "))
        assertEquals(0, InviteLinkPolicy.parseMemberLimit("0"))
        assertEquals(25, InviteLinkPolicy.parseMemberLimit(" 25 "))
        assertEquals(99_999, InviteLinkPolicy.parseMemberLimit("99999"))
        assertNull(InviteLinkPolicy.parseMemberLimit("-1"))
        assertNull(InviteLinkPolicy.parseMemberLimit("100000"))
        assertNull(InviteLinkPolicy.parseMemberLimit("abc"))
    }

    @Test
    fun effectiveMemberLimitEnforcesMutualExclusionWithApproval() {
        assertEquals(25, InviteLinkPolicy.effectiveMemberLimit(25, createsJoinRequest = false))
        assertEquals(0, InviteLinkPolicy.effectiveMemberLimit(0, createsJoinRequest = false))
        assertEquals(0, InviteLinkPolicy.effectiveMemberLimit(25, createsJoinRequest = true))
        assertEquals(0, InviteLinkPolicy.effectiveMemberLimit(99_999, createsJoinRequest = true))
    }

    @Test
    fun expirationTimestampAndCustomDaysCalculation() {
        val now = 1_750_000_000L
        assertEquals(0, InviteLinkPolicy.expirationTimestamp(0L, now))
        assertEquals(0, InviteLinkPolicy.expirationTimestamp(-100L, now))
        assertEquals(
            1_750_003_600,
            InviteLinkPolicy.expirationTimestamp(InviteLinkPolicy.SECONDS_PER_HOUR, now),
        )
        assertEquals(
            1_750_086_400,
            InviteLinkPolicy.expirationTimestamp(InviteLinkPolicy.SECONDS_PER_DAY, now),
        )
        assertEquals(
            1_750_604_800,
            InviteLinkPolicy.expirationTimestamp(InviteLinkPolicy.SECONDS_PER_WEEK, now),
        )
        assertEquals(
            Int.MAX_VALUE,
            InviteLinkPolicy.expirationTimestamp(Long.MAX_VALUE / 4, now),
        )

        assertEquals(1, InviteLinkPolicy.parseCustomExpirationDays("1"))
        assertEquals(14, InviteLinkPolicy.parseCustomExpirationDays(" 14 "))
        assertEquals(
            InviteLinkPolicy.MAX_EXPIRATION_DAYS,
            InviteLinkPolicy.parseCustomExpirationDays(InviteLinkPolicy.MAX_EXPIRATION_DAYS.toString()),
        )
        assertNull(InviteLinkPolicy.parseCustomExpirationDays("0"))
        assertNull(InviteLinkPolicy.parseCustomExpirationDays("-5"))
        assertNull(InviteLinkPolicy.parseCustomExpirationDays("3651"))
        assertNull(InviteLinkPolicy.parseCustomExpirationDays(""))
        assertNull(InviteLinkPolicy.parseCustomExpirationDays("two"))
    }
}
