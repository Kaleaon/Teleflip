package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.WallpaperOption
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.DownloadProgress
import com.teleflip.app.telegram.LoadState
import com.teleflip.app.telegram.MessageLoadKey
import com.teleflip.app.telegram.PaidMessageSendError
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LifecycleCollectorGatingTest {
    private class RecordingTextView(context: Context) : TextView(context) {
        val announcements = mutableListOf<String>()

        @Suppress("DEPRECATION")
        override fun announceForAccessibility(text: CharSequence?) {
            announcements.add(text?.toString().orEmpty())
            super.announceForAccessibility(text)
        }
    }

    private class FakeTelegramFlows {
        val authState = MutableStateFlow<AuthState>(AuthState.Initial)
        val operationError = MutableStateFlow<String?>(null)
        val connectionState = MutableStateFlow("Connected")
        val isAuthQueryInProgressFlow = MutableStateFlow(false)
        val failoverStatus = MutableStateFlow<String?>(null)
        val chatFolders = MutableStateFlow<List<ChatFolderModel>>(emptyList())
        val folderUnreadCounts = MutableStateFlow<Map<Int, FolderUnreadCount>>(emptyMap())
        val folderChatIds = MutableStateFlow<Map<Int, List<Long>>>(emptyMap())
        val slowModeStates = MutableStateFlow<Map<Long, SlowModeState>>(emptyMap())
        val chatWallpapers = MutableStateFlow<Map<Long, WallpaperOption>>(emptyMap())
        val chatThemes = MutableStateFlow<Map<Long, String>>(emptyMap())
        val chats = MutableStateFlow<List<ChatModel>>(emptyList())
        val chatListLoadState = MutableStateFlow(LoadState.IDLE)
        val messages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
        val messageLoadStates = MutableStateFlow<Map<MessageLoadKey, LoadState>>(emptyMap())
        val downloadProgress = MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap())
        val activeCall = MutableStateFlow<ActiveCall?>(null)
        val chatActions = MutableStateFlow<Map<Long, String>>(emptyMap())
        val userStatuses = MutableStateFlow<Map<Long, TdApi.UserStatus>>(emptyMap())
        val activeSavedMessagesFilter = MutableStateFlow(SavedMessagesFilter())
        val savedMessagesScopedMessages = MutableStateFlow<List<MessageModel>>(emptyList())
        val outgoingPaidMessageStarCounts = MutableStateFlow<Map<Long, Long>>(emptyMap())
        val paidMessageSendError = MutableStateFlow<PaidMessageSendError?>(null)

        fun toMockManager(): TelegramManager {
            val tm = mock(TelegramManager::class.java)
            `when`(tm.authState).thenReturn(authState)
            `when`(tm.operationError).thenReturn(operationError)
            `when`(tm.connectionState).thenReturn(connectionState)
            `when`(tm.isAuthQueryInProgressFlow).thenReturn(isAuthQueryInProgressFlow)
            `when`(tm.failoverStatus).thenReturn(failoverStatus)
            `when`(tm.chatFolders).thenReturn(chatFolders)
            `when`(tm.folderUnreadCounts).thenReturn(folderUnreadCounts)
            `when`(tm.folderChatIds).thenReturn(folderChatIds)
            `when`(tm.slowModeStates).thenReturn(slowModeStates)
            `when`(tm.chatWallpapers).thenReturn(chatWallpapers)
            `when`(tm.chatThemes).thenReturn(chatThemes)
            `when`(tm.chats).thenReturn(chats)
            `when`(tm.chatListLoadState).thenReturn(chatListLoadState)
            `when`(tm.messages).thenReturn(messages)
            `when`(tm.messageLoadStates).thenReturn(messageLoadStates)
            `when`(tm.downloadProgress).thenReturn(downloadProgress)
            `when`(tm.activeCall).thenReturn(activeCall)
            `when`(tm.chatActions).thenReturn(chatActions)
            `when`(tm.userStatuses).thenReturn(userStatuses)
            `when`(tm.activeSavedMessagesFilter).thenReturn(activeSavedMessagesFilter)
            `when`(tm.savedMessagesScopedMessages).thenReturn(savedMessagesScopedMessages)
            `when`(tm.outgoingPaidMessageStarCounts).thenReturn(outgoingPaidMessageStarCounts)
            `when`(tm.paidMessageSendError).thenReturn(paidMessageSendError)
            return tm
        }
    }

    private class Harness(
        val controller: org.robolectric.android.controller.ActivityController<AppCompatActivity>,
        val activity: AppCompatActivity,
        val flows: FakeTelegramFlows,
        val tvConnectionStatus: RecordingTextView,
        val inCallScreen: InCallScreen,
        val messageAdapter: MessageAdapter,
        val chatListAdapter: ChatListAdapter,
    ) {
        var currentScreen: Screen = Screen.CHAT_LIST
        var activeChat: ChatModel? = null
        var lastHandledCallId: Int? = null
        var filterChatsCalls: Int = 0
        var renderFolderTabsCalls: Int = 0
        var updatePinnedBannerCalls: Int = 0
        var updateInCallUiCalls: Int = 0
        var showInCallCalls: Int = 0
    }

    private fun buildHarness(): Harness {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val mainContainer = FrameLayout(activity)
        val childRoot = FrameLayout(activity)
        val tvConnectionStatus =
            RecordingTextView(activity).apply {
                id = R.id.tv_connection_status
            }
        childRoot.addView(tvConnectionStatus)
        mainContainer.addView(childRoot)
        activity.setContentView(mainContainer)

        val flows = FakeTelegramFlows()
        val tm = flows.toMockManager()
        val inCallScreen = mock(InCallScreen::class.java)
        val messageAdapter = mock(MessageAdapter::class.java)
        `when`(messageAdapter.progressByFileId).thenReturn(emptyMap())
        `when`(messageAdapter.currentList).thenReturn(emptyList())
        val chatListAdapter = mock(ChatListAdapter::class.java)

        val harness =
            Harness(
                controller = controller,
                activity = activity,
                flows = flows,
                tvConnectionStatus = tvConnectionStatus,
                inCallScreen = inCallScreen,
                messageAdapter = messageAdapter,
                chatListAdapter = chatListAdapter,
            )
        createStateFlow(harness, tm, mainContainer).observeTelegramState()
        return harness
    }

    private fun createStateFlow(
        harness: Harness,
        tm: TelegramManager,
        mainContainer: FrameLayout,
    ): TelegramStateFlow {
        val undoFlow = mock(UndoFlow::class.java)
        val undoController =
            PendingActionUndoController(
                scope = harness.activity.lifecycleScope,
                onCommit = {},
                onUndo = {},
                countdownSeconds = 1,
                tickDelayMs = 20L,
            )
        return TelegramStateFlow(
            activity = harness.activity,
            stateA =
                TelegramStateStateA(
                    telegramManager = { tm },
                    currentScreen = { harness.currentScreen },
                    setPendingRegisterFirstName = {},
                    setPendingRegisterLastName = {},
                    pendingTargetChatId = { 0L },
                    setPendingTargetChatId = {},
                    pendingOpenMissedCalls = { false },
                    setPendingOpenMissedCalls = {},
                    mainContainer = { mainContainer },
                ),
            stateB =
                TelegramStateStateB(
                    isFoldersTabSelected = { false },
                    activeFolderId = { null },
                    setActiveFolderId = {},
                    setActiveFolderFilter = {},
                    activeChat = { harness.activeChat },
                    setActiveChat = { harness.activeChat = it },
                    chatListAdapter = { harness.chatListAdapter },
                    rvChats = { null },
                    focusedChatId = { null },
                ),
            stateC =
                TelegramStateStateC(
                    setFocusedChatId = {},
                    tabDebounceJob = { null },
                    messageAdapter = { harness.messageAdapter },
                    rvMessages = { null },
                    etComposeInput = { null },
                    focusedMessageId = { null },
                    pendingTargetMessageId = { null },
                    setPendingTargetMessageId = {},
                    initialConversationScrollDone = { true },
                ),
            stateD =
                TelegramStateStateD(
                    setInitialConversationScrollDone = {},
                    lastAutoLoadedOldestMsgId = { 0L },
                    setLastAutoLoadedOldestMsgId = {},
                    lastHandledCallId = { harness.lastHandledCallId },
                    setLastHandledCallId = { harness.lastHandledCallId = it },
                ),
            actionsA =
                TelegramStateActionsA(
                    showLoginScreen = {},
                    openConversation = {},
                    showCallsScreen = {},
                    showChatListScreen = {},
                    showToast = { _, _ -> },
                    updateLoginConnectionState = {},
                    updateLoginProgressState = {},
                    loginStatusOwnedByAuthState = { false },
                    visibleFolders = { it },
                ),
            actionsB = createStateActionsB(harness),
            actionsC =
                TelegramStateActionsC(
                    updateActiveCallOverlay = {},
                    restoreCurrentScreenSoftkeys = {},
                ),
            siblings = createStateSiblings(harness, undoFlow, undoController),
        )
    }

    private fun createStateActionsB(harness: Harness): TelegramStateActionsB =
        TelegramStateActionsB(
            renderChatFolderTabs = { _, _ -> harness.renderFolderTabsCalls++ },
            applyChatFilterAndDebounce = { _, _, _ -> },
            startSlowModeTicker = {},
            filterChatsForCurrentTab = { list ->
                harness.filterChatsCalls++
                list
            },
            isTabViewFocused = { false },
            updatePinnedMessageBanner = { _, _ -> harness.updatePinnedBannerCalls++ },
            markVisibleConversationRead = {},
            updateInCallUI = { harness.updateInCallUiCalls++ },
            showInCallScreen = { harness.showInCallCalls++ },
        )

    private fun createStateSiblings(
        harness: Harness,
        undoFlow: UndoFlow,
        undoController: PendingActionUndoController,
    ): TelegramStateSiblings =
        TelegramStateSiblings(
            sessionBackupDialogs = { mock(SessionBackupDialogs::class.java) },
            selfUpdateReportFlow = { mock(SelfUpdateReportFlow::class.java) },
            shareDeepLinkDialogs = { mock(ShareDeepLinkDialogs::class.java) },
            chatFolderTabs = { mock(ChatFolderTabs::class.java) },
            chatFolderAppearanceDialogs = { mock(ChatFolderAppearanceDialogs::class.java) },
            undoFlow = { undoFlow },
            pendingUndoController = { undoController },
            inCallScreen = { harness.inCallScreen },
        )

    private fun sampleChat(
        id: Long,
        title: String = "Chat $id",
        isForum: Boolean = false,
        activeTopicId: Long = 0L,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "hi",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "CH",
            isForum = isForum,
            activeTopicId = activeTopicId,
        )

    private fun sampleMessage(
        id: Long,
        chatId: Long,
        text: String = "msg $id",
        threadId: Long = 0L,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.SENT,
            messageThreadId = threadId,
        )

    @Test
    fun stoppedActivityExecutesZeroUiCollectorsDuring50EmissionBurstAndCatchesUpOnStart() {
        val h = buildHarness()
        val chatA = sampleChat(100L)
        h.flows.chats.value = listOf(chatA)
        h.flows.chatFolders.value = listOf(ChatFolderModel(1, "Work"))
        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, h.filterChatsCalls)
        assertEquals(1, h.renderFolderTabsCalls)
        assertEquals(listOf("Connection status: Connected"), h.tvConnectionStatus.announcements)

        // Move to STOPPED and emit 50 updates across chats, messages, folders, downloads, connectionState
        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()

        val filterCallsBeforeStop = h.filterChatsCalls
        val folderCallsBeforeStop = h.renderFolderTabsCalls
        val pinnedCallsBeforeStop = h.updatePinnedBannerCalls
        reset(h.chatListAdapter, h.messageAdapter)
        `when`(h.messageAdapter.progressByFileId).thenReturn(emptyMap())
        `when`(h.messageAdapter.currentList).thenReturn(emptyList())

        for (i in 1..50) {
            h.flows.chats.value = listOf(sampleChat(100L, title = "Chat $i"))
            h.flows.messages.value = mapOf(100L to listOf(sampleMessage(i.toLong(), 100L)))
            h.flows.chatFolders.value = listOf(ChatFolderModel(1, "Work $i"))
            h.flows.downloadProgress.value = mapOf(i to DownloadProgress(i, 50L, 100L, true, false))
            h.flows.connectionState.value = "Syncing $i"
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Zero filterChatsForCurrentTab while STOPPED", filterCallsBeforeStop, h.filterChatsCalls)
        assertEquals("Zero renderChatFolderTabs while STOPPED", folderCallsBeforeStop, h.renderFolderTabsCalls)
        assertEquals("Zero updatePinnedMessageBanner while STOPPED", pinnedCallsBeforeStop, h.updatePinnedBannerCalls)
        assertEquals("Zero accessibility announcements while STOPPED", 1, h.tvConnectionStatus.announcements.size)
        verify(h.chatListAdapter, never()).submitList(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.any())

        // Return to STARTED — StateFlow replay delivers latest values once
        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Replay catches up chats on onStart", filterCallsBeforeStop + 1, h.filterChatsCalls)
        assertEquals("Replay catches up changed folders on onStart", folderCallsBeforeStop + 1, h.renderFolderTabsCalls)
        assertEquals("Syncing 50", h.tvConnectionStatus.text.toString())
        assertEquals(2, h.tvConnectionStatus.announcements.size)
        assertEquals("Connection status: Syncing 50", h.tvConnectionStatus.announcements.last())

        // Stop and restart again with UNCHANGED connectionState and UNCHANGED folders
        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        val folderCallsAfterCatchup = h.renderFolderTabsCalls
        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Unchanged folders must not rebuild tabs on restart", folderCallsAfterCatchup, h.renderFolderTabsCalls)
        assertEquals("Unchanged connectionState must not re-announce on restart", 2, h.tvConnectionStatus.announcements.size)

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun unrelatedChatMessagesSuppressSubmitListAndPinnedBannerAcross50Emissions() {
        val h = buildHarness()
        val chatA = sampleChat(10L)
        val initialListA = listOf(sampleMessage(1L, 10L, "Hello A"))
        h.currentScreen = Screen.CONVERSATION
        h.activeChat = chatA
        h.flows.messages.value = mapOf(10L to initialListA)

        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, h.updatePinnedBannerCalls)
        verify(h.messageAdapter, times(1)).submitList(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.any())

        // Emit 50 updates for unrelated chat B while keeping chat A's list reference intact
        for (i in 1..50) {
            h.flows.messages.value =
                mapOf(
                    10L to initialListA,
                    20L to listOf(sampleMessage(1000L + i, 20L, "Busy group $i")),
                )
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals("Zero extra pinned banner scans for unrelated chat B", 1, h.updatePinnedBannerCalls)
        verify(h.messageAdapter, times(1)).submitList(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.any())

        // Now emit a new list reference for active chat A — must render immediately
        val updatedListA = initialListA + sampleMessage(2L, 10L, "Reply A")
        h.flows.messages.value = mapOf(10L to updatedListA, 20L to listOf(sampleMessage(2000L, 20L)))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, h.updatePinnedBannerCalls)
        verify(h.messageAdapter, times(2)).submitList(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.any())

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun presenceStatusCollectorsPauseWhenStoppedAndResumeOnStart() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        val flows = FakeTelegramFlows()
        val tm = flows.toMockManager()
        val directChat = sampleChat(500L)
        `when`(tm.getDirectChatUserId(500L)).thenReturn(77L)
        var actionLabel = ""
        `when`(tm.getActiveChatAction(500L, 0L)).thenAnswer { actionLabel }
        `when`(tm.getUserStatus(77L)).thenReturn(TdApi.UserStatusOnline(Int.MAX_VALUE))

        val tvSubtitle = TextView(activity)
        val presenceFlow =
            ConversationPresenceReadFlow(
                activity = activity,
                telegramManager = { tm },
                scope = { activity.lifecycleScope },
                currentScreen = { Screen.CONVERSATION },
                activeChat = { directChat },
                tvConvSubtitle = { tvSubtitle },
            )
        presenceFlow.startConversationStatusUpdates(directChat)
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Online", tvSubtitle.text.toString())

        // Move to STOPPED and emit chatActions + userStatuses
        controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()

        actionLabel = "typing..."
        flows.chatActions.value = mapOf(500L to "typing...")
        flows.userStatuses.value = mapOf(77L to TdApi.UserStatusOffline(1_700_000_000))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("tvConvSubtitle must not mutate while STOPPED", "Online", tvSubtitle.text.toString())

        // Return to STARTED — subtitle catches up via StateFlow replay
        controller.start()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("typing...", tvSubtitle.text.toString())

        presenceFlow.cancelStatusUpdates()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun presenceCollectorIgnoresUnrelatedAndEquivalentStatusUpdates() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        val flows = FakeTelegramFlows()
        val tm = flows.toMockManager()
        val directChat = sampleChat(500L)
        `when`(tm.getDirectChatUserId(500L)).thenReturn(77L)
        var headerActionLookups = 0
        `when`(tm.getActiveChatAction(500L, 0L)).thenAnswer {
            headerActionLookups++
            ""
        }
        var currentDirectStatus: TdApi.UserStatus = TdApi.UserStatusOnline(100)
        `when`(tm.getUserStatus(77L)).thenAnswer { currentDirectStatus }

        val tvSubtitle = TextView(activity)
        val presenceFlow =
            ConversationPresenceReadFlow(
                activity = activity,
                telegramManager = { tm },
                scope = { activity.lifecycleScope },
                currentScreen = { Screen.CONVERSATION },
                activeChat = { directChat },
                tvConvSubtitle = { tvSubtitle },
            )
        flows.userStatuses.value = mapOf(77L to TdApi.UserStatusOnline(100))
        presenceFlow.startConversationStatusUpdates(directChat)
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Online", tvSubtitle.text.toString())
        val baselineLookups = headerActionLookups

        // Unrelated contact status updates must not recompute header subtitle.
        flows.userStatuses.value =
            mapOf(
                77L to TdApi.UserStatusOnline(100),
                88L to TdApi.UserStatusOnline(200),
                99L to TdApi.UserStatusRecently(),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baselineLookups, headerActionLookups)

        // Equivalent online expiry refresh for the active peer must not redraw either.
        flows.userStatuses.value =
            mapOf(
                77L to TdApi.UserStatusOnline(500),
                88L to TdApi.UserStatusOnline(200),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baselineLookups, headerActionLookups)

        // Real status transition for the active peer updates the subtitle.
        currentDirectStatus = TdApi.UserStatusRecently()
        flows.userStatuses.value =
            mapOf(
                77L to TdApi.UserStatusRecently(),
                88L to TdApi.UserStatusOnline(200),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baselineLookups + 1, headerActionLookups)
        assertEquals("Last seen recently", tvSubtitle.text.toString())

        presenceFlow.cancelStatusUpdates()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun undoCountdownStillCommitsWhileActivityIsStopped() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        val container = FrameLayout(activity)
        activity.setContentView(container)

        val tm = mock(TelegramManager::class.java)
        `when`(tm.undoTimeoutSeconds).thenReturn(PendingActionUndoController.DEFAULT_COUNTDOWN_SECONDS)
        val softkeyManager = mock(SoftkeyManager::class.java)
        val undoHost =
            object : UndoHost {
                override fun currentScreen(): Screen = Screen.CHAT_LIST

                override fun activeDialogCount(): Int = 0

                override fun showToast(msg: String) {}

                override fun refreshVisibleChats() {}

                override fun refreshVisibleFolders() {}

                override fun refreshVisibleConversationMessages(chatId: Long) {}
            }
        val undoFlow =
            UndoFlow(
                activity = activity,
                telegramManager = tm,
                softkeyManager = { softkeyManager },
                scope = { activity.lifecycleScope },
                host = undoHost,
                views =
                    UndoViews(
                        rvChats = { null },
                        rvMessages = { null },
                        etComposeInput = { null },
                        mainContainer = { container },
                    ),
            )
        undoFlow.startCollecting()
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        undoFlow.controller.schedule(
            PendingUndoAction.ClearHistory(
                chatId = 900L,
                chatTitle = "Temp",
                revoke = false,
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(undoFlow.controller.hasPendingAction())

        // Stop activity during active countdown
        controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        reset(softkeyManager)

        // Advance main looper past the 5-second countdown while STOPPED
        shadowOf(Looper.getMainLooper()).idleFor(6_000L, TimeUnit.MILLISECONDS)

        assertNull("Countdown must expire and clear state while STOPPED", undoFlow.controller.state.value)
        verify(tm, times(1)).deleteChatHistory(900L, false, false)
        verify(softkeyManager, never()).clearRightOverride()

        controller.start()
        shadowOf(Looper.getMainLooper()).idle()
        verify(softkeyManager, times(1)).clearRightOverride()

        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun activeCallStopsInCallTimerOnStopAndReplaysOnStart() {
        val h = buildHarness()
        val call =
            ActiveCall(
                callId = 42,
                userId = 7L,
                userName = "Bob",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 10,
            )
        h.currentScreen = Screen.IN_CALL
        h.flows.activeCall.value = call

        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, h.updateInCallUiCalls)

        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        verify(h.inCallScreen, times(1)).stopCallTimer()

        h.flows.activeCall.value = call.copy(durationSec = 25)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("No updateInCallUI while STOPPED", 1, h.updateInCallUiCalls)

        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Replays activeCall on onStart", 2, h.updateInCallUiCalls)

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
