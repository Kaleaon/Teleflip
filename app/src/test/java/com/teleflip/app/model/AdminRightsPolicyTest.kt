package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminRightsPolicyTest {
    private fun reason(
        status: GroupInfoEditPolicy.SelfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
        promote: Boolean = false,
        supergroup: Boolean = true,
        targetCreator: Boolean = false,
        targetSelf: Boolean = false,
        targetAdmin: Boolean = false,
        canBeEdited: Boolean = true,
    ): String? =
        AdminRightsPolicy.refusalReason(
            selfStatus = status,
            adminCanPromoteMembers = promote,
            isSupergroup = supergroup,
            targetIsCreator = targetCreator,
            targetIsSelf = targetSelf,
            targetIsAdmin = targetAdmin,
            targetCanBeEdited = canBeEdited,
        )

    @Test
    fun creatorAndPromoteAdminMayEditAdmins() {
        assertNull(reason())
        assertNull(
            reason(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                promote = true,
                targetAdmin = true,
                canBeEdited = true,
            ),
        )
    }

    @Test
    fun refusalRulesBlockBasicGroupSelfOwnerUnauthorizedAndUneditableAdmin() {
        assertTrue(reason(supergroup = false)!!.contains("basic groups"))
        assertTrue(reason(targetSelf = true)!!.contains("own"))
        assertTrue(reason(targetCreator = true)!!.contains("owner"))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR, promote = false))
        assertNotNull(reason(status = GroupInfoEditPolicy.SelfStatus.MEMBER, promote = true))
        assertTrue(reason(targetAdmin = true, canBeEdited = false)!!.contains("promoted by another admin"))
    }

    @Test
    fun clampToNeverGrantsRightsCallerLacksAndFiltersByChatKind() {
        val caller =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.POST_MESSAGES, true)

        val requested =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.POST_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PROMOTE_MEMBERS, true)

        val clampedGroup = requested.clampTo(caller, isChannel = false)
        assertTrue(clampedGroup.isGranted(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES))
        assertTrue(clampedGroup.isGranted(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES))
        assertFalse(clampedGroup.isGranted(AdminRightsPolicy.AdminRightKey.POST_MESSAGES))
        assertFalse(clampedGroup.isGranted(AdminRightsPolicy.AdminRightKey.PROMOTE_MEMBERS))

        val clampedChannel = requested.clampTo(caller, isChannel = true)
        assertTrue(clampedChannel.isGranted(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES))
        assertTrue(clampedChannel.isGranted(AdminRightsPolicy.AdminRightKey.POST_MESSAGES))
        assertFalse(clampedChannel.isGranted(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES))
        assertFalse(clampedChannel.isGranted(AdminRightsPolicy.AdminRightKey.PROMOTE_MEMBERS))
    }

    @Test
    fun editableKeysOnlyIncludeCallerRightsForChatKind() {
        val caller =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.POST_MESSAGES, true)

        assertEquals(
            listOf(
                AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES,
                AdminRightsPolicy.AdminRightKey.PIN_MESSAGES,
            ),
            AdminRightsPolicy.editableKeys(caller, isChannel = false),
        )
        assertEquals(
            listOf(
                AdminRightsPolicy.AdminRightKey.POST_MESSAGES,
                AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES,
            ),
            AdminRightsPolicy.editableKeys(caller, isChannel = true),
        )
    }

    @Test
    fun customTitleValidationAndLabels() {
        assertEquals("", AdminRightsPolicy.cleanCustomTitle("   "))
        assertEquals("Moderator", AdminRightsPolicy.cleanCustomTitle("  Moderator  "))
        assertEquals("1234567890123456", AdminRightsPolicy.cleanCustomTitle("1234567890123456"))
        assertNull(AdminRightsPolicy.cleanCustomTitle("12345678901234567"))
        assertEquals("🏷️ Custom title: None...", AdminRightsPolicy.customTitleRowLabel(""))
        assertEquals("🏷️ Custom title: Mod...", AdminRightsPolicy.customTitleRowLabel("Mod"))
        assertEquals("✅ Delete messages", AdminRightsPolicy.rightMenuLabel(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true))
        assertEquals("🚫 Pin messages", AdminRightsPolicy.rightMenuLabel(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, false))
    }
}
