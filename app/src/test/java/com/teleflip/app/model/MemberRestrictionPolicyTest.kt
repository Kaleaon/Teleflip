package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberRestrictionPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
        restrict: Boolean = false,
        supergroup: Boolean = true,
        channel: Boolean = false,
        targetCreator: Boolean = false,
        targetSelf: Boolean = false,
    ): String? =
        MemberRestrictionPolicy.refusalReason(
            selfStatus = status,
            adminCanRestrictMembers = restrict,
            isSupergroup = supergroup,
            isChannel = channel,
            targetIsCreator = targetCreator,
            targetIsSelf = targetSelf,
        )

    @Test
    fun creatorAndRestrictAdminMayRestrictInSupergroup() {
        assertNull(reason())
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                restrict = true,
            ),
        )
    }

    @Test
    fun basicGroupsChannelsSelfOwnerAndUnauthorizedAreRefused() {
        assertTrue(reason(supergroup = false)!!.contains("basic groups"))
        assertTrue(reason(channel = true)!!.contains("channels"))
        assertTrue(reason(targetSelf = true)!!.contains("yourself"))
        assertTrue(reason(targetCreator = true)!!.contains("owner"))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR, restrict = false))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.MEMBER, restrict = true))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.OTHER, restrict = true))
    }

    @Test
    fun expiryTimestampComputesExpectedUnixSeconds() {
        val now = 1_700_000_000L
        assertEquals(1_700_003_600, MemberRestrictionPolicy.expiryTimestamp(ModerationDuration.ONE_HOUR, now))
        assertEquals(1_700_086_400, MemberRestrictionPolicy.expiryTimestamp(ModerationDuration.ONE_DAY, now))
        assertEquals(1_700_604_800, MemberRestrictionPolicy.expiryTimestamp(ModerationDuration.SEVEN_DAYS, now))
        assertEquals(0, MemberRestrictionPolicy.expiryTimestamp(ModerationDuration.FOREVER, now))
    }

    @Test
    fun restrictedUntilLabelFormatsForeverAndDated() {
        assertEquals("restricted forever", MemberRestrictionPolicy.restrictedUntilLabel(0))
        assertEquals("restricted forever", MemberRestrictionPolicy.restrictedUntilLabel(-5))
        val dated = MemberRestrictionPolicy.restrictedUntilLabel(1_798_761_600)
        assertTrue(dated.startsWith("restricted until 20"))
    }

    @Test
    fun durationLabelsAndMuteAllPermissions() {
        assertEquals("✅ 1 day", MemberRestrictionPolicy.durationMenuLabel(ModerationDuration.ONE_DAY, ModerationDuration.ONE_DAY))
        assertEquals("⏱️ 7 days", MemberRestrictionPolicy.durationMenuLabel(ModerationDuration.SEVEN_DAYS, ModerationDuration.ONE_DAY))
        assertEquals("⏱️ Duration: 1 day...", MemberRestrictionPolicy.durationRowLabel(ModerationDuration.ONE_DAY, 0))
        assertEquals("⏱️ Duration: Forever...", MemberRestrictionPolicy.durationRowLabel(null, 0))
        assertTrue(MemberRestrictionPolicy.durationRowLabel(null, 1_798_761_600).startsWith("⏱️ Duration: until 20"))

        val muted = MemberRestrictionPolicy.allMutedPermissions()
        GroupInfoEditPolicy.PermissionKey.values().forEach { key ->
            assertFalse(muted.isAllowed(key))
        }
    }

    @Test
    fun timedBanMenuLabelsCoverPresetsAndPermanent() {
        assertEquals("⏱️ Ban for 1 hour", MemberBanPolicy.timedBanMenuLabel(ModerationDuration.ONE_HOUR))
        assertEquals("⏱️ Ban for 1 day", MemberBanPolicy.timedBanMenuLabel(ModerationDuration.ONE_DAY))
        assertEquals("⏱️ Ban for 7 days", MemberBanPolicy.timedBanMenuLabel(ModerationDuration.SEVEN_DAYS))
        assertEquals("⛔ Ban permanently", MemberBanPolicy.timedBanMenuLabel(ModerationDuration.FOREVER))
    }
}
