package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MemberModerationContext
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.SessionModel
import com.teleflip.app.telegram.AccountSecurityFlow
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [28])
class DestructiveActionGuardsTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager

    private fun <T> anyNonNull(): T {
        any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
    }

    @Test
    fun terminateAllOtherSessionsRequiresConfirmationBeforeCallingTdlib() {
        val activeSessionsResult =
            AccountSecurityFlow.ActiveSessionsResult(
                sessions =
                    listOf(
                        SessionModel(
                            id = 1L,
                            isCurrent = true,
                            deviceModel = "Schok",
                            platform = "Android",
                            systemVersion = "8.1",
                            appName = "TeleFlip",
                            appVersion = "1.0",
                            ip = "127.0.0.1",
                            country = "US",
                            activeDate = "Now",
                        ),
                    ),
                inactiveSessionTtlDays = 180,
            )
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(AccountSecurityFlow.ActiveSessionsResult) -> Unit>(0)
            cb(activeSessionsResult)
            null
        }.`when`(telegramManager).loadActiveSessionsWithTtl(anyNonNull())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit>(0)
            cb(ListLoadOutcome.Success(activeSessionsResult))
            null
        }.`when`(telegramManager).loadActiveSessionsWithTtlOutcome(anyNonNull())

        val dialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchProfilePhotoPicker(): Boolean = false

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )

        dialogs.showActiveSessionsMenu()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val menuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menuDialog)

        menuDialog!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).terminateAllOtherSessions(anyNonNull())

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Key 3 must open confirmation PromptDialog", confirmDialog)
        assertTrue(confirmDialog!!.findViewById<Button>(R.id.btn_prompt_negative).hasFocus())

        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).terminateAllOtherSessions(anyNonNull())

        menuDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val secondConfirm = ShadowDialog.getLatestDialog() as PromptDialog
        secondConfirm.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        verify(telegramManager).terminateAllOtherSessions(anyNonNull())
    }

    @Test
    fun closePollRequiresConfirmationBeforeCallingStopPoll() {
        `when`(telegramManager.currentUser).thenReturn(MutableStateFlow(null))
        val actions =
            MediaMessageActions(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                saveMessageToDevice = {},
                requestVideoNotePermissions = {},
            )
        val pollMsg =
            MessageModel(
                id = 500L,
                chatId = 10L,
                senderName = "Me",
                text = "",
                time = "12:00",
                isOutbound = true,
                mediaType = MediaType.POLL,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        pollQuestion = "Lunch?",
                        pollOptions = listOf(PollOption(text = "Tacos", id = "0"), PollOption(text = "Pizza", id = "1")),
                        pollIsAnonymous = true,
                        pollIsClosed = false,
                    ),
            )

        actions.showPollVoteMenu(pollMsg)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val menuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menuDialog)

        // Options: 1=Tacos, 2=Pizza, 3=Close / Stop Poll
        menuDialog!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).stopPoll(anyLong(), anyLong())

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Close / Stop Poll must open confirmation PromptDialog", confirmDialog)
        assertTrue(confirmDialog!!.findViewById<Button>(R.id.btn_prompt_negative).hasFocus())

        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).stopPoll(anyLong(), anyLong())

        menuDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val secondConfirm = ShadowDialog.getLatestDialog() as PromptDialog
        secondConfirm.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        verify(telegramManager).stopPoll(10L, 500L)
    }

    @Test
    fun groupAdminRemovePhotoAndRemoveMemberRequireConfirmation() {
        val chat =
            ChatModel(
                id = 77L,
                title = "Team",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                avatarLetters = "T",
                chatType = ChatType.GROUP,
            )
        val groupInfo =
            GroupInfoEditPolicy.Info(
                title = "Team",
                description = "Desc",
                canEdit = true,
                hasPhoto = true,
            )
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(GroupInfoEditPolicy.Info?, String?) -> Unit>(1)
            cb(groupInfo, null)
            null
        }.`when`(telegramManager).loadGroupInfo(anyLong(), anyNonNull())

        val member = GroupMember(userId = 42L, name = "Bob", isAdmin = false, isCreator = false)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(MemberModerationContext?, String?) -> Unit>(2)
            cb(null, null)
            null
        }.`when`(telegramManager).loadMemberModerationContext(anyLong(), anyLong(), anyNonNull())

        val groupDialogs =
            GroupAdminDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : GroupAdminHost {
                        override fun showAddMember(chat: ChatModel) = Unit

                        override fun showInviteLinks(chat: ChatModel) = Unit

                        override fun showJoinRequests(chat: ChatModel) = Unit

                        override fun showChatStatistics(chat: ChatModel) = Unit

                        override fun showChatBoost(chat: ChatModel) = Unit

                        override fun showRecentActions(chat: ChatModel) = Unit

                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchGroupPhotoPicker(chatId: Long): Boolean = false
                    },
            )

        // 1. Remove Photo (option 4: Rename, Edit Description, Change Photo, Remove Photo)
        groupDialogs.showGroupInfoEditMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val editMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(editMenu)

        editMenu!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).removeGroupPhoto(anyLong(), anyNonNull())

        val photoConfirm = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Remove Photo must open confirmation PromptDialog", photoConfirm)
        assertTrue(photoConfirm!!.findViewById<Button>(R.id.btn_prompt_negative).hasFocus())
        photoConfirm.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager).removeGroupPhoto(anyLong(), anyNonNull())

        // 2. Remove Member (option 3: Message Bob, Promote to Admin, Remove from Team, Ban)
        val method =
            GroupAdminDialogs::class.java.getDeclaredMethod(
                "showMemberAdminActionsMenu",
                ChatModel::class.java,
                GroupMember::class.java,
            )
        method.isAccessible = true
        method.invoke(groupDialogs, chat, member)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val memberMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(memberMenu)
        memberMenu!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).removeChatMember(anyLong(), anyLong(), anyNonNull())

        val removeConfirm = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Remove member must open confirmation PromptDialog", removeConfirm)
        assertTrue(removeConfirm!!.findViewById<Button>(R.id.btn_prompt_negative).hasFocus())
        removeConfirm.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager, never()).removeChatMember(anyLong(), anyLong(), anyNonNull())

        memberMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val confirmAgain = ShadowDialog.getLatestDialog() as PromptDialog
        confirmAgain.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        verify(telegramManager).removeChatMember(anyLong(), anyLong(), anyNonNull())
    }

    @Test
    fun accessibilityDeleteActionSchedulesUndoInsteadOfDeletingImmediately() {
        val scheduledDeletes = mutableListOf<MessageModel>()
        val actions =
            AccessibilityActions(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                host =
                    object : AccessibilityActionsHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun archiveOrUnarchiveChat(chat: ChatModel) = Unit

                        override fun startReply(msg: MessageModel) = Unit

                        override fun jumpToQuotedMessage(quotedMessageId: Long): Boolean = false

                        override fun showReactionPicker(msg: MessageModel) = Unit

                        override fun deleteMessageWithUndo(msg: MessageModel) {
                            scheduledDeletes.add(msg)
                        }

                        override fun transcribeVoice(msg: MessageModel) = Unit

                        override fun playVoice(msg: MessageModel) = Unit

                        override fun openLinks(msg: MessageModel) = Unit

                        override fun activeChatListTarget(): ChatListTarget = ChatListTarget.Main
                    },
            )
        val msg =
            MessageModel(
                id = 123L,
                chatId = 45L,
                senderName = "Me",
                text = "Delete me",
                time = "12:00",
                isOutbound = true,
            )

        assertTrue(actions.handleMessageAccessibilityAction(R.id.action_message_delete, msg))
        assertEquals(listOf(msg), scheduledDeletes)
        verify(telegramManager, never()).deleteMessage(anyLong(), anyLong())
    }

    @Test
    fun chatDeleteRefreshFlowHidesPendingDeletedMessageAndRestoresOnUndo() {
        val chat =
            ChatModel(
                id = 55L,
                title = "Alice",
                lastMessage = "Undoable",
                time = "12:00",
                unreadCount = 0,
                avatarLetters = "A",
                chatType = ChatType.DIRECT,
            )
        val msg1 = MessageModel(id = 1L, chatId = 55L, senderName = "Alice", text = "Keep", time = "12:00", isOutbound = false)
        val msg2 = MessageModel(id = 2L, chatId = 55L, senderName = "Me", text = "Undoable", time = "12:01", isOutbound = true)
        `when`(telegramManager.messages).thenReturn(MutableStateFlow(mapOf(55L to listOf(msg1, msg2))))

        val submittedLists = mutableListOf<List<MessageModel>>()
        val adapter = mock(MessageAdapter::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val list = invocation.getArgument<List<MessageModel>>(0)
            submittedLists.add(list)
            null
        }.`when`(adapter).submitList(anyNonNull())

        val controller =
            PendingActionUndoController(
                scope = TestScope(UnconfinedTestDispatcher()),
                onCommit = {},
                onUndo = {},
            )
        val flow =
            ChatDeleteRefreshFlow(
                activity = activity,
                state =
                    ChatDeleteRefreshState(
                        currentScreen = { Screen.CONVERSATION },
                        activeChat = { chat },
                        telegramManager = { telegramManager },
                        pendingUndoController = { controller },
                        chatListAdapter = { null },
                        messageAdapter = { adapter },
                    ),
                actions =
                    ChatDeleteRefreshActions(
                        commitActiveInputEngines = {},
                        showChatListScreen = {},
                        filterChatsForCurrentTab = { it },
                    ),
            )

        controller.schedule(PendingUndoAction.DeleteMessage(chatId = 55L, messageId = 2L))
        flow.refreshVisibleConversationMessages(55L)
        assertEquals(listOf(msg1), submittedLists.last())

        controller.undo()
        flow.refreshVisibleConversationMessages(55L)
        assertEquals(listOf(msg1, msg2), submittedLists.last())
    }
}
