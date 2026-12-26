// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatListSelectionPolicyTest {
    private fun chat(
        id: Long,
        chatType: ChatType = ChatType.DIRECT,
        isPinned: Boolean = false,
        isMuted: Boolean = false,
        unreadCount: Int = 0,
        isArchived: Boolean = false,
        folderPositions: Map<Int, ChatFolderPosition> = emptyMap(),
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "Hello",
            time = "12:00",
            unreadCount = unreadCount,
            isPinned = isPinned,
            isMuted = isMuted,
            chatType = chatType,
            avatarLetters = "CH",
            isArchived = isArchived,
            folderPositions = folderPositions,
        )

    @Test
    fun batchActionStateUsesSmartToggleDirectionsForMixedAndUniformSelections() {
        val mixed =
            listOf(
                chat(1L, isPinned = true, isMuted = true, unreadCount = 0, isArchived = true),
                chat(2L, isPinned = false, isMuted = false, unreadCount = 3, isArchived = false),
            )
        val mixedState = ChatListSelectionPolicy.batchActionState(mixed, ChatListTarget.Main)
        assertTrue(mixedState.shouldPin)
        assertEquals("📌 Pin (2)", mixedState.pinLabel)
        assertTrue(mixedState.shouldMute)
        assertEquals("🔇 Mute (2)", mixedState.muteLabel)
        assertTrue(mixedState.shouldMarkRead)
        assertEquals("✓✓ Mark Read (2)", mixedState.readUnreadLabel)
        assertTrue(mixedState.shouldArchive)
        assertEquals("📦 Archive (2)", mixedState.archiveLabel)

        val allActive =
            listOf(
                chat(1L, isPinned = true, isMuted = true, unreadCount = 0, isArchived = true),
                chat(2L, isPinned = true, isMuted = true, unreadCount = 0, isArchived = true),
            )
        val allState = ChatListSelectionPolicy.batchActionState(allActive, ChatListTarget.Main)
        assertFalse(allState.shouldPin)
        assertEquals("📌 Unpin (2)", allState.pinLabel)
        assertFalse(allState.shouldMute)
        assertEquals("🔔 Unmute (2)", allState.muteLabel)
        assertFalse(allState.shouldMarkRead)
        assertEquals("● Mark Unread (2)", allState.readUnreadLabel)
        assertFalse(allState.shouldArchive)
        assertEquals("📤 Unarchive (2)", allState.archiveLabel)
    }

    @Test
    fun batchPinDirectionRespectsFolderSpecificPinState() {
        val folderId = 7
        val chats =
            listOf(
                chat(1L, isPinned = false, folderPositions = mapOf(folderId to ChatFolderPosition(order = 100L, isPinned = true))),
                chat(2L, isPinned = false, folderPositions = mapOf(folderId to ChatFolderPosition(order = 90L, isPinned = true))),
            )
        val folderState = ChatListSelectionPolicy.batchActionState(chats, ChatListTarget.Folder(folderId))
        assertFalse(folderState.shouldPin)
        assertEquals("📌 Unpin (2)", folderState.pinLabel)

        val mainState = ChatListSelectionPolicy.batchActionState(chats, ChatListTarget.Main)
        assertTrue(mainState.shouldPin)
        assertEquals("📌 Pin (2)", mainState.pinLabel)
    }

    @Test
    fun buildBatchDeleteSpecSummarizesMixedChatTypes() {
        val chats =
            listOf(
                chat(1L, chatType = ChatType.DIRECT),
                chat(2L, chatType = ChatType.GROUP),
                chat(3L, chatType = ChatType.CHANNEL),
                chat(4L, chatType = ChatType.DIRECT).copy(isSecretChat = true),
            )
        val spec = ChatListSelectionPolicy.buildBatchDeleteSpec(chats)
        assertEquals("Delete / Leave 4 chats?", spec.title)
        assertTrue(spec.message.contains("1 direct chat, 1 group, 1 channel, 1 secret chat"))
        assertEquals("Delete / Leave (4)", spec.confirmLabel)
    }

    @Test
    fun pruneSelectionDropsDisappearedChatsAndPreservesOrder() {
        val selected = linkedSetOf(10L, 20L, 30L)
        val visible = listOf(chat(30L), chat(10L), chat(40L))
        val pruned = ChatListSelectionPolicy.pruneSelection(selected, visible)
        assertEquals(listOf(10L, 30L), pruned.toList())
    }

    @Test
    fun toggleAnnouncementMatchesExpectedAccessibilityCopy() {
        assertEquals(
            "Selected Family Group, 3 selected",
            ChatListSelectionPolicy.toggleAnnouncement("Family Group", isNowSelected = true, totalSelected = 3),
        )
        assertEquals(
            "Deselected Family Group, 2 selected",
            ChatListSelectionPolicy.toggleAnnouncement("Family Group", isNowSelected = false, totalSelected = 2),
        )
    }

    @Test
    fun formatBatchResultHandlesSuccessPartialFailureAndTotalFailure() {
        assertEquals(
            "Pinned 3 chats",
            ChatListSelectionPolicy.formatBatchResult("Pinned", "pin", succeeded = 3, failed = 0),
        )
        assertEquals(
            "Pinned 2 of 3 chats (Pin limit reached)",
            ChatListSelectionPolicy.formatBatchResult("Pinned", "pin", succeeded = 2, failed = 1, firstError = "Pin limit reached"),
        )
        assertEquals(
            "Could not pin chats (Pin limit reached)",
            ChatListSelectionPolicy.formatBatchResult("Pinned", "pin", succeeded = 0, failed = 2, firstError = "Pin limit reached"),
        )
    }
}
