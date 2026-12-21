// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PresenceFlowBatchTest {
    @Test
    fun applyUserStatuses_updatesUserStatusesOnceWithoutTouchingContactsWhenRefreshDisabled() =
        runTest(UnconfinedTestDispatcher()) {
            val flow =
                PresenceFlow(
                    scope = this,
                    tdClient = { null },
                    chats = MutableStateFlow<List<ChatModel>>(emptyList()),
                    chatMap = mutableMapOf(),
                    pendingChats = mutableMapOf(),
                    supergroupToChatIdMap = BoundedCache(16),
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                    sendQuery = { TdApi.Ok() },
                    updateUserCache = {},
                    scheduleChatListFlush = {},
                    tag = "PresenceFlowBatchTest",
                )
            flow.setContacts(
                listOf(
                    ContactModel(
                        userId = 1L,
                        firstName = "Alice",
                        lastName = "",
                        phoneNumber = "",
                        username = "",
                        isOnline = false,
                    ),
                ),
            )

            val statusEmissions = mutableListOf<Map<Long, TdApi.UserStatus>>()
            val contactEmissions = mutableListOf<List<ContactModel>>()
            val statusJob = launch { flow.userStatuses.collect { statusEmissions.add(it) } }
            val contactJob = launch { flow.contacts.collect { contactEmissions.add(it) } }

            val batch =
                linkedMapOf<Long, TdApi.UserStatus>(
                    1L to TdApi.UserStatusOnline(100),
                    2L to TdApi.UserStatusRecently(),
                    3L to TdApi.UserStatusOffline(1_700_000_000),
                )
            flow.applyUserStatuses(batch, refreshContacts = false)

            // Initial emptyMap + exactly one batched emission.
            assertEquals(2, statusEmissions.size)
            assertEquals(setOf(1L, 2L, 3L), statusEmissions.last().keys)
            // No intermediate _contacts copy or emission during bulk reload.
            assertEquals(1, contactEmissions.size)
            assertFalse(flow.contacts.value.single().isOnline)

            // Re-applying equivalent batch produces zero additional emissions.
            flow.applyUserStatuses(
                mapOf(
                    1L to TdApi.UserStatusOnline(999),
                    2L to TdApi.UserStatusRecently(),
                ),
                refreshContacts = false,
            )
            assertEquals(2, statusEmissions.size)

            // When refreshContacts is enabled, contacts list is updated once.
            flow.applyUserStatuses(
                mapOf(1L to TdApi.UserStatusOnline(1000)),
                refreshContacts = true,
            )
            assertEquals(2, contactEmissions.size)
            assertTrue(flow.contacts.value.single().isOnline)

            statusJob.cancel()
            contactJob.cancel()
        }

    @Test
    fun applyBasicGroupFullInfo_recordsHideMembersAndAntiSpamRights() =
        runTest(UnconfinedTestDispatcher()) {
            val basicGroupToChatIdMap = BoundedCache<Long, Long>(16)
            basicGroupToChatIdMap[42L] = -100L
            val chatMap =
                mutableMapOf(
                    -100L to
                        ChatModel(
                            id = -100L,
                            title = "Basic group",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.GROUP,
                            avatarLetters = "BG",
                        ),
                )
            var flushes = 0
            val flow =
                PresenceFlow(
                    scope = this,
                    tdClient = { null },
                    chats = MutableStateFlow<List<ChatModel>>(emptyList()),
                    chatMap = chatMap,
                    pendingChats = mutableMapOf(),
                    supergroupToChatIdMap = BoundedCache(16),
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                    sendQuery = { TdApi.Ok() },
                    updateUserCache = {},
                    scheduleChatListFlush = { flushes++ },
                    tag = "PresenceFlowBatchTest",
                    basicGroupToChatIdMap = basicGroupToChatIdMap,
                )
            val info = TdApi.BasicGroupFullInfo()
            info.canHideMembers = true
            info.canToggleAggressiveAntiSpam = true
            flow.applyBasicGroupFullInfo(42L, info)
            assertTrue(chatMap.getValue(-100L).canHideMembers)
            assertTrue(chatMap.getValue(-100L).canToggleAggressiveAntiSpam)
            assertEquals(1, flushes)
            // Unknown basic group id is a no-op.
            flow.applyBasicGroupFullInfo(99L, TdApi.BasicGroupFullInfo())
            assertTrue(chatMap.getValue(-100L).canHideMembers)
            assertEquals(1, flushes)
        }
}
