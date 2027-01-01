package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupSettingsPolicyTest {
    @Test
    fun supergroupOwnerHasAllFiveSupergroupCapabilities() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = false,
            )
        assertTrue(caps.canEditUsername)
        assertTrue(caps.canToggleProtectedContent)
        assertTrue(caps.canToggleHistory)
        assertFalse(caps.canToggleSignMessages)
        assertFalse(caps.canManageDiscussionGroup)
        assertTrue(caps.canToggleTopics)
        assertTrue(caps.canManageReactions)
        assertTrue(caps.hasAnySetting)
    }

    @Test
    fun channelOwnerHasAllFiveChannelCapabilities() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = true,
            )
        assertTrue(caps.canEditUsername)
        assertTrue(caps.canToggleProtectedContent)
        assertFalse(caps.canToggleHistory)
        assertTrue(caps.canToggleSignMessages)
        assertTrue(caps.canManageDiscussionGroup)
        assertFalse(caps.canToggleTopics)
        assertTrue(caps.canManageReactions)
        assertTrue(caps.hasAnySetting)
    }

    @Test
    fun basicGroupOwnerOnlyGetsProtectedContentAndReactions() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                isSupergroup = false,
                isChannel = false,
            )
        assertFalse(caps.canEditUsername)
        assertTrue(caps.canToggleProtectedContent)
        assertFalse(caps.canToggleHistory)
        assertFalse(caps.canToggleSignMessages)
        assertFalse(caps.canManageDiscussionGroup)
        assertFalse(caps.canToggleTopics)
        assertTrue(caps.canManageReactions)
        assertTrue(caps.hasAnySetting)
    }

    @Test
    fun supergroupAdminWithChangeInfoGetsHistoryAndReactionsOnly() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = true,
                isSupergroup = true,
                isChannel = false,
            )
        assertFalse(caps.canEditUsername)
        assertFalse(caps.canToggleProtectedContent)
        assertTrue(caps.canToggleHistory)
        assertFalse(caps.canToggleSignMessages)
        assertFalse(caps.canManageDiscussionGroup)
        assertFalse(caps.canToggleTopics)
        assertTrue(caps.canManageReactions)
        assertTrue(caps.hasAnySetting)
    }

    @Test
    fun channelAdminWithChangeInfoGetsSignaturesDiscussionAndReactions() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = true,
                isSupergroup = true,
                isChannel = true,
            )
        assertFalse(caps.canEditUsername)
        assertFalse(caps.canToggleProtectedContent)
        assertFalse(caps.canToggleHistory)
        assertTrue(caps.canToggleSignMessages)
        assertTrue(caps.canManageDiscussionGroup)
        assertFalse(caps.canToggleTopics)
        assertTrue(caps.canManageReactions)
        assertTrue(caps.hasAnySetting)
    }

    @Test
    fun restrictedAdminAndMembersHaveNoSettingsAccess() {
        assertFalse(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = false,
            ),
        )
        assertFalse(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = true,
            ),
        )
        assertFalse(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.MEMBER,
                adminCanChangeInfo = true,
                isSupergroup = true,
                isChannel = false,
            ),
        )
        assertFalse(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.OTHER,
                adminCanChangeInfo = true,
                isSupergroup = true,
                isChannel = true,
            ),
        )
    }

    @Test
    fun cleanUsernameAcceptsValidHandlesAndEmptyClear() {
        assertEquals("", GroupSettingsPolicy.cleanUsername(""))
        assertEquals("", GroupSettingsPolicy.cleanUsername("   "))
        assertEquals("", GroupSettingsPolicy.cleanUsername("@"))
        assertEquals("communityhub", GroupSettingsPolicy.cleanUsername("communityhub"))
        assertEquals("communityhub", GroupSettingsPolicy.cleanUsername("  @communityhub  "))
        assertEquals("a1234", GroupSettingsPolicy.cleanUsername("a1234"))
        assertEquals("A_valid_99", GroupSettingsPolicy.cleanUsername("@A_valid_99"))
        assertEquals("a".repeat(32), GroupSettingsPolicy.cleanUsername("a".repeat(32)))
    }

    @Test
    fun cleanUsernameRejectsInvalidHandles() {
        assertNull(GroupSettingsPolicy.cleanUsername("abcd"))
        assertNull(GroupSettingsPolicy.cleanUsername("a".repeat(33)))
        assertNull(GroupSettingsPolicy.cleanUsername("1starts_with_digit"))
        assertNull(GroupSettingsPolicy.cleanUsername("_starts_underscore"))
        assertNull(GroupSettingsPolicy.cleanUsername("ends_underscore_"))
        assertNull(GroupSettingsPolicy.cleanUsername("double__underscore"))
        assertNull(GroupSettingsPolicy.cleanUsername("has-hyphen"))
        assertNull(GroupSettingsPolicy.cleanUsername("has space"))
    }

    @Test
    fun rowLabelsMatchApprovedDesignCopy() {
        assertEquals("⚙️ Group Settings...", GroupSettingsLabels.entryRowLabel(isChannel = false))
        assertEquals("⚙️ Channel Settings...", GroupSettingsLabels.entryRowLabel(isChannel = true))
        assertEquals(
            "Group Settings: Community Hub",
            GroupSettingsLabels.submenuTitle("Community Hub", isChannel = false),
        )
        assertEquals(
            "Channel Settings: News Desk",
            GroupSettingsLabels.submenuTitle("News Desk", isChannel = true),
        )
        assertEquals(
            "Public Username (@communityhub)",
            GroupSettingsLabels.usernameRowLabel("communityhub"),
        )
        assertEquals(
            "Public Username (@communityhub)",
            GroupSettingsLabels.usernameRowLabel("@communityhub"),
        )
        assertEquals(
            "Public Username (Private)",
            GroupSettingsLabels.usernameRowLabel(""),
        )
        assertEquals("Protect Content: On", GroupSettingsLabels.protectedContentRowLabel(true))
        assertEquals("Protect Content: Off", GroupSettingsLabels.protectedContentRowLabel(false))
        assertEquals("Chat History: Visible", GroupSettingsLabels.historyVisibilityRowLabel(true))
        assertEquals("Chat History: Hidden", GroupSettingsLabels.historyVisibilityRowLabel(false))
        assertEquals("Sign Messages: On", GroupSettingsLabels.signMessagesRowLabel(true))
        assertEquals("Sign Messages: Off", GroupSettingsLabels.signMessagesRowLabel(false))
        assertEquals(
            "Linked Discussion Group: Community Chat",
            GroupSettingsLabels.linkedDiscussionRowLabel(100L, "Community Chat"),
        )
        assertEquals(
            "Linked Discussion Group: Linked",
            GroupSettingsLabels.linkedDiscussionRowLabel(100L, ""),
        )
        assertEquals(
            "Linked Discussion Group: None",
            GroupSettingsLabels.linkedDiscussionRowLabel(0L, "Ignored"),
        )
        assertEquals("Topics Mode: On", GroupSettingsLabels.topicsModeRowLabel(true))
        assertEquals("Topics Mode: Off", GroupSettingsLabels.topicsModeRowLabel(false))
        assertEquals(
            "Allowed Reactions: All",
            GroupSettingsLabels.allowedReactionsRowLabel(GroupSettingsPolicy.ReactionMode.ALL),
        )
        assertEquals(
            "Allowed Reactions: Limited",
            GroupSettingsLabels.allowedReactionsRowLabel(GroupSettingsPolicy.ReactionMode.LIMITED),
        )
        assertEquals(
            "Allowed Reactions: Off",
            GroupSettingsLabels.allowedReactionsRowLabel(GroupSettingsPolicy.ReactionMode.OFF),
        )
    }

    @Test
    fun aggressiveAntiSpamAndHideMembersCapabilitiesGateOnNonChannelSupergroups() {
        val supergroupCaps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = false,
                canToggleAggressiveAntiSpam = true,
                canHideMembers = true,
            )
        assertTrue(supergroupCaps.canToggleAggressiveAntiSpam)
        assertTrue(supergroupCaps.canHideMembers)
        assertTrue(supergroupCaps.hasAnySetting)

        assertTrue(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = false,
                canToggleAggressiveAntiSpam = true,
            ),
        )
        assertTrue(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = false,
                canHideMembers = true,
            ),
        )

        val channelCaps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = true,
                isSupergroup = true,
                isChannel = true,
                canToggleAggressiveAntiSpam = true,
                canHideMembers = true,
            )
        assertFalse(channelCaps.canToggleAggressiveAntiSpam)
        assertFalse(channelCaps.canHideMembers)

        val basicGroupCaps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = true,
                isSupergroup = false,
                isChannel = false,
                canToggleAggressiveAntiSpam = true,
                canHideMembers = true,
            )
        assertFalse(basicGroupCaps.canToggleAggressiveAntiSpam)
        assertFalse(basicGroupCaps.canHideMembers)
    }

    @Test
    fun aggressiveAntiSpamAndHideMembersRowLabelsMatchDesignCopy() {
        assertEquals("Aggressive Anti-Spam: On", GroupSettingsLabels.aggressiveAntiSpamRowLabel(true))
        assertEquals("Aggressive Anti-Spam: Off", GroupSettingsLabels.aggressiveAntiSpamRowLabel(false))
        assertEquals("Hide Members: On", GroupSettingsLabels.hideMembersRowLabel(true))
        assertEquals("Hide Members: Off", GroupSettingsLabels.hideMembersRowLabel(false))
    }

    @Test
    fun reactionModeStateCodesAlignWithAvailableReactionsLabel() {
        assertNull(AvailableReactionsLabel.metaSuffix(GroupSettingsPolicy.ReactionMode.ALL.stateCode).resolveForTest())
        assertEquals(
            " · reactions limited",
            AvailableReactionsLabel.metaSuffix(GroupSettingsPolicy.ReactionMode.LIMITED.stateCode).resolveForTest(),
        )
        assertEquals(
            " · no reactions",
            AvailableReactionsLabel.metaSuffix(GroupSettingsPolicy.ReactionMode.OFF.stateCode).resolveForTest(),
        )
    }
}
