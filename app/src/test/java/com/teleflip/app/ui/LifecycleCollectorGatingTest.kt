package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.model.GroupCallSummary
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
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@Suppress("LargeClass")
@RunWith(AndroidJUnit4::class)
class LifecycleCollectorGatingTest {
    private class RecordingTextView(context: Context) : TextView(context) {
        val announcements = mutableListOf<String>()
        var textWriteCount: Int = 0
        var visibilityWriteCount: Int = 0

        override fun setText(
            text: CharSequence?,
            type: BufferType?,
        ) {
            textWriteCount++
            super.setText(text, type)
        }

        override fun setVisibility(visibility: Int) {
            visibilityWriteCount++
            super.setVisibility(visibility)
        }

        override fun setContentDescription(contentDescription: CharSequence?) {
            if (contentDescription != null) {
                announcements.add(contentDescription.toString())
            }
            super.setContentDescription(contentDescription)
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
        val activeGroupCall = MutableStateFlow<ActiveGroupCall?>(null)
        val groupCallSummaries = MutableStateFlow<Map<Int, GroupCallSummary>>(emptyMap())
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
            `when`(tm.activeGroupCall).thenReturn(activeGroupCall)
            `when`(tm.groupCallSummaries).thenReturn(groupCallSummaries)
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
        val tm: TelegramManager,
        val tvConnectionStatus: RecordingTextView,
        val tvConvStarBadge: RecordingTextView,
        val inCallScreen: InCallScreen,
        var messageAdapter: MessageAdapter,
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
        var setActiveChatCalls: Int = 0
        var startSlowModeTickerCalls: MutableList<Long> = mutableListOf()
        var updatePaidMessageBannerCalls: MutableList<Long> = mutableListOf()
        var updateJumpToBottomCalls: Int = 0
        var updateChatActionBannerCalls: Int = 0
        var updateTranslationBannerCalls: Int = 0
        var updateUnreadJumpBarCalls: Int = 0
    }

    private fun buildHarness(customMessageAdapter: MessageAdapter? = null): Harness {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val mainContainer = FrameLayout(activity)
        val childRoot = FrameLayout(activity)
        val tvConnectionStatus =
            RecordingTextView(activity).apply {
                id = R.id.tv_connection_status
            }
        val tvConvStarBadge =
            RecordingTextView(activity).apply {
                id = R.id.tv_conv_star_badge
                visibility = View.GONE
            }
        childRoot.addView(tvConnectionStatus)
        childRoot.addView(tvConvStarBadge)
        mainContainer.addView(childRoot)
        activity.setContentView(mainContainer)

        val flows = FakeTelegramFlows()
        val tm = flows.toMockManager()
        val inCallScreen = mock(InCallScreen::class.java)
        val messageAdapter =
            customMessageAdapter ?: mock(MessageAdapter::class.java).also {
                `when`(it.progressByFileId).thenReturn(emptyMap())
                `when`(it.currentList).thenReturn(emptyList())
            }
        val chatListAdapter = mock(ChatListAdapter::class.java)

        val harness =
            Harness(
                controller = controller,
                activity = activity,
                flows = flows,
                tm = tm,
                tvConnectionStatus = tvConnectionStatus,
                tvConvStarBadge = tvConvStarBadge,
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
                    setActiveChat = {
                        harness.setActiveChatCalls++
                        harness.activeChat = it
                    },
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
                    updatePaidMessageBanner = { chatId -> harness.updatePaidMessageBannerCalls.add(chatId) },
                    updateJumpToBottomButton = { harness.updateJumpToBottomCalls++ },
                    updateChatActionBanner = { harness.updateChatActionBannerCalls++ },
                    updateTranslationBanner = { harness.updateTranslationBannerCalls++ },
                    updateUnreadJumpBar = { harness.updateUnreadJumpBarCalls++ },
                ),
            siblings = createStateSiblings(harness, undoFlow, undoController),
        )
    }

