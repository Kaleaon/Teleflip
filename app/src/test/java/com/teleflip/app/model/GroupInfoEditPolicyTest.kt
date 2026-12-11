package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupInfoEditPolicyTest {
    @Test
    fun creatorAlwaysEditsAdminNeedsTheRight() {
        assertTrue(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                memberCanChangeInfo = false,
            ),
        )
        assertTrue(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = true,
                memberCanChangeInfo = false,
            ),
        )
        assertFalse(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                memberCanChangeInfo = true,
            ),
        )
    }

    @Test
    fun memberEditsOnlyWhenChatPermissionsAllow() {
        assertTrue(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.MEMBER,
                adminCanChangeInfo = false,
                memberCanChangeInfo = true,
            ),
        )
        assertFalse(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.MEMBER,
                adminCanChangeInfo = true,
                memberCanChangeInfo = false,
            ),
        )
        assertFalse(
            GroupInfoEditPolicy.canEdit(
                GroupInfoEditPolicy.SelfStatus.OTHER,
                adminCanChangeInfo = true,
                memberCanChangeInfo = true,
            ),
        )
    }

    @Test
    fun titleMustBeNonBlankAndWithinCap() {
        assertEquals("New name", GroupInfoEditPolicy.cleanTitle("  New name  "))
        assertNull(GroupInfoEditPolicy.cleanTitle("   "))
        assertNull(GroupInfoEditPolicy.cleanTitle("x".repeat(256)))
        assertEquals(255, GroupInfoEditPolicy.cleanTitle("x".repeat(255))?.length)
    }

    @Test
    fun descriptionMayClearButNotOverflow() {
        assertEquals("", GroupInfoEditPolicy.cleanDescription("  "))
        assertEquals("About us", GroupInfoEditPolicy.cleanDescription(" About us "))
        assertNull(GroupInfoEditPolicy.cleanDescription("x".repeat(256)))
    }

    @Test
    fun photoLabelDistinguishesSetFromChange() {
        assertEquals(
            "🖼️ Set Photo...",
            GroupInfoEditPolicy.photoMenuLabel(hasPhoto = false),
        )
        assertEquals(
            "🖼️ Change Photo...",
            GroupInfoEditPolicy.photoMenuLabel(hasPhoto = true),
        )
        assertFalse(
            GroupInfoEditPolicy.Info("T", "", canEdit = true).hasPhoto,
        )
    }

    @Test
    fun menuLabelNamesTheChatKind() {
        assertEquals("✏️ Edit Group Info...", GroupInfoEditPolicy.menuLabel(isChannel = false))
        assertEquals("✏️ Edit Channel Info...", GroupInfoEditPolicy.menuLabel(isChannel = true))
    }

    @Test
    fun memberPermissionsNeedRestrictRightAndNeverApplyToChannels() {
        val creator = GroupInfoEditPolicy.SelfStatus.CREATOR
        val admin = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
        val member = GroupInfoEditPolicy.SelfStatus.MEMBER
        assertTrue(GroupInfoEditPolicy.canManagePermissions(creator, false, isChannel = false))
        assertTrue(GroupInfoEditPolicy.canManagePermissions(admin, true, isChannel = false))
        assertFalse(GroupInfoEditPolicy.canManagePermissions(admin, false, isChannel = false))
        assertFalse(GroupInfoEditPolicy.canManagePermissions(member, true, isChannel = false))
        assertFalse(GroupInfoEditPolicy.canManagePermissions(creator, true, isChannel = true))
        assertFalse(
            GroupInfoEditPolicy.Info("T", "", canEdit = true).canManagePermissions,
        )
    }

    @Test
    fun togglingOnePermissionLeavesTheRestUntouched() {
        val before =
            GroupInfoEditPolicy.MemberPermissions(List(16) { false })
                .withPermission(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES, true)
                .withPermission(GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS, true)
                .withPermission(GroupInfoEditPolicy.PermissionKey.INVITE_USERS, true)
        val after =
            before.withPermission(
                GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS,
                value = false,
            )
        assertFalse(after.isAllowed(GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS))
        assertTrue(after.isAllowed(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES))
        assertTrue(after.isAllowed(GroupInfoEditPolicy.PermissionKey.INVITE_USERS))
        assertFalse(after.isAllowed(GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES))
        assertEquals(
            "✅ Send messages",
            GroupInfoEditPolicy.permissionMenuLabel(
                GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES,
                allowed = true,
            ),
        )
        assertEquals(
            "🚫 Pin messages",
            GroupInfoEditPolicy.permissionMenuLabel(
                GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES,
                allowed = false,
            ),
        )
        assertEquals(16, GroupInfoEditPolicy.PermissionKey.values().size)
    }
}
