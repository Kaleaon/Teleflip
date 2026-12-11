package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JoinRequestPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
        adminInvite: Boolean = false,
        groupOrChannel: Boolean = true,
    ): String? =
        JoinRequestPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers = adminInvite,
            isGroupOrChannel = groupOrChannel,
        )

    @Test
    fun creatorAndInviteAdminMayHandleRequests() {
        assertNull(reason())
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminInvite = true,
            ),
        )
    }

    @Test
    fun membersOthersAndNonGroupsAreRefused() {
        assertNotNull(
            reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR),
        )
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.MEMBER))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.OTHER))
        assertTrue(reason(groupOrChannel = false)!!.contains("groups and channels"))
    }

    @Test
    fun displayNameFallsBackThroughUsername() {
        assertEquals(
            "Den Fox",
            JoinRequestPolicy.displayName(
                JoinRequestPolicy.RequestInfo(1, name = "Den Fox", username = "denfox"),
            ),
        )
        assertEquals(
            "@denfox",
            JoinRequestPolicy.displayName(
                JoinRequestPolicy.RequestInfo(1, username = "denfox"),
            ),
        )
        assertEquals(
            "Telegram user",
            JoinRequestPolicy.displayName(JoinRequestPolicy.RequestInfo(1)),
        )
    }

    @Test
    fun requestLabelShowsWhoWhenAndBio() {
        val info =
            JoinRequestPolicy.RequestInfo(
                userId = 7,
                name = "Den Fox",
                username = "denfox",
                bio = "  here   for the den  ",
                date = 1767225600,
            )
        val label = JoinRequestPolicy.requestLabel(info)
        assertTrue(label.startsWith("Den Fox • @denfox • asked 2026-"))
        assertTrue(label.endsWith("here for the den"))
        val longBio =
            JoinRequestPolicy.RequestInfo(userId = 7, name = "Den", bio = "x".repeat(80))
        assertTrue(JoinRequestPolicy.requestLabel(longBio).endsWith("..."))
    }

    @Test
    fun confirmTitlesSpellOutTheEffect() {
        val info = JoinRequestPolicy.RequestInfo(7, name = "Den Fox")
        assertTrue(
            JoinRequestPolicy.approveConfirmTitle(info, "The Den")
                .contains("join The Den right away"),
        )
        assertTrue(
            JoinRequestPolicy.declineConfirmTitle(info, "The Den")
                .contains("can ask again later"),
        )
        assertTrue(
            JoinRequestPolicy.processAllConfirmTitle(3, true, "The Den")
                .contains("Approve all 3 people"),
        )
        assertTrue(
            JoinRequestPolicy.processAllConfirmTitle(1, false, "The Den")
                .contains("Decline all 1 person"),
        )
    }
}
