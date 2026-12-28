package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendAsPolicyTest {
    private val groupChat =
        ChatModel(
            id = -1001L,
            title = "Tech News Discussion",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "TN",
            secondaryMetadata =
                ChatSecondaryMetadata(
                    hasMessageSenderChoice = true,
                    messageSenderInfo = ChatMessageSenderInfo(chatId = -2002L, displayName = "FlipPhone Daily"),
                ),
        )

    private val personal =
        AvailableMessageSender(
            userId = 42L,
            displayName = "Alex Mercer",
            needsPremium = false,
            kind = MessageSenderKind.PERSONAL,
        )

    private val channel =
        AvailableMessageSender(
            chatId = -2002L,
            displayName = "FlipPhone Daily",
            needsPremium = false,
            kind = MessageSenderKind.CHANNEL,
        )

    private val anonymous =
        AvailableMessageSender(
            chatId = -1001L,
            displayName = "Tech News Discussion",
            needsPremium = false,
            kind = MessageSenderKind.ANONYMOUS_ADMIN,
        )

    private val premiumChannel =
        AvailableMessageSender(
            chatId = -3003L,
            displayName = "Retro Tech Blog",
            needsPremium = true,
            kind = MessageSenderKind.CHANNEL,
        )

    @Test
    fun menuLabelShowsActiveSenderOrFallback() {
        assertEquals("Send As: FlipPhone Daily", SendAsPolicy.menuLabel(groupChat))
        assertEquals(
            "Send As",
            SendAsPolicy.menuLabel(groupChat.withSecondaryMetadata { it.copy(messageSenderInfo = null) }),
        )
    }

    @Test
    fun activeMatchingAndBannerTextReflectCurrentSender() {
        val senders = listOf(personal, channel, anonymous, premiumChannel)
        assertTrue(SendAsPolicy.isActive(groupChat, channel))
        assertFalse(SendAsPolicy.isActive(groupChat, personal))
        assertEquals(1, SendAsPolicy.activeIndex(groupChat, senders))
        assertEquals("Current: FlipPhone Daily (Channel)", SendAsPolicy.bannerText(groupChat, senders))

        val asPersonal =
            groupChat.withSecondaryMetadata {
                it.copy(messageSenderInfo = ChatMessageSenderInfo(userId = 42L, displayName = "Alex Mercer"))
            }
        assertEquals("Current: Alex Mercer (Personal)", SendAsPolicy.bannerText(asPersonal, senders))

        val asAnon =
            groupChat.withSecondaryMetadata {
                it.copy(messageSenderInfo = ChatMessageSenderInfo(chatId = -1001L, displayName = "Tech News Discussion"))
            }
        assertEquals("Current: Tech News Discussion (Anonymous admin)", SendAsPolicy.bannerText(asAnon, senders))

        val unresolved = groupChat.withSecondaryMetadata { it.copy(messageSenderInfo = null) }
        assertEquals("Current: Default", SendAsPolicy.bannerText(unresolved, senders))
    }

    @Test
    fun rowTitlesAndSubtitlesMatchPickerSpec() {
        assertEquals("Alex Mercer", SendAsPolicy.rowTitle(personal, isActive = false))
        assertEquals("Personal account", SendAsPolicy.rowSubtitle(personal, isActive = false))

        assertEquals("✓ FlipPhone Daily", SendAsPolicy.rowTitle(channel, isActive = true))
        assertEquals("Public channel · Active", SendAsPolicy.rowSubtitle(channel, isActive = true))

        assertEquals("Tech News Discussion", SendAsPolicy.rowTitle(anonymous, isActive = false))
        assertEquals("Anonymous admin", SendAsPolicy.rowSubtitle(anonymous, isActive = false))

        assertEquals("Retro Tech Blog (Premium)", SendAsPolicy.rowTitle(premiumChannel, isActive = false))
        assertEquals("Public channel · Requires Telegram Premium", SendAsPolicy.rowSubtitle(premiumChannel, isActive = false))
    }
}
