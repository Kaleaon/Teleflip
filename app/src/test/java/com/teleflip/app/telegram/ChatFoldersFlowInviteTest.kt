// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.FolderUnreadCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatFoldersFlowInviteTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val sentQueries = mutableListOf<TdApi.Function<*>>()
    private val chatFolders = MutableStateFlow(listOf(ChatFolderModel(id = 7, title = "Work", includedChatIds = setOf(101L))))
    private lateinit var flow: ChatFoldersFlow

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        sentQueries.clear()
        flow =
            ChatFoldersFlow(
                scope = CoroutineScope(SupervisorJob() + testDispatcher),
                tdClient = { null },
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    when (fn) {
                        is TdApi.CheckChatFolderInviteLink ->
                            TdApi.ChatFolderInviteLinkInfo(
                                TdApi.ChatFolderInfo(0, TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false), null, -1, true, false),
                                longArrayOf(201L, 202L),
                                longArrayOf(101L),
                            )
                        is TdApi.AddChatFolderByInviteLink -> TdApi.Ok()
                        is TdApi.GetChatFolderNewChats -> TdApi.Chats(1, longArrayOf(301L))
                        is TdApi.GetChatsForChatFolderInviteLink -> TdApi.Chats(2, longArrayOf(101L, 102L))
                        is TdApi.CreateChatFolderInviteLink ->
                            TdApi.ChatFolderInviteLink("https://t.me/addlist/newSlug", fn.name, fn.chatIds)
                        is TdApi.GetChatFolderInviteLinks ->
                            TdApi.ChatFolderInviteLinks(
                                arrayOf(TdApi.ChatFolderInviteLink("https://t.me/addlist/existing", "Team", longArrayOf(101L))),
                            )
                        is TdApi.EditChatFolderInviteLink ->
                            TdApi.ChatFolderInviteLink(fn.inviteLink, fn.name, fn.chatIds)
                        is TdApi.DeleteChatFolderInviteLink -> TdApi.Ok()
                        else -> TdApi.Ok()
                    }
                },
                reportOperationError = {},
                chatFolders = chatFolders,
                folderChatIds = MutableStateFlow(emptyMap()),
                folderUnreadCounts = MutableStateFlow(emptyMap<Int, FolderUnreadCount>()),
                mutateChat = { _, _ -> false },
                mutateAllChats = { false },
                folderLoadsInFlight = mutableSetOf(),
                mainChatListPosition = { 0 },
                setMainChatListPosition = {},
                dispatchChatBatches = { _, _ -> },
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun checkAndAddChatFolderByInviteLinkSendsTdLibFunctions() {
        var previewInfo: TdApi.ChatFolderInviteLinkInfo? = null
        flow.checkChatFolderInviteLink("https://t.me/addlist/workTeam26") { result ->
            previewInfo = result.getOrNull()
        }
        assertEquals(listOf(201L, 202L), previewInfo?.missingChatIds?.toList())
        assertEquals(listOf(101L), previewInfo?.addedChatIds?.toList())

        var addSucceeded = false
        flow.addChatFolderByInviteLink("https://t.me/addlist/workTeam26", longArrayOf(201L)) { result ->
            addSucceeded = result.isSuccess
        }
        assertTrue(addSucceeded)
        val addQuery = sentQueries.filterIsInstance<TdApi.AddChatFolderByInviteLink>().single()
        assertEquals("https://t.me/addlist/workTeam26", addQuery.inviteLink)
        assertEquals(listOf(201L), addQuery.chatIds.toList())
    }

    @Test
    fun getNewAndEligibleChatsReturnsChatIds() {
        var newChats: List<Long> = emptyList()
        flow.getChatFolderNewChats(7) { result -> newChats = result.getOrThrow() }
        assertEquals(listOf(301L), newChats)

        var eligibleChats: List<Long> = emptyList()
        flow.getChatsForChatFolderInviteLink(7) { result -> eligibleChats = result.getOrThrow() }
        assertEquals(listOf(101L, 102L), eligibleChats)
    }

    @Test
    fun createListEditAndDeleteInviteLinksCallsTdLibApis() {
        var created: TdApi.ChatFolderInviteLink? = null
        flow.createChatFolderInviteLink(7, "Onboarding", longArrayOf(101L, 102L)) { result ->
            created = result.getOrThrow()
        }
        assertEquals("https://t.me/addlist/newSlug", created?.inviteLink)
        assertEquals("Onboarding", created?.name)
        assertTrue(chatFolders.value.first { it.id == 7 }.isShareable)

        var listed: List<TdApi.ChatFolderInviteLink> = emptyList()
        flow.getChatFolderInviteLinks(7) { result -> listed = result.getOrThrow() }
        assertEquals(1, listed.size)
        assertEquals("https://t.me/addlist/existing", listed[0].inviteLink)

        var edited: TdApi.ChatFolderInviteLink? = null
        flow.editChatFolderInviteLink(7, "https://t.me/addlist/existing", "Updated", longArrayOf(101L)) { result ->
            edited = result.getOrThrow()
        }
        assertEquals("Updated", edited?.name)

        var deleted = false
        flow.deleteChatFolderInviteLink(7, "https://t.me/addlist/existing") { result ->
            deleted = result.isSuccess
        }
        assertTrue(deleted)
        assertEquals(1, sentQueries.filterIsInstance<TdApi.DeleteChatFolderInviteLink>().size)
    }
}
