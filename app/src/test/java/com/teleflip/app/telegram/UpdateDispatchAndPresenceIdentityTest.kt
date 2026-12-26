// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateDispatchAndPresenceIdentityTest {
    private fun baseChat(
        id: Long,
        chatType: ChatType = ChatType.GROUP,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = chatType,
            avatarLetters = "C",
        )

    @Test
    fun presenceFlow_applyBasicGroupFullInfo_flushesWithNeedsSortFalseAndSkipsDuplicate() =
        runTest(UnconfinedTestDispatcher()) {
            val basicGroupToChatIdMap = BoundedCache<Long, Long>(16)
            basicGroupToChatIdMap[7L] = -700L
            val initial = baseChat(-700L, ChatType.GROUP)
            val chatMap = mutableMapOf(-700L to initial)
            val flushNeedsSort = mutableListOf<Boolean>()

            val flow =
                PresenceFlow(
                    scope = this,
                    tdClient = { null },
                    chats = MutableStateFlow(emptyList()),
                    chatMap = chatMap,
                    pendingChats = mutableMapOf(),
                    supergroupToChatIdMap = BoundedCache(16),
                    userCache = BoundedCache(16),
                    sendQuery = { TdApi.Ok() },
                    updateUserCache = {},
                    scheduleChatListFlush = { needsSort -> flushNeedsSort.add(needsSort) },
                    tag = "Test",
                    basicGroupToChatIdMap = basicGroupToChatIdMap,
                )

            val info =
                TdApi.BasicGroupFullInfo().apply {
                    canHideMembers = true
                    canToggleAggressiveAntiSpam = true
                    creatorUserId = 42L
                }
            flow.applyBasicGroupFullInfo(7L, info)

            val afterFirst = chatMap[-700L]!!
            assertNotSame(initial, afterFirst)
            assertTrue(afterFirst.canHideMembers)
            assertTrue(afterFirst.canToggleAggressiveAntiSpam)
            assertEquals(listOf(false), flushNeedsSort)

            // Re-applying identical BasicGroupFullInfo must preserve === identity and trigger 0 flushes.
            flow.applyBasicGroupFullInfo(7L, info)
            assertSame(afterFirst, chatMap[-700L])
            assertEquals(listOf(false), flushNeedsSort)
        }

    @Test
    fun presenceFlow_applySecretChatState_flushesWithNeedsSortFalseAndSkipsDuplicate() =
        runTest(UnconfinedTestDispatcher()) {
            val initial = baseChat(-9900L, ChatType.DIRECT).copy(isSecretChat = true, secretChatId = 99)
            val chatMap = mutableMapOf(-9900L to initial)
            val flushNeedsSort = mutableListOf<Boolean>()

            val flow =
                PresenceFlow(
                    scope = this,
                    tdClient = { null },
                    chats = MutableStateFlow(emptyList()),
                    chatMap = chatMap,
                    pendingChats = mutableMapOf(),
                    supergroupToChatIdMap = BoundedCache(16),
                    userCache = BoundedCache(16),
                    sendQuery = { TdApi.Ok() },
                    updateUserCache = {},
                    scheduleChatListFlush = { needsSort -> flushNeedsSort.add(needsSort) },
                    tag = "Test",
                )

            val secretChat =
                TdApi.SecretChat().apply {
                    id = 99
                    isOutbound = true
                    layer = 144
                    state = TdApi.SecretChatStateReady()
                }
            flow.applySecretChatState(secretChat)

            val afterFirst = chatMap[-9900L]!!
            assertNotSame(initial, afterFirst)
            assertEquals(144, afterFirst.secretChatLayer)
            assertEquals(listOf(false), flushNeedsSort)

            // Re-applying identical SecretChat must preserve === identity and trigger 0 flushes.
            flow.applySecretChatState(secretChat)
            assertSame(afterFirst, chatMap[-9900L])
            assertEquals(listOf(false), flushNeedsSort)
        }

    @Test
    fun fullInfoDispatchHelpers_skipCopyWhenDuplicateAndNormalizeOnReset() {
        val chats =
            mutableMapOf(
                -1001L to baseChat(-1001L, ChatType.CHANNEL),
                55L to baseChat(55L, ChatType.DIRECT),
            )
        var mutations = 0
        val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean = { chatId, transform ->
            val current = chats[chatId]
            if (current != null) {
                val updated = transform(current)
                if (updated !== current) {
                    chats[chatId] = updated
                    mutations++
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }

        // CommunityFullInfo: applies once, skips duplicate.
        val communityUpdate =
            TdApi.UpdateCommunityFullInfo(
                99L,
                TdApi.CommunityFullInfo().apply {
                    addChatRequestCount = 2
                    this.chats =
                        arrayOf(
                            TdApi.CommunityChat().apply {
                                chatId = -1001L
                                isHidden = true
                                canViewHistory = false
                            },
                        )
                },
            )
        applyCommunityFullInfo(mutateChat, communityUpdate)
        val afterCommunity = chats[-1001L]!!
        assertEquals(1, mutations)
        assertTrue(afterCommunity.isInCommunity)
        assertTrue(afterCommunity.isHiddenInCommunity)
        assertTrue(afterCommunity.communityHistoryHidden)
        assertEquals(2, afterCommunity.communityAddChatRequestCount)

        applyCommunityFullInfo(mutateChat, communityUpdate)
        assertSame(afterCommunity, chats[-1001L])
        assertEquals(1, mutations)

        // SupergroupFullInfo: applies once, skips duplicate, normalizes on reset.
        val sgChat = baseChat(-1002L, ChatType.CHANNEL)
        chats[-1002L] = sgChat
        val sgInfo =
            TdApi.SupergroupFullInfo().apply {
                administratorCount = 4
                bannedCount = 2
                canGetStatistics = true
                canGetMembers = true
            }
        applySupergroupFullInfo(mutateChat, -1002L, sgInfo)
        val afterSg = chats[-1002L]!!
        assertNotSame(sgChat, afterSg)
        assertEquals(2, mutations)
        assertEquals(4, afterSg.administratorCount)
        assertEquals(2, afterSg.bannedCount)
        assertTrue(afterSg.canGetStatistics)

        applySupergroupFullInfo(mutateChat, -1002L, sgInfo)
        assertSame(afterSg, chats[-1002L])
        assertEquals(2, mutations)

        val defaultSgInfo = TdApi.SupergroupFullInfo().apply { canGetMembers = true }
        applySupergroupFullInfo(mutateChat, -1002L, defaultSgInfo)
        assertNull(chats[-1002L]!!.secondaryMetadata)
        assertEquals(3, mutations)

        // UserFullInfo: applies once, skips duplicate.
        val userChat = chats[55L]!!
        val userInfo =
            TdApi.UserFullInfo().apply {
                groupInCommonCount = 3
                canBeCalled = true
                supportsVideoCalls = true
                hasPrivateCalls = true
            }
        applyUserFullInfo(mutateChat, 55L, userInfo)
        val afterUser = chats[55L]!!
        assertNotSame(userChat, afterUser)
        assertEquals(4, mutations)
        assertEquals(3, afterUser.groupInCommonCount)
        assertTrue(afterUser.privateCalls)

        applyUserFullInfo(mutateChat, 55L, userInfo)
        assertSame(afterUser, chats[55L])
        assertEquals(4, mutations)
    }

    @Test
    fun userCacheFlow_updateUserCache_skipsCopyWhenUnchangedAndNormalizesOnReset() {
        val base = baseChat(10L, ChatType.DIRECT)
        val chatMap = mutableMapOf(10L to base)
        val chatIdToUserId = BoundedCache<Long, Long>(16).apply { this[10L] = 10L }
        var flushes = 0
        val flow =
            UserCacheFlow(
                userCache = BoundedCache(16),
                subscriberCache = BoundedCache(16),
                userPhoneCache = BoundedCache(16),
                chatIdToUserId = chatIdToUserId,
                chatMap = chatMap,
                pendingChats = mutableMapOf(),
                messages = MutableStateFlow(emptyMap()),
                applyUserStatus = { _, _ -> },
                scheduleChatListFlush = { flushes++ },
                removePendingSenderRefs = { null },
            )
        val plainUser =
            TdApi.User().apply {
                id = 10L
                firstName = "Alice"
                haveAccess = true
                type = TdApi.UserTypeRegular()
            }

        // Plain user with all default flags preserves === identity and triggers 0 flushes.
        flow.updateUserCache(plainUser)
        assertSame(base, chatMap[10L])
        assertEquals(0, flushes)

        val verifiedUser =
            TdApi.User().apply {
                id = 10L
                firstName = "Alice"
                haveAccess = true
                type = TdApi.UserTypeRegular()
                verificationStatus = TdApi.VerificationStatus().apply { isVerified = true }
                languageCode = "en"
            }
        flow.updateUserCache(verifiedUser)
        val updated = chatMap[10L]!!
        assertNotSame(base, updated)
        assertEquals(1, flushes)
        assertTrue(updated.isVerified)
        assertEquals("en", updated.userLanguageCode)

        // Updating with the same user again preserves === identity and triggers 0 flushes.
        flow.updateUserCache(verifiedUser)
        assertSame(updated, chatMap[10L])
        assertEquals(1, flushes)

        // Resetting back to plainUser clears secondaryMetadata back to null.
        flow.updateUserCache(plainUser)
        val reset = chatMap[10L]!!
        assertNotSame(updated, reset)
        assertEquals(2, flushes)
        assertFalse(reset.isVerified)
        assertNull(reset.secondaryMetadata)
    }
}
