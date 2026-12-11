package com.teleflip.app.model

import org.junit.Assert.assertEquals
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
}