    private fun createStateActionsB(harness: Harness): TelegramStateActionsB =
        TelegramStateActionsB(
            renderChatFolderTabs = { _, _ -> harness.renderFolderTabsCalls++ },
            applyChatFilterAndDebounce = { _, _, _ -> },
            startSlowModeTicker = { chatId -> harness.startSlowModeTickerCalls.add(chatId) },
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
        mediaFileId: Int = 0,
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
            mediaFileId = mediaFileId,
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

    @Test
    fun chatActionsCollectorIgnoresUnrelatedChatsAndPreservesForumTopicFiltering() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = controller.get()
        val flows = FakeTelegramFlows()
        val tm = flows.toMockManager()
        val directChat = sampleChat(500L)
        `when`(tm.getDirectChatUserId(500L)).thenReturn(77L)
        var actionLabel = ""
        var headerActionLookups = 0
        `when`(tm.getActiveChatAction(500L, 0L)).thenAnswer {
            headerActionLookups++
            actionLabel
        }
        `when`(tm.getUserStatus(77L)).thenReturn(TdApi.UserStatusOnline(100))

        val tvSubtitle = RecordingTextView(activity)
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
        val baselineLookups = headerActionLookups
        val baselineWrites = tvSubtitle.textWriteCount

        // Unrelated chat typing updates must trigger zero subtitle recomputations or TextView writes.
        for (i in 1..20) {
            flows.chatActions.value = mapOf(900L + i to "typing...")
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(baselineLookups, headerActionLookups)
        assertEquals(baselineWrites, tvSubtitle.textWriteCount)

        // Open-chat typing update refreshes immediately.
        actionLabel = "typing..."
        flows.chatActions.value = mapOf(500L to "typing...", 999L to "recording voice...")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baselineLookups + 1, headerActionLookups)
        assertEquals(baselineWrites + 1, tvSubtitle.textWriteCount)
        assertEquals("typing...", tvSubtitle.text.toString())

        // Clearing open-chat typing returns to presence subtitle.
        actionLabel = ""
        flows.chatActions.value = mapOf(999L to "recording voice...")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baselineLookups + 2, headerActionLookups)
        assertEquals(baselineWrites + 2, tvSubtitle.textWriteCount)
        assertEquals("Online", tvSubtitle.text.toString())

        // Forum topic chat: typing in another topic produces same subtitle and skips TextView write;
        // typing in the active topic updates immediately.
        presenceFlow.cancelStatusUpdates()
        val forumChat = sampleChat(600L, isForum = true, activeTopicId = 42L).copy(activeTopicName = "General")
        var forumTopicAction = ""
        `when`(tm.getActiveChatAction(600L, 42L)).thenAnswer { forumTopicAction }
        val forumSubtitle = RecordingTextView(activity)
        val forumFlow =
            ConversationPresenceReadFlow(
                activity = activity,
                telegramManager = { tm },
                scope = { activity.lifecycleScope },
                currentScreen = { Screen.CONVERSATION },
                activeChat = { forumChat },
                tvConvSubtitle = { forumSubtitle },
            )
        forumFlow.startConversationStatusUpdates(forumChat)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("🧵 Topic: General", forumSubtitle.text.toString())
        val forumWritesAfterStart = forumSubtitle.textWriteCount

        // Another topic in the same forum chat changed chatActions[600L], but getActiveChatAction(600L, 42L) stays blank.
        flows.chatActions.value = mapOf(600L to "Bob is typing...")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(forumWritesAfterStart, forumSubtitle.textWriteCount)

        // Active topic typing updates subtitle immediately.
        forumTopicAction = "Alice is typing..."
        flows.chatActions.value = mapOf(600L to "Alice is typing...")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(forumWritesAfterStart + 1, forumSubtitle.textWriteCount)
        assertEquals("Alice is typing...", forumSubtitle.text.toString())

