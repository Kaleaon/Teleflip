// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.storage.CachedChat
import com.teleflip.app.storage.ChatCacheCodec
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFolderPolicyTest {
    private fun chat(
        id: Long,
        type: ChatType = ChatType.DIRECT,
        isPinned: Boolean = false,
        isMuted: Boolean = false,
        unreadCount: Int = 0,
        isArchived: Boolean = false,
        folderPositions: Map<Int, ChatFolderPosition> = emptyMap(),
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "hi",
            time = "12:00",
            unreadCount = unreadCount,
            chatType = type,
            avatarLetters = "C",
            isPinned = isPinned,
            isMuted = isMuted,
            isArchived = isArchived,
            order = 100L,
            folderPositions = folderPositions,
        )

    @Test
    fun tdApiRoundTripPreservesAllCategoryAndExclusionRules() {
        val original =
            ChatFolderModel(
                id = 7,
                title = "Work",
                includedChatIds = setOf(101L, 102L),
                excludedChatIds = setOf(201L),
                pinnedChatIds = listOf(102L, 101L),
                rules =
                    ChatFolderRules(
                        includeContacts = true,
                        includeNonContacts = false,
                        includeGroups = true,
                        includeChannels = true,
                        includeBots = false,
                        excludeMuted = true,
                        excludeRead = false,
                        excludeArchived = true,
                    ),
                colorId = 3,
                iconName = "Work",
                isShareable = false,
            )

        val td = ChatFolderPolicy.toTdApi(original)
        val parsed = ChatFolderPolicy.fromTdApi(7, td)

        assertEquals(original, parsed)
    }

    @Test
    fun ruleBasedFolderMatchesCategoriesAndAppliesExclusions() {
        val folder =
            ChatFolderModel(
                id = 2,
                title = "Unread Grps",
                excludedChatIds = setOf(4L),
                rules =
                    ChatFolderRules(
                        includeGroups = true,
                        includeChannels = true,
                        excludeMuted = true,
                        excludeRead = true,
                        excludeArchived = true,
                    ),
            )

        val unreadGroup = chat(1L, type = ChatType.GROUP, unreadCount = 3)
        val mutedGroup = chat(2L, type = ChatType.GROUP, unreadCount = 2, isMuted = true)
        val readChannel = chat(3L, type = ChatType.CHANNEL, unreadCount = 0)
        val explicitlyExcluded = chat(4L, type = ChatType.GROUP, unreadCount = 5)
        val archivedGroup = chat(5L, type = ChatType.GROUP, unreadCount = 1, isArchived = true)
        val directChat = chat(6L, type = ChatType.DIRECT, unreadCount = 4)

        assertTrue(ChatFolderPolicy.isChatInFolder(unreadGroup, folder))
        assertFalse(ChatFolderPolicy.isChatInFolder(mutedGroup, folder))
        assertFalse(ChatFolderPolicy.isChatInFolder(readChannel, folder))
        assertFalse(ChatFolderPolicy.isChatInFolder(explicitlyExcluded, folder))
        assertFalse(ChatFolderPolicy.isChatInFolder(archivedGroup, folder))
        assertFalse(ChatFolderPolicy.isChatInFolder(directChat, folder))
    }

    @Test
    fun authoritativeFolderPositionsOrderAndPinIndependentlyFromMainList() {
        val folder =
            ChatFolderModel(
                id = 5,
                title = "VIP",
                rules = ChatFolderRules(includeContacts = true),
            )

        val pinnedInFolderOnly =
            chat(
                id = 10L,
                isPinned = false,
                folderPositions = mapOf(5 to ChatFolderPosition(order = 500L, isPinned = true)),
            ).copy(order = 10L)
        val pinnedInMainOnly =
            chat(
                id = 20L,
                isPinned = true,
                folderPositions = mapOf(5 to ChatFolderPosition(order = 100L, isPinned = false)),
            ).copy(order = 999L)
        val newerUnpinnedInFolder =
            chat(
                id = 30L,
                isPinned = false,
                folderPositions = mapOf(5 to ChatFolderPosition(order = 300L, isPinned = false)),
            ).copy(order = 50L)

        val sorted =
            ChatFolderPolicy.filterAndSortForFolder(
                allChats = listOf(pinnedInMainOnly, newerUnpinnedInFolder, pinnedInFolderOnly),
                folder = folder,
            )

        assertEquals(listOf(10L, 30L, 20L), sorted.map { it.id })
        assertTrue(sorted[0].isPinned)
        assertFalse(sorted[1].isPinned)
        assertFalse(sorted[2].isPinned)
    }

    @Test
    fun multiFolderPositionsPreserveSimultaneousMembership() {
        val folderA = ChatFolderModel(id = 1, title = "Alpha")
        val folderB = ChatFolderModel(id = 2, title = "Beta")
        val sharedChat =
            chat(
                id = 42L,
                folderPositions =
                    mapOf(
                        1 to ChatFolderPosition(order = 200L, isPinned = true),
                        2 to ChatFolderPosition(order = 150L, isPinned = false),
                    ),
            )

        assertTrue(ChatFolderPolicy.isChatInFolder(sharedChat, folderA))
        assertTrue(ChatFolderPolicy.isChatInFolder(sharedChat, folderB))
    }

    @Test
    fun validateForSaveRejectsBlankTitleOverlongTitleAndEmptyRules() {
        assertNotNull(ChatFolderPolicy.validateForSave(ChatFolderModel(0, "   ", includedChatIds = setOf(1L))))
        assertNotNull(ChatFolderPolicy.validateForSave(ChatFolderModel(0, "ThirteenChars", includedChatIds = setOf(1L))))
        assertNotNull(ChatFolderPolicy.validateForSave(ChatFolderModel(0, "Empty")))
        assertNull(
            ChatFolderPolicy.validateForSave(
                ChatFolderModel(0, "Groups", rules = ChatFolderRules(includeGroups = true)),
            ),
        )
        assertNull(
            ChatFolderPolicy.validateForSave(
                ChatFolderModel(0, "VIP", includedChatIds = setOf(99L)),
            ),
        )
    }

    @Test
    fun mergeFolderPositionsHandlesUpdatesAndZeroOrderRemoval() {
        val initial = mapOf(1 to ChatFolderPosition(order = 100L, isPinned = true))
        val positions =
            arrayOf(
                TdApi.ChatPosition(TdApi.ChatListFolder(1), 0L, false, null),
                TdApi.ChatPosition(TdApi.ChatListFolder(2), 450L, true, null),
                TdApi.ChatPosition(TdApi.ChatListMain(), 999L, false, null),
            )

        val merged = ChatFolderPolicy.mergeFolderPositions(initial, positions)

        assertFalse(merged.containsKey(1))
        assertEquals(ChatFolderPosition(order = 450L, isPinned = true), merged[2])
    }

    @Test
    fun chatCacheCodecRoundTripsFolderPositionsBackwardCompatibly() {
        val model =
            chat(
                id = 77L,
                folderPositions =
                    mapOf(
                        2 to ChatFolderPosition(order = 321L, isPinned = true),
                        5 to ChatFolderPosition(order = 123L, isPinned = false),
                    ),
            )
        val encoded = ChatCacheCodec.encodeChat(CachedChat.fromModel(model))
        val decoded = ChatCacheCodec.decodeChat(encoded)

        assertNotNull(decoded)
        assertEquals(model.folderPositions, decoded?.folderPositions)
    }
}
