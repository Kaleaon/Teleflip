package com.teleflip.app.telegram

import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupMemberStatusMapperTest {
    @Test
    fun memberPermissionsRoundTripsAllFlags() {
        var permissions = GroupInfoEditPolicy.MemberPermissions(List(GroupInfoEditPolicy.PermissionKey.values().size) { false })
        permissions =
            permissions
                .withPermission(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES, true)
                .withPermission(GroupInfoEditPolicy.PermissionKey.SEND_DOCUMENTS, true)
                .withPermission(GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES, true)
                .withPermission(GroupInfoEditPolicy.PermissionKey.CREATE_TOPICS, true)

        val td = GroupMemberStatusMapper.tdPermissionsOf(permissions)
        assertTrue(td.canSendBasicMessages)
        assertTrue(td.canSendDocuments)
        assertTrue(td.canPinMessages)
        assertTrue(td.canCreateTopics)
        assertFalse(td.canSendPhotos)

        val back = GroupMemberStatusMapper.memberPermissionsOf(td)
        assertEquals(permissions, back)
    }

    @Test
    fun adminRightsRoundTripsAllFlags() {
        val rights =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.MANAGE_CHAT, true)
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.MANAGE_TAGS, true)
                .withRight(AdminRightsPolicy.AdminRightKey.IS_ANONYMOUS, true)

        val td = GroupMemberStatusMapper.tdAdminRightsOf(rights)
        assertTrue(td.canManageChat)
        assertTrue(td.canDeleteMessages)
        assertTrue(td.canPinMessages)
        assertTrue(td.canManageTags)
        assertTrue(td.isAnonymous)
        assertFalse(td.canPromoteMembers)

        val back = GroupMemberStatusMapper.adminRightsOf(td)
        assertEquals(rights, back)
    }

    @Test
    fun statusBuildersConstructExpectedTdApiObjects() {
        val perms = GroupInfoEditPolicy.MemberPermissions(List(GroupInfoEditPolicy.PermissionKey.values().size) { false })
        val restricted = GroupMemberStatusMapper.buildRestrictedStatus(perms, restrictedUntilDate = 1_800_000_000)
        assertTrue(restricted.isMember)
        assertEquals(1_800_000_000, restricted.restrictedUntilDate)
        assertFalse(restricted.permissions.canSendBasicMessages)

        val negativeRestricted = GroupMemberStatusMapper.buildRestrictedStatus(perms, restrictedUntilDate = -10)
        assertEquals(0, negativeRestricted.restrictedUntilDate)

        val timedBan = GroupMemberStatusMapper.buildBannedStatus(1_800_086_400)
        assertEquals(1_800_086_400, timedBan.bannedUntilDate)

        val permanentBan = GroupMemberStatusMapper.buildBannedStatus(-1)
        assertEquals(0, permanentBan.bannedUntilDate)

        val rights =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
        val adminStatus = GroupMemberStatusMapper.buildAdministratorStatus(rights)
        assertTrue(adminStatus.canBeEdited)
        assertTrue(adminStatus.rights.canDeleteMessages)
        assertFalse(adminStatus.rights.canPromoteMembers)
    }

    @Test
    fun buildModerationContextCapturesRestrictedAndAdminState() {
        val chat =
            TdApi.Chat().apply {
                id = 100L
                type = TdApi.ChatTypeSupergroup(10L, false)
                permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
            }
        val self =
            TdApi.ChatMember().apply {
                memberId = TdApi.MessageSenderUser(1L)
                status = TdApi.ChatMemberStatusCreator(false, true)
            }
        val target =
            TdApi.ChatMember().apply {
                memberId = TdApi.MessageSenderUser(2L)
                tag = "SpamMod"
                status =
                    TdApi.ChatMemberStatusAdministrator(
                        false,
                        TdApi.ChatAdministratorRights().apply { canDeleteMessages = true },
                    )
            }

        val ctx = GroupMemberStatusMapper.buildModerationContext(chat, 1L, self, 2L, target)
        assertTrue(ctx.isSupergroup)
        assertFalse(ctx.isChannel)
        assertTrue(ctx.canRestrictMembers)
        assertTrue(ctx.targetIsAdmin)
        assertFalse(ctx.targetCanBeEdited)
        assertEquals("SpamMod", ctx.targetCustomTitle)
        assertTrue(ctx.targetAdminRights!!.isGranted(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES))
        assertTrue(ctx.adminRightsRefusal!!.contains("promoted by another admin"))
    }
}