        forumFlow.cancelStatusUpdates()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun handleChatsUpdateSkipsUnchangedActiveChatAndUpdatesOnChange() {
        val h = buildHarness()
        val active = sampleChat(10L, title = "Open Chat")
        h.currentScreen = Screen.CONVERSATION
        h.activeChat = active
        h.flows.chats.value = listOf(active, sampleChat(20L, title = "Other 0"))

        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        val initialVisibilityWrites = h.tvConvStarBadge.visibilityWriteCount
        assertEquals(0, h.setActiveChatCalls)
        assertEquals(0, h.updateJumpToBottomCalls)
        assertEquals(0, h.updateChatActionBannerCalls)
        assertEquals(0, h.updateTranslationBannerCalls)
        assertEquals(0, h.updateUnreadJumpBarCalls)

        // 25 background chat-list flushes where active ChatModel is structurally unchanged.
        for (i in 1..25) {
            h.flows.chats.value =
                listOf(
                    active.copy(),
                    sampleChat(20L, title = "Other $i"),
                    sampleChat(30L + i, title = "New $i"),
                )
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(0, h.setActiveChatCalls)
        assertEquals(initialVisibilityWrites, h.tvConvStarBadge.visibilityWriteCount)
        assertEquals(0, h.updateJumpToBottomCalls)
        assertEquals(0, h.updateChatActionBannerCalls)
        assertEquals(0, h.updateTranslationBannerCalls)
        assertEquals(0, h.updateUnreadJumpBarCalls)

        // Mutating the active ChatModel updates all conversation targets immediately.
        val updatedActive = active.copy(isPremium = true, unreadCount = 3)
        h.flows.chats.value = listOf(updatedActive, sampleChat(20L, title = "Other 26"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, h.setActiveChatCalls)
        assertEquals(View.VISIBLE, h.tvConvStarBadge.visibility)
        assertEquals(1, h.updateJumpToBottomCalls)
        assertEquals(1, h.updateChatActionBannerCalls)
        assertEquals(1, h.updateTranslationBannerCalls)
        assertEquals(1, h.updateUnreadJumpBarCalls)

        // STOPPED -> STARTED replay catches up an active chat mutation made while stopped.
        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        val stoppedUpdate = updatedActive.copy(isPremium = false, unreadCount = 4)
        h.flows.chats.value = listOf(stoppedUpdate, sampleChat(20L, title = "Other 27"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, h.setActiveChatCalls)

        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, h.setActiveChatCalls)
        assertEquals(View.GONE, h.tvConvStarBadge.visibility)
        assertEquals(2, h.updateJumpToBottomCalls)

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun slowModeAndPaidMessageCollectorsGuardUnrelatedUpdatesResetOnSwitchAndReplayOnStart() {
        val h = buildHarness()
        val chatA = sampleChat(10L)
        val chatB = sampleChat(20L)
        h.currentScreen = Screen.CONVERSATION
        h.activeChat = chatA
        h.flows.slowModeStates.value = mapOf(10L to SlowModeState(10L, delaySeconds = 30, expiresAtEpochMs = 5_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(10L to 5L)

        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(10L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L), h.updatePaidMessageBannerCalls)

        // Unrelated chats must trigger zero slow-mode restarts or paid-message banner refreshes.
        for (i in 1..20) {
            h.flows.slowModeStates.value =
                mapOf(
                    10L to SlowModeState(10L, delaySeconds = 30, expiresAtEpochMs = 5_000L),
                    100L + i to SlowModeState(100L + i, delaySeconds = 10, expiresAtEpochMs = 9_000L + i),
                )
            h.flows.outgoingPaidMessageStarCounts.value =
                mapOf(
                    10L to 5L,
                    100L + i to i.toLong(),
                )
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(listOf(10L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L), h.updatePaidMessageBannerCalls)

        // Active chat changes trigger immediately.
        h.flows.slowModeStates.value = mapOf(10L to SlowModeState(10L, delaySeconds = 30, expiresAtEpochMs = 8_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(10L to 12L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L), h.updatePaidMessageBannerCalls)

        // Switching active chat triggers for the new chat.
        h.activeChat = chatB
        h.flows.slowModeStates.value = mapOf(10L to SlowModeState(10L, delaySeconds = 30, expiresAtEpochMs = 8_000L), 20L to SlowModeState(20L, 60, 12_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(10L to 12L, 20L to 25L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L), h.updatePaidMessageBannerCalls)

        // Leaving Screen.CONVERSATION resets tracked state so returning to chatB applies again.
        h.currentScreen = Screen.CHAT_LIST
        h.flows.slowModeStates.value = mapOf(20L to SlowModeState(20L, 60, 12_000L), 999L to SlowModeState(999L, 5, 1_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(20L to 25L, 999L to 1L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L), h.updatePaidMessageBannerCalls)

        h.currentScreen = Screen.CONVERSATION
        h.flows.slowModeStates.value = mapOf(20L to SlowModeState(20L, 60, 12_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(20L to 25L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L, 20L), h.updatePaidMessageBannerCalls)

        // STOPPED -> STARTED replay skips unchanged state and catches up changed state.
        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        h.controller.restart().start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L, 20L), h.updatePaidMessageBannerCalls)

        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        h.flows.slowModeStates.value = mapOf(20L to SlowModeState(20L, 60, 19_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(20L to 40L)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L, 20L), h.updatePaidMessageBannerCalls)

        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(10L, 10L, 20L, 20L, 20L), h.startSlowModeTickerCalls)
        assertEquals(listOf(10L, 10L, 20L, 20L, 20L), h.updatePaidMessageBannerCalls)

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun downloadProgressUsesMediaFileIdIndexAndNotifiesAllForwardedRows() {
        val adapterSpy = spy(MessageAdapter())
        val h = buildHarness(customMessageAdapter = adapterSpy)
        val openChat = sampleChat(10L)
        h.currentScreen = Screen.CONVERSATION
        h.activeChat = openChat

        val msgs =
            listOf(
                sampleMessage(1L, 10L, "plain text", mediaFileId = 0),
                sampleMessage(2L, 10L, "photo original", mediaFileId = 700),
                sampleMessage(3L, 10L, "voice note", mediaFileId = 701),
                sampleMessage(4L, 10L, "photo forwarded", mediaFileId = 700),
            )
        h.flows.messages.value = mapOf(10L to msgs)

        val notifiedPositions = mutableListOf<Pair<Int, Any?>>()
        adapterSpy.registerAdapterDataObserver(
            object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
                override fun onItemRangeChanged(
                    positionStart: Int,
                    itemCount: Int,
                    payload: Any?,
                ) {
                    for (pos in positionStart until positionStart + itemCount) {
                        notifiedPositions.add(pos to payload)
                    }
                }
            },
        )

        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        clearInvocations(adapterSpy)
        notifiedPositions.clear()

        // Unrelated download ticks must trigger zero currentList scans and zero notifyItemChanged calls.
        for (i in 1..30) {
            h.flows.downloadProgress.value = mapOf(9000 + i to DownloadProgress(9000 + i, i * 10L, 1000L, true, false))
            shadowOf(Looper.getMainLooper()).idle()
        }
        verify(adapterSpy, never()).currentList
        assertTrue("Unrelated download ticks must not notify any row", notifiedPositions.isEmpty())

        // Tick for forwarded mediaFileId 700 must notify BOTH positions 1 and 3 with PAYLOAD_DOWNLOAD_PROGRESS.
        h.flows.downloadProgress.value = mapOf(700 to DownloadProgress(700, 250L, 1000L, true, false))
        shadowOf(Looper.getMainLooper()).idle()
        verify(adapterSpy, never()).currentList
        assertEquals(
            listOf(
                1 to MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS,
                3 to MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS,
            ),
            notifiedPositions,
        )

        // STOPPED -> STARTED catches up active-chat download progress.
        notifiedPositions.clear()
        h.controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        h.flows.downloadProgress.value =
            mapOf(
                700 to DownloadProgress(700, 250L, 1000L, true, false),
                701 to DownloadProgress(701, 500L, 1000L, true, false),
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(notifiedPositions.isEmpty())

        h.controller.start()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(2 to MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS), notifiedPositions)

        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun benchmark500UnrelatedBackgroundUpdatesCauseZeroExtraConversationRefreshes() {
        val adapterSpy = spy(MessageAdapter())
        val h = buildHarness(customMessageAdapter = adapterSpy)
        val openChat = sampleChat(10L, title = "Open Direct")
        h.currentScreen = Screen.CONVERSATION
        h.activeChat = openChat

        val openMessages =
            (1..50).map { idx ->
                sampleMessage(idx.toLong(), 10L, "msg $idx", mediaFileId = if (idx % 5 == 0) idx else 0)
            }
        h.flows.messages.value = mapOf(10L to openMessages)

        val notifiedRows = mutableListOf<Int>()
        adapterSpy.registerAdapterDataObserver(
            object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
                override fun onItemRangeChanged(
                    positionStart: Int,
                    itemCount: Int,
                    payload: Any?,
                ) {
                    if (payload == MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS) {
                        for (pos in positionStart until positionStart + itemCount) {
                            notifiedRows.add(pos)
                        }
                    }
                }
            },
        )

        `when`(h.tm.getDirectChatUserId(10L)).thenReturn(77L)
        var headerActionLookups = 0
        `when`(h.tm.getActiveChatAction(10L, 0L)).thenAnswer {
            headerActionLookups++
            ""
        }
        `when`(h.tm.getUserStatus(77L)).thenReturn(TdApi.UserStatusOnline(100))
        val tvSubtitle = RecordingTextView(h.activity)
        val presenceFlow =
            ConversationPresenceReadFlow(
                activity = h.activity,
                telegramManager = { h.tm },
                scope = { h.activity.lifecycleScope },
                currentScreen = { h.currentScreen },
                activeChat = { h.activeChat },
                tvConvSubtitle = { tvSubtitle },
            )

        h.flows.chats.value = listOf(openChat)
        h.flows.slowModeStates.value = mapOf(10L to SlowModeState(10L, delaySeconds = 15, expiresAtEpochMs = 10_000L))
        h.flows.outgoingPaidMessageStarCounts.value = mapOf(10L to 3L)
        h.flows.userStatuses.value = mapOf(77L to TdApi.UserStatusOnline(100))

        presenceFlow.startConversationStatusUpdates(openChat)
        h.controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        val baseHeaderLookups = headerActionLookups
        val baseSubtitleWrites = tvSubtitle.textWriteCount
        val baseSetActiveCalls = h.setActiveChatCalls
        val baseStarBadgeWrites = h.tvConvStarBadge.visibilityWriteCount
        val baseJumpCalls = h.updateJumpToBottomCalls
        val baseActionBannerCalls = h.updateChatActionBannerCalls
        val baseTranslationCalls = h.updateTranslationBannerCalls
        val baseUnreadJumpCalls = h.updateUnreadJumpBarCalls
        val baseSlowModeCalls = h.startSlowModeTickerCalls.size
        val basePaidBannerCalls = h.updatePaidMessageBannerCalls.size
        clearInvocations(adapterSpy)
        notifiedRows.clear()

        val startNanos = System.nanoTime()
        for (i in 1..500) {
            val otherChatId = 1000L + (i % 25)
            h.flows.chatActions.value = mapOf(otherChatId to "typing $i")
            h.flows.userStatuses.value =
                mapOf(
                    77L to TdApi.UserStatusOnline(100 + i),
                    2000L + (i % 25) to TdApi.UserStatusOffline(1_700_000_000 + i),
                )
            h.flows.chats.value = listOf(openChat.copy(), sampleChat(otherChatId, title = "Busy $i"))
            h.flows.slowModeStates.value =
                mapOf(
                    10L to SlowModeState(10L, delaySeconds = 15, expiresAtEpochMs = 10_000L),
                    otherChatId to SlowModeState(otherChatId, delaySeconds = 30, expiresAtEpochMs = 20_000L + i),
                )
            h.flows.outgoingPaidMessageStarCounts.value =
                mapOf(
                    10L to 3L,
                    otherChatId to i.toLong(),
                )
            h.flows.downloadProgress.value =
                mapOf(
                    50_000 + i to DownloadProgress(50_000 + i, i.toLong(), 1000L, true, false),
                )
            shadowOf(Looper.getMainLooper()).idle()
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0
        println("LifecycleCollectorGatingTest benchmark: 500 unrelated 6-collector updates completed in %.2f ms".format(elapsedMs))

        assertEquals("Zero header lookups on unrelated updates", baseHeaderLookups, headerActionLookups)
        assertEquals("Zero subtitle TextView writes on unrelated updates", baseSubtitleWrites, tvSubtitle.textWriteCount)
        assertEquals("Zero setActiveChat calls on unchanged active chat", baseSetActiveCalls, h.setActiveChatCalls)
        assertEquals("Zero star badge visibility writes on unchanged active chat", baseStarBadgeWrites, h.tvConvStarBadge.visibilityWriteCount)
        assertEquals("Zero updateJumpToBottomButton calls", baseJumpCalls, h.updateJumpToBottomCalls)
        assertEquals("Zero updateChatActionBanner calls", baseActionBannerCalls, h.updateChatActionBannerCalls)
        assertEquals("Zero updateTranslationBanner calls", baseTranslationCalls, h.updateTranslationBannerCalls)
        assertEquals("Zero updateUnreadJumpBar calls", baseUnreadJumpCalls, h.updateUnreadJumpBarCalls)
        assertEquals("Zero startSlowModeTicker restarts", baseSlowModeCalls, h.startSlowModeTickerCalls.size)
        assertEquals("Zero updatePaidMessageBanner calls", basePaidBannerCalls, h.updatePaidMessageBannerCalls.size)
        verify(adapterSpy, never()).currentList
        assertTrue("Zero download progress row notifications", notifiedRows.isEmpty())

        presenceFlow.cancelStatusUpdates()
        h.controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
