package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectMessagesPolicyTest {
    @Test
    fun canManageDirectMessagesMatchesChannelOwnerAndAuthorizedAdmins() {
        assertTrue(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                adminCanManageDirectMessages = false,
                isChannel = true,
            ),
        )
        assertTrue(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = true,
                adminCanManageDirectMessages = false,
                isChannel = true,
            ),
        )
        assertTrue(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                adminCanManageDirectMessages = true,
                isChannel = true,
            ),
        )
        assertFalse(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                adminCanManageDirectMessages = false,
                isChannel = true,
            ),
        )
        assertFalse(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.MEMBER,
                adminCanChangeInfo = true,
                adminCanManageDirectMessages = true,
                isChannel = true,
            ),
        )
        assertFalse(
            DirectMessagesPolicy.canManageDirectMessages(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = true,
                adminCanManageDirectMessages = true,
                isChannel = false,
            ),
        )
    }

    @Test
    fun groupSettingsCapabilitiesIncludeDirectMessagesAdminRight() {
        val caps =
            GroupSettingsPolicy.capabilitiesFor(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = true,
                adminCanManageDirectMessages = true,
            )
        assertTrue(caps.canManageDirectMessages)
        assertTrue(caps.hasAnySetting)
        assertFalse(caps.canToggleSignMessages)
        assertTrue(
            GroupSettingsPolicy.canOpenSettings(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                isChannel = true,
                adminCanManageDirectMessages = true,
            ),
        )
    }

    @Test
    fun inboxEntryHistoryAndTopicFilteringIsolateSubscribers() {
        assertTrue(
            DirectMessagesPolicy.shouldOpenTopicsInbox(
                isAdministeredDirectMessagesGroup = true,
                activeTopicId = 0L,
                hasTargetMessage = false,
            ),
        )
        assertFalse(
            DirectMessagesPolicy.shouldOpenTopicsInbox(
                isAdministeredDirectMessagesGroup = true,
                activeTopicId = 42L,
                hasTargetMessage = false,
            ),
        )
        assertFalse(
            DirectMessagesPolicy.shouldOpenTopicsInbox(
                isAdministeredDirectMessagesGroup = true,
                activeTopicId = 0L,
                hasTargetMessage = true,
            ),
        )
        assertEquals(
            42L,
            DirectMessagesPolicy.historyTopicId(
                isAdministeredDirectMessagesGroup = true,
                activeTopicId = 42L,
            ),
        )
        assertEquals(
            0L,
            DirectMessagesPolicy.historyTopicId(
                isAdministeredDirectMessagesGroup = false,
                activeTopicId = 42L,
            ),
        )
        assertTrue(DirectMessagesPolicy.belongsToTopic(42L, 42L))
        assertFalse(DirectMessagesPolicy.belongsToTopic(99L, 42L))
        assertFalse(DirectMessagesPolicy.belongsToTopic(0L, 42L))
        assertTrue(DirectMessagesPolicy.belongsToTopic(99L, 0L))
    }

    @Test
    fun sortTopicsOrdersByOrderThenDateDescending() {
        val older = DirectMessagesTopicModel(topicId = 1L, chatId = -100L, senderName = "Elena", order = 10L, lastMessageDateSeconds = 100)
        val newer = DirectMessagesTopicModel(topicId = 2L, chatId = -100L, senderName = "Alex", order = 20L, lastMessageDateSeconds = 200)
        val tieNewer = DirectMessagesTopicModel(topicId = 3L, chatId = -100L, senderName = "Maya", order = 20L, lastMessageDateSeconds = 300)
        assertEquals(
            listOf(3L, 2L, 1L),
            DirectMessagesPolicy.sortTopics(listOf(older, newer, tieNewer)).map { it.topicId },
        )
    }

    @Test
    fun labelsFormatInboxBannerRowsAndSettingsPresets() {
        assertEquals("Direct Messages (Tech Daily)", DirectMessagesLabels.inboxTitle("Tech Daily"))
        assertEquals("Direct Messages: On · 25 Stars per message", DirectMessagesLabels.pricingBanner(true, 25L))
        assertEquals("Direct Messages: On · Free", DirectMessagesLabels.pricingBanner(true, 0L))
        assertEquals("Direct Messages: Off", DirectMessagesLabels.pricingBanner(false, 25L))
        assertEquals("Direct Messages: On (25 Stars)", DirectMessagesLabels.settingsRowLabel(true, 25L))
        assertEquals("Direct Messages: On (Free)", DirectMessagesLabels.settingsRowLabel(true, 0L))
        assertEquals("Direct Messages: Off", DirectMessagesLabels.settingsRowLabel(false, 0L))

        val unreadTopic =
            DirectMessagesTopicModel(
                topicId = 10L,
                chatId = -100L,
                senderName = "Alex Rivera",
                unreadCount = 2,
                lastMessagePreview = "Can we sponsor Friday's newsletter?",
                lastMessageIsOutgoing = false,
            )
        assertEquals("Alex Rivera (2)", DirectMessagesLabels.topicRowTitle(unreadTopic, activeTopicId = 0L))
        assertEquals("▶ Alex Rivera (2)", DirectMessagesLabels.topicRowTitle(unreadTopic, activeTopicId = 10L))
        assertEquals("Can we sponsor Friday's newsletter?", DirectMessagesLabels.topicRowSubtitle(unreadTopic))

        val outgoingTopic =
            DirectMessagesTopicModel(
                topicId = 11L,
                chatId = -100L,
                senderName = "Samir Patel",
                unreadCount = 0,
                lastMessagePreview = "Sure, send the draft here.",
                lastMessageIsOutgoing = true,
            )
        assertEquals("Samir Patel · 14:20", DirectMessagesLabels.topicRowTitle(outgoingTopic, 0L, "14:20"))
        assertEquals("You: Sure, send the draft here.", DirectMessagesLabels.topicRowSubtitle(outgoingTopic))
        assertEquals("✅ 25 Stars", DirectMessagesLabels.presetOptionLabel(25L, isEnabled = true, currentStarCount = 25L))
        assertEquals("⭐ Free (0 Stars)", DirectMessagesLabels.presetOptionLabel(0L, isEnabled = false, currentStarCount = 0L))
    }
}
