package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleSendPolicyTest {
    private fun chat(
        type: ChatType,
        isSecretChat: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = 1L,
            title = "Test",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = "T",
            isSecretChat = isSecretChat,
        )

    @Test
    fun supportsSendWhenOnlineForNonSecretDirectChat() {
        assertTrue(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.DIRECT)))
    }

    @Test
    fun hidesSendWhenOnlineForSecretDirectChat() {
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.DIRECT, isSecretChat = true)))
    }

    @Test
    fun hidesSendWhenOnlineForGroupChannelAndBot() {
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.GROUP)))
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.CHANNEL)))
        assertFalse(ScheduleSendPolicy.supportsSendWhenOnline(chat(ChatType.BOT)))
    }
}
