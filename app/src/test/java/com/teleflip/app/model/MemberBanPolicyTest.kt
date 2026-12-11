package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberBanPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
        restrict: Boolean = false,
        supergroup: Boolean = true,
        targetCreator: Boolean = false,
        targetSelf: Boolean = false,
    ): String? =
        MemberBanPolicy.refusalReason(
            selfStatus = status,
            adminCanRestrictMembers = restrict,
            isSupergroup = supergroup,
            targetIsCreator = targetCreator,
            targetIsSelf = targetSelf,
        )

    @Test
    fun creatorAndRestrictAdminMayBan() {
        assertNull(reason())
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                restrict = true,
            ),
        )
    }

    @Test
    fun adminWithoutRestrictRightAndMembersAreRefused() {
        assertNotNull(
            reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR),
        )
        assertNotNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.MEMBER,
                restrict = true,
            ),
        )
        assertNotNull(
            reason(status = GroupInfoEditPolicy.SelfStatus.OTHER),
        )
    }

    @Test
    fun basicGroupsOwnerAndSelfAreRefused() {
        assertTrue(reason(supergroup = false)!!.contains("supergroups"))
        assertTrue(reason(targetCreator = true)!!.contains("owner"))
        assertTrue(reason(targetSelf = true)!!.contains("yourself"))
    }

    @Test
    fun bannedUntilLabelForeverAndDated() {
        assertEquals("banned forever", MemberBanPolicy.bannedUntilLabel(0))
        // 2027-01-01T00:00:00Z; the label is local-time formatted,
        // so only the shape is pinned here.
        val label = MemberBanPolicy.bannedUntilLabel(1798761600)
        assertTrue(label.startsWith("banned until 20"))
    }

    @Test
    fun confirmTitlesSpellOutTheEffect() {
        assertTrue(
            MemberBanPolicy.banConfirmTitle("Sam", "Den")
                .contains("cannot rejoin until unbanned"),
        )
        assertTrue(
            MemberBanPolicy.unbanConfirmTitle("Sam", "Den")
                .contains("not added back"),
        )
    }
}
