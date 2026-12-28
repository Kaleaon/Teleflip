// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ChatListSnapshotFingerprintTest {
    private fun baseChat(): ChatModel =
        ChatModel(
            id = 10L,
            title = "Group",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 1,
            chatType = ChatType.GROUP,
            avatarLetters = "G",
        )

    @Test
    fun ignoresUncachedLiveOnlyFields() {
        val base = baseChat()
        val baseFp = ChatListSnapshotFingerprint.of(listOf(base))
        val uncachedChanged =
            base.copy(
                activeChatAction = "Alice is typing...",
                isPremium = true,
                isForum = true,
                activeTopicId = 99L,
                activeTopicName = "General",
                isSecretChat = true,
                secretChatId = 7,
                selfDestructTimerSec = 30,
                canBeDeletedOnlyForSelf = false,
                canBeDeletedForAllUsers = true,
                pinnedMessageId = 555L,
            ).withSecondaryMetadata { it.copy(onlineMemberCount = 42) }
        assertEquals(baseFp, ChatListSnapshotFingerprint.of(listOf(uncachedChanged)))
    }

    @Test
    fun detectsCachedFieldAndMetadataChanges() {
        val base = baseChat()
        val baseFp = ChatListSnapshotFingerprint.of(listOf(base))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.copy(unreadMentionCount = 3))))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(hasScheduledMessages = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(isReadOnlyGroup = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.copy(paidMessageStarCount = 10L))))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(joinByRequest = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(joinToSendMessages = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(hasLocation = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(isDirectMessagesGroup = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(isBroadcastGroup = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(hasDirectMessagesGroup = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(hasForumTabs = true) })))
        assertFalse(
            baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(isAdministeredDirectMessagesGroup = true) })),
        )
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(signMessages = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(showMessageSender = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.withSecondaryMetadata { it.copy(hasForumSidebar = true) })))
        assertFalse(baseFp == ChatListSnapshotFingerprint.of(listOf(base.copy(title = "Renamed"))))
    }

    @Test
    fun emptyListProducesStableZeroFingerprint() {
        val fp = ChatListSnapshotFingerprint.of(emptyList())
        assertEquals(ChatListSnapshotFingerprint(0, 0L, 0L, 0L), fp)
    }
}
