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

    private class CountingList<T>(
        private val delegate: List<T>,
    ) : AbstractList<T>() {
        var elementReads: Int = 0
            private set

        override val size: Int
            get() = delegate.size

        override fun get(index: Int): T {
            elementReads += 1
            return delegate[index]
        }
    }

    @Test
    fun indexedIsChatInFolderMatchesListOverloadAcrossAllPrecedenceTiers() {
        val ruleFolder =
            ChatFolderModel(
                id = 10,
                title = "Work",
                includedChatIds = setOf(4L, 5L),
                excludedChatIds = setOf(5L, 6L, 7L),
                pinnedChatIds = listOf(3L),
                rules = ChatFolderRules(includeGroups = true, excludeMuted = true),
            )
        val fallbackFolder =
            ChatFolderModel(
                id = 11,
                title = "Personal",
                excludedChatIds = setOf(10L),
            )
        val serverIds = listOf(2L)
        val serverIdSet = serverIds.toSet()
        val rulePinnedSet = ruleFolder.pinnedChatIds.toSet()

        val candidates =
            listOf(
                chat(1L, folderPositions = mapOf(10 to ChatFolderPosition(order = 50L, isPinned = false))),
                chat(12L, folderPositions = mapOf(10 to ChatFolderPosition(order = 0L, isPinned = false))),
                chat(2L),
                chat(3L),
                chat(4L),
                chat(5L),
                chat(6L, type = ChatType.GROUP),
                chat(7L, type = ChatType.GROUP, isMuted = true),
                chat(8L, type = ChatType.GROUP),
                chat(9L, type = ChatType.GROUP, isMuted = true),
                chat(10L).copy(folderName = "personal"),
                chat(11L).copy(folderName = "PERSONAL"),
                chat(13L, isArchived = true).copy(folderName = "Personal"),
            )

        for (candidate in candidates) {
            assertEquals(
                "ruleFolder mismatch for chat ${candidate.id}",
                ChatFolderPolicy.isChatInFolder(candidate, ruleFolder, serverIds),
                ChatFolderPolicy.isChatInFolder(candidate, ruleFolder, serverIdSet, rulePinnedSet),
            )
            assertEquals(
                "fallbackFolder mismatch for chat ${candidate.id}",
                ChatFolderPolicy.isChatInFolder(candidate, fallbackFolder, emptyList()),
                ChatFolderPolicy.isChatInFolder(candidate, fallbackFolder, emptySet(), emptySet()),
            )
        }

        // Verify key precedence expectations explicitly
        assertTrue(ChatFolderPolicy.isChatInFolder(candidates[0], ruleFolder, serverIdSet, rulePinnedSet))
        assertFalse(ChatFolderPolicy.isChatInFolder(candidates[1], ruleFolder, serverIdSet, rulePinnedSet))
        assertTrue(ChatFolderPolicy.isChatInFolder(candidates[5], ruleFolder, serverIdSet, rulePinnedSet))
        assertFalse(ChatFolderPolicy.isChatInFolder(candidates[6], ruleFolder, serverIdSet, rulePinnedSet))
        assertTrue(ChatFolderPolicy.isChatInFolder(candidates[8], ruleFolder, serverIdSet, rulePinnedSet))
        assertFalse(ChatFolderPolicy.isChatInFolder(candidates[9], ruleFolder, serverIdSet, rulePinnedSet))
        assertFalse(ChatFolderPolicy.isChatInFolder(candidates[10], fallbackFolder, emptySet(), emptySet()))
        assertTrue(ChatFolderPolicy.isChatInFolder(candidates[11], fallbackFolder, emptySet(), emptySet()))
        assertFalse(ChatFolderPolicy.isChatInFolder(candidates[12], fallbackFolder, emptySet(), emptySet()))
    }

    @Test
    fun filterAndSortForFolderPreservesPinOrderServerOrderAndTieBreakers() {
        val folder =
            ChatFolderModel(
                id = 3,
                title = "News",
                pinnedChatIds = listOf(2L, 1L),
                includedChatIds = setOf(5L, 6L),
            )
        val serverIds = listOf(4L, 3L)

        val chats =
            listOf(
                chat(1L).copy(order = 10L),
                chat(2L).copy(order = 5L),
                chat(3L).copy(order = 900L),
                chat(4L).copy(order = 100L),
                chat(5L).copy(order = 50L, lastMessageDate = 1000L, lastMessageId = 10L),
                chat(6L).copy(order = 50L, lastMessageDate = 2000L, lastMessageId = 20L),
                chat(7L, folderPositions = mapOf(3 to ChatFolderPosition(order = 999L, isPinned = true))).copy(order = 1L),
                chat(8L, isPinned = true),
            )

        val sorted = ChatFolderPolicy.filterAndSortForFolder(chats, folder, serverIds)

        assertEquals(listOf(7L, 2L, 1L, 4L, 3L, 6L, 5L), sorted.map { it.id })
        assertEquals(listOf(true, true, true, false, false, false, false), sorted.map { it.isPinned })
    }

    @Test
    fun filterForFoldersOverviewMatchesBaselineSemantics() {
        val folders =
            listOf(
                ChatFolderModel(
                    id = 1,
                    title = "Work",
                    pinnedChatIds = listOf(102L),
                    includedChatIds = setOf(103L),
                    excludedChatIds = setOf(104L),
                    rules = ChatFolderRules(includeGroups = true),
                ),
                ChatFolderModel(
                    id = 2,
                    title = "Personal",
                ),
            )
        val folderChatIdsMap =
            mapOf(
                1 to listOf(101L),
                // Hidden folder not in `folders` must be ignored
                99 to listOf(109L),
            )
        val allChats =
            listOf(
                chat(100L, folderPositions = mapOf(1 to ChatFolderPosition(order = 500L, isPinned = false))),
                chat(101L),
                chat(102L),
                chat(103L),
                chat(104L, type = ChatType.GROUP),
                chat(105L, type = ChatType.GROUP),
                chat(106L).copy(folderName = "LocalOnly"),
                chat(107L, isArchived = true).copy(folderName = "ArchivedLocal"),
                chat(108L),
                chat(109L),
            )

        val expected =
            allChats.filter { candidate ->
                candidate.folderName.isNotBlank() ||
                    folders.any { folder ->
                        ChatFolderPolicy.isChatInFolder(
                            chat = candidate,
                            folder = folder,
                            serverFolderChatIds = folderChatIdsMap[folder.id].orEmpty(),
                        )
                    }
            }
        val actual = ChatFolderPolicy.filterForFoldersOverview(allChats, folders, folderChatIdsMap)

        assertEquals(expected, actual)
        assertEquals(listOf(100L, 101L, 102L, 103L, 105L, 106L, 107L), actual.map { it.id })
        assertEquals(
            listOf(106L, 107L),
            ChatFolderPolicy.filterForFoldersOverview(allChats, emptyList(), folderChatIdsMap).map { it.id },
        )
        assertTrue(ChatFolderPolicy.filterForFoldersOverview(emptyList(), folders, folderChatIdsMap).isEmpty())
    }

    @Test
    fun filterAndSortForFolderAndOverviewNeverRescanIdListsPerChat() {
        val chatCount = 500
        val folderCount = 10
        val serverIdsPerFolder = 100
        val pinnedIdsPerFolder = 20
        val allChats = (1L..chatCount.toLong()).map { id -> chat(id = id, type = ChatType.DIRECT) }

        val countingServerLists = mutableMapOf<Int, CountingList<Long>>()
        val countingPinnedLists = mutableMapOf<Int, CountingList<Long>>()
        val folders = mutableListOf<ChatFolderModel>()

        for (f in 1..folderCount) {
            val matchedStart = 300L + (f - 1) * 20L + 1L
            val serverList =
                CountingList(
                    (0 until 80).map { 10_000L + f * 1000L + it } +
                        (0 until (serverIdsPerFolder - 80)).map { matchedStart + it },
                )
            val pinnedList =
                CountingList(
                    (0 until 10).map { 20_000L + f * 1000L + it } +
                        (0 until (pinnedIdsPerFolder - 10)).map { matchedStart + it },
                )
            countingServerLists[f] = serverList
            countingPinnedLists[f] = pinnedList
            folders.add(ChatFolderModel(id = f, title = "Folder $f", pinnedChatIds = pinnedList))
        }

        val singleFolderResult =
            ChatFolderPolicy.filterAndSortForFolder(
                allChats = allChats,
                folder = folders.first(),
                serverFolderChatIds = countingServerLists[1]!!,
            )
        assertEquals(20, singleFolderResult.size)
        assertTrue(
            "Expected <= $serverIdsPerFolder server list reads, got ${countingServerLists[1]!!.elementReads}",
            countingServerLists[1]!!.elementReads <= serverIdsPerFolder,
        )
        assertTrue(
            "Expected <= $pinnedIdsPerFolder pinned list reads, got ${countingPinnedLists[1]!!.elementReads}",
            countingPinnedLists[1]!!.elementReads <= pinnedIdsPerFolder,
        )

        val overviewServerLists = mutableMapOf<Int, CountingList<Long>>()
        val overviewPinnedLists = mutableMapOf<Int, CountingList<Long>>()
        val overviewFolders =
            folders.map { folder ->
                val sList = CountingList(countingServerLists[folder.id]!!.toList())
                val pList = CountingList(countingPinnedLists[folder.id]!!.toList())
                overviewServerLists[folder.id] = sList
                overviewPinnedLists[folder.id] = pList
                folder.copy(pinnedChatIds = pList)
            }

        val overviewResult =
            ChatFolderPolicy.filterForFoldersOverview(
                allChats = allChats,
                folders = overviewFolders,
                folderChatIdsByFolderId = overviewServerLists,
            )
        assertEquals(200, overviewResult.size)
        for (f in 1..folderCount) {
            assertTrue(
                "Folder $f server list rescanned: ${overviewServerLists[f]!!.elementReads}",
                overviewServerLists[f]!!.elementReads <= serverIdsPerFolder,
            )
            assertTrue(
                "Folder $f pinned list rescanned: ${overviewPinnedLists[f]!!.elementReads}",
                overviewPinnedLists[f]!!.elementReads <= pinnedIdsPerFolder,
            )
        }
    }

    private fun medianMicros(
        warmup: Int = 200,
        runs: Int = 51,
        block: () -> Int,
    ): Double {
        var sink = 0
        repeat(warmup) { sink += block() }
        val samples = LongArray(runs)
        for (i in 0 until runs) {
            val start = System.nanoTime()
            sink += block()
            samples[i] = System.nanoTime() - start
        }
        assertTrue(sink > 0)
        samples.sort()
        return samples[runs / 2] / 1_000.0
    }

    private fun legacyLinearIsChatInFolder(
        candidate: ChatModel,
        folder: ChatFolderModel,
        serverIds: List<Long>,
    ): Boolean {
        val hasServerMatch =
            (candidate.folderPositions[folder.id]?.order ?: 0L) > 0L ||
                candidate.id in serverIds ||
                candidate.id in folder.pinnedChatIds ||
                candidate.id in folder.includedChatIds
        if (hasServerMatch) return true
        if (candidate.id in folder.excludedChatIds) return false
        return if (folder.rules.hasAnyCategoryInclusion()) {
            folder.rules.matches(candidate)
        } else {
            candidate.folderName.equals(folder.title, ignoreCase = true) && !candidate.isArchived
        }
    }

    private fun legacyFilterAndSortForFolder(
        chats: List<ChatModel>,
        folder: ChatFolderModel,
        serverIds: List<Long>,
    ): List<ChatModel> {
        val serverIndexById = serverIds.withIndex().associate { it.value to it.index }
        val pinnedIndexById = folder.pinnedChatIds.withIndex().associate { it.value to it.index }

        fun pinnedInFolder(chat: ChatModel): Boolean {
            val pos = chat.folderPositions[folder.id]
            return if (pos != null) pos.isPinned else chat.id in folder.pinnedChatIds
        }

        val matching = chats.filter { legacyLinearIsChatInFolder(it, folder, serverIds) }
        val sorted =
            matching.sortedWith(
                compareByDescending<ChatModel> { pinnedInFolder(it) }
                    .thenByDescending { it.folderPositions[folder.id]?.order ?: 0L }
                    .thenBy { pinnedIndexById[it.id] ?: Int.MAX_VALUE }
                    .thenBy { serverIndexById[it.id] ?: Int.MAX_VALUE }
                    .thenByDescending { it.order }
                    .thenByDescending { it.lastMessageDate }
                    .thenByDescending { it.lastMessageId },
            )
        return sorted.map { chat -> chat.copy(isPinned = pinnedInFolder(chat)) }
    }

    @Test
    fun benchmarkIndexedFolderFiltering500Chats10Folders() {
        val chatCount = 500
        val folderCount = 10
        val serverIdsPerFolder = 100
        val pinnedIdsPerFolder = 20
        val allChats = (1L..chatCount.toLong()).map { id -> chat(id = id, type = ChatType.DIRECT) }
        val folders = mutableListOf<ChatFolderModel>()
        val folderChatIdsMap = mutableMapOf<Int, List<Long>>()
        for (f in 1..folderCount) {
            val matchedStart = 300L + (f - 1) * 20L + 1L
            val serverIds =
                (0 until 80).map { 10_000L + f * 1000L + it } +
                    (0 until (serverIdsPerFolder - 80)).map { matchedStart + it }
            val pinnedIds =
                (0 until 10).map { 20_000L + f * 1000L + it } +
                    (0 until (pinnedIdsPerFolder - 10)).map { matchedStart + it }
            folders.add(ChatFolderModel(id = f, title = "Folder $f", pinnedChatIds = pinnedIds))
            folderChatIdsMap[f] = serverIds
        }

        val targetFolder = folders.first()
        val targetServerIds = folderChatIdsMap[targetFolder.id].orEmpty()
        assertEquals(
            legacyFilterAndSortForFolder(allChats, targetFolder, targetServerIds),
            ChatFolderPolicy.filterAndSortForFolder(allChats, targetFolder, targetServerIds),
        )
        assertEquals(
            allChats.filter { candidate ->
                candidate.folderName.isNotBlank() ||
                    folders.any { folder ->
                        legacyLinearIsChatInFolder(candidate, folder, folderChatIdsMap[folder.id].orEmpty())
                    }
            },
            ChatFolderPolicy.filterForFoldersOverview(allChats, folders, folderChatIdsMap),
        )

        val baselineSingleUs =
            medianMicros {
                legacyFilterAndSortForFolder(allChats, targetFolder, targetServerIds).size
            }
        val indexedSingleUs =
            medianMicros {
                ChatFolderPolicy.filterAndSortForFolder(allChats, targetFolder, targetServerIds).size
            }
        val baselineOverviewUs =
            medianMicros {
                allChats.filter { candidate ->
                    candidate.folderName.isNotBlank() ||
                        folders.any { folder ->
                            legacyLinearIsChatInFolder(candidate, folder, folderChatIdsMap[folder.id].orEmpty())
                        }
                }.size
            }
        val indexedOverviewUs =
            medianMicros {
                ChatFolderPolicy.filterForFoldersOverview(allChats, folders, folderChatIdsMap).size
            }
        println(
            "INDEXED_BENCHMARK baselineSingleUs=$baselineSingleUs indexedSingleUs=$indexedSingleUs " +
                "baselineOverviewUs=$baselineOverviewUs indexedOverviewUs=$indexedOverviewUs",
        )
        assertTrue("Indexed single-folder median took ${indexedSingleUs}us", indexedSingleUs < 50_000.0)
        assertTrue("Indexed overview median took ${indexedOverviewUs}us", indexedOverviewUs < 50_000.0)
    }
}
