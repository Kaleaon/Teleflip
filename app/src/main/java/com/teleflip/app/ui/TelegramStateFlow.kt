package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.UnreadDividerPolicy
import com.teleflip.app.notifications.NotificationPermission
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.LoadState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Auth/navigation state the Telegram-state collectors read/write. */
class TelegramStateStateA(
    val telegramManager: () -> TelegramManager,
    val currentScreen: () -> Screen,
    val setPendingRegisterFirstName: (String) -> Unit,
    val setPendingRegisterLastName: (String) -> Unit,
    val pendingTargetChatId: () -> Long,
    val setPendingTargetChatId: (Long) -> Unit,
    val pendingOpenMissedCalls: () -> Boolean,
    val setPendingOpenMissedCalls: (Boolean) -> Unit,
    val mainContainer: () -> FrameLayout,
)

/** Folder/chat-list state the Telegram-state collectors read/write. */
class TelegramStateStateB(
    val isFoldersTabSelected: () -> Boolean,
    val activeFolderId: () -> Int?,
    val setActiveFolderId: (Int?) -> Unit,
    val setActiveFolderFilter: (String?) -> Unit,
    val activeChat: () -> ChatModel?,
    val setActiveChat: (ChatModel?) -> Unit,
    val chatListAdapter: () -> ChatListAdapter?,
    val rvChats: () -> RecyclerView?,
    val focusedChatId: () -> Long?,
)

/** Conversation state the Telegram-state collectors read/write. */
class TelegramStateStateC(
    val setFocusedChatId: (Long?) -> Unit,
    val tabDebounceJob: () -> Job?,
    val messageAdapter: () -> MessageAdapter?,
    val rvMessages: () -> RecyclerView?,
    val etComposeInput: () -> EditText?,
    val focusedMessageId: () -> Long?,
    val pendingTargetMessageId: () -> Long?,
    val setPendingTargetMessageId: (Long?) -> Unit,
    val initialConversationScrollDone: () -> Boolean,
)

/** Scroll/call state the Telegram-state collectors read/write. */
@Suppress("LongParameterList")
class TelegramStateStateD(
    val setInitialConversationScrollDone: (Boolean) -> Unit,
    val lastAutoLoadedOldestMsgId: () -> Long,
    val setLastAutoLoadedOldestMsgId: (Long) -> Unit,
    val lastHandledCallId: () -> Int?,
    val setLastHandledCallId: (Int?) -> Unit,
    val sessionUnreadAnchorMessageId: () -> Long = { 0L },
    val sessionUnreadAnchorCount: () -> Int = { 0 },
    val pendingUnreadAnchorFetch: () -> Boolean = { false },
    val setPendingUnreadAnchorFetch: (Boolean) -> Unit = {},
    val setFocusedMessageId: (Long?) -> Unit = {},
    val notificationPermRequestCode: Int = 0,
)

/** MainActivity actions the Telegram-state collectors call (auth/login). */
class TelegramStateActionsA(
    val showLoginScreen: (AuthState) -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val showCallsScreen: (Boolean) -> Unit,
    val showChatListScreen: () -> Unit,
    val showToast: (String, Boolean) -> Unit,
    val updateLoginConnectionState: (String) -> Unit,
    val updateLoginProgressState: (Boolean) -> Unit,
    val loginStatusOwnedByAuthState: () -> Boolean,
    val visibleFolders: (List<ChatFolderModel>) -> List<ChatFolderModel>,
)

/** MainActivity actions the Telegram-state collectors call (lists/call). */
class TelegramStateActionsB(
    val renderChatFolderTabs: (View, List<ChatFolderModel>) -> Unit,
    val applyChatFilterAndDebounce: (ChatType?, Boolean, Boolean) -> Unit,
    val startSlowModeTicker: (Long) -> Unit,
    val filterChatsForCurrentTab: (List<ChatModel>) -> List<ChatModel>,
    val isTabViewFocused: () -> Boolean,
    val updatePinnedMessageBanner: (ChatModel, List<MessageModel>) -> Unit,
    val markVisibleConversationRead: () -> Unit,
    val updateInCallUI: (ActiveCall) -> Unit,
    val showInCallScreen: (ActiveCall) -> Unit,
)

/** MainActivity actions the Telegram-state collectors call (overlay). */
@Suppress("LongParameterList")
class TelegramStateActionsC(
    val updateActiveCallOverlay: () -> Unit,
    val restoreCurrentScreenSoftkeys: () -> Unit,
    val stopVoiceIfExpired: (List<MessageModel>) -> Unit = {},
    val onSavedMessagesFilterChanged: (ChatModel) -> Unit = {},
    val updatePaidMessageBanner: (Long) -> Unit = {},
    val onPaidMessageSendError: (com.teleflip.app.telegram.PaidMessageSendError) -> Unit = {},
    val onChatListUpdated: (List<ChatModel>) -> Unit = {},
    val focusSelectedTabView: () -> Unit = {},
    val updateJumpToBottomButton: (ChatModel) -> Unit = {},
    val updateChatActionBanner: (ChatModel) -> Unit = {},
    val updateTranslationBanner: (ChatModel) -> Unit = {},
    val requestVisibleTranslationsIfActive: (ChatModel, List<MessageModel>) -> Unit = { _, _ -> },
    val updateUnreadJumpBar: (ChatModel) -> Unit = {},
)

/** Sibling flows the Telegram-state collectors reach. */
@Suppress("LongParameterList")
class TelegramStateSiblings(
    val sessionBackupDialogs: () -> SessionBackupDialogs,
    val selfUpdateReportFlow: () -> SelfUpdateReportFlow,
    val shareDeepLinkDialogs: () -> ShareDeepLinkDialogs,
    val chatFolderTabs: () -> ChatFolderTabs,
    val chatFolderAppearanceDialogs: () -> ChatFolderAppearanceDialogs,
    val undoFlow: () -> UndoFlow,
    val pendingUndoController: () -> PendingActionUndoController,
    val inCallScreen: () -> InCallScreen,
    val groupVoiceChatScreen: (() -> GroupVoiceChatScreen)? = null,
    val updateVoiceChatBanner: ((ChatModel) -> Unit)? = null,
)

/**
 * Telegram-state collectors (auth, connection, folders, chats,
 * messages, downloads, calls) verbatim. Extracted from
 * `MainActivity` (CODE-01 slice 66); the delegating stub there
 * keeps the call site unchanged, and live state/actions/sibling
 * flows arrive as providers so constructing this holder forces
 * nothing early.
 */
@Suppress("LargeClass")
class TelegramStateFlow(
    private val activity: AppCompatActivity,
    private val stateA: TelegramStateStateA,
    private val stateB: TelegramStateStateB,
    private val stateC: TelegramStateStateC,
    private val stateD: TelegramStateStateD,
    private val actionsA: TelegramStateActionsA,
    private val actionsB: TelegramStateActionsB,
    private val actionsC: TelegramStateActionsC,
    private val siblings: TelegramStateSiblings,
) {
    private var lastAnnouncedConnectionStatus: String? = null
    private var lastObservedChatListLoadState: LoadState? = null
    private var lastRenderedFolderTabsView: View? = null
    private var lastRenderedFolderTabSignatures: List<FolderTabSignature>? = null
    private var lastRenderedMessageChatId: Long? = null
    private var lastRenderedMessageTopicId: Long = 0L
    private var lastRenderedSavedFilter: SavedMessagesFilter = SavedMessagesFilter()
    private var lastRenderedHistoryHidden: Boolean = false
    private var lastRenderedHiddenMessageId: Long? = null
    private var lastRenderedRawMessages: List<MessageModel>? = null
    private var lastRenderedMessageAdapter: MessageAdapter? = null
    private var lastAppliedSlowModeChatId: Long? = null
    private var lastAppliedSlowModeState: SlowModeState? = null
    private var lastAppliedPaidMessageChatId: Long? = null
    private var lastAppliedPaidMessageStarCount: Long? = null
    private var notificationPermissionRequested: Boolean = false
    private var lastHandledGroupCallId: Int? = null

    fun observeTelegramState() {
        siblings.undoFlow().startCollecting()

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launchAuthAndConnectionCollectors()
                launchFolderAndAppearanceCollectors()
                launchChatsCollector()
                launchMessagesCollector()
                launchSavedMessagesCollectors()
                launchDownloadProgressCollector()
                launchActiveCallCollector()
                launchGroupVoiceChatCollectors()
                launchPaidMessageCollectors()
            }
        }
    }

    private fun CoroutineScope.launchPaidMessageCollectors() {
        launch {
            stateA.telegramManager().outgoingPaidMessageStarCounts.collectLatest { counts ->
                handlePaidMessageStarCountsUpdate(counts)
            }
        }
        launch {
            stateA.telegramManager().paidMessageSendError.collectLatest { error ->
                if (error != null) {
                    stateA.telegramManager().clearPaidMessageSendError()
                    actionsC.onPaidMessageSendError(error)
                }
            }
        }
    }

    private fun handlePaidMessageStarCountsUpdate(counts: Map<Long, Long>) {
        val chat = stateB.activeChat()
        if (stateA.currentScreen() != Screen.CONVERSATION || chat == null) {
            lastAppliedPaidMessageChatId = null
            lastAppliedPaidMessageStarCount = null
            return
        }
        val starCount = counts[chat.id]
        if (chat.id == lastAppliedPaidMessageChatId && starCount == lastAppliedPaidMessageStarCount) {
            return
        }
        lastAppliedPaidMessageChatId = chat.id
        lastAppliedPaidMessageStarCount = starCount
        actionsC.updatePaidMessageBanner(chat.id)
    }

    private fun CoroutineScope.launchAuthAndConnectionCollectors() {
        launch {
            stateA.telegramManager().authState.collectLatest { state ->
                handleAuthState(state)
            }
        }

        launch {
            stateA.telegramManager().operationError.collectLatest { error ->
                if (error != null) {
                    actionsA.showToast(error, true)
                    stateA.telegramManager().clearOperationError()
                }
            }
        }

        launch {
            stateA.telegramManager().connectionState.collectLatest { status ->
                val tvConnectionStatus = activity.findViewById<TextView>(R.id.tv_connection_status)
                if (tvConnectionStatus != null && tvConnectionStatus.text?.toString() != status) {
                    tvConnectionStatus.text = status
                }
                if (tvConnectionStatus != null && status != lastAnnouncedConnectionStatus) {
                    lastAnnouncedConnectionStatus = status
                    tvConnectionStatus.contentDescription = "Connection status: $status"
                }
                if (stateA.currentScreen() == Screen.LOGIN) {
                    actionsA.updateLoginConnectionState(status)
                }
            }
        }

        launch {
            stateA.telegramManager().isAuthQueryInProgressFlow.collectLatest { inProgress ->
                if (stateA.currentScreen() == Screen.LOGIN) {
                    actionsA.updateLoginProgressState(inProgress)
                }
            }
        }

        launch {
            stateA.telegramManager().failoverStatus.collectLatest { failoverMsg ->
                if (!failoverMsg.isNullOrBlank() && stateA.currentScreen() == Screen.LOGIN && !actionsA.loginStatusOwnedByAuthState()) {
                    val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
                    tvStatus?.contentDescription = null
                    tvStatus?.text = failoverMsg
                    if (failoverMsg.startsWith("🟢")) {
                        tvStatus?.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfFocusGold))
                    } else if (failoverMsg.startsWith("🔴") || failoverMsg.startsWith("⚠️")) {
                        tvStatus?.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                    }
                }
            }
        }
    }

    private fun handleAuthState(state: AuthState) {
        when (state) {
            is AuthState.Initial, is AuthState.WaitParameters -> {}
            is AuthState.WaitPhoneNumber -> {
                if (stateA.currentScreen() != Screen.SETTINGS) {
                    actionsA.showLoginScreen(state)
                    // Parity A1 step 5: fresh install / no
                    // session — offer a found session backup
                    // once per process before sign-in.
                    siblings.sessionBackupDialogs().maybeOfferFirstRunRestore()
                }
            }
            is AuthState.WaitOtherDeviceConfirmation,
            is AuthState.WaitCode,
            is AuthState.WaitEmailAddress,
            is AuthState.WaitEmailCode,
            is AuthState.WaitPassword,
            is AuthState.WaitPasswordRecoveryCode,
            is AuthState.WaitRegistration,
            is AuthState.Error,
            -> {
                if (stateA.currentScreen() != Screen.SETTINGS) {
                    actionsA.showLoginScreen(state)
                }
            }
            is AuthState.Ready -> handleAuthReady()
        }
    }

    private fun handleAuthReady() {
        stateA.setPendingRegisterFirstName("")
        stateA.setPendingRegisterLastName("")
        if (PasscodeManager.isLocked(activity)) {
            // Locked behind passcode screen
        } else if (stateA.currentScreen() == Screen.LOGIN || stateA.mainContainer().childCount == 0) {
            if (stateA.pendingTargetChatId() != 0L) {
                val targetId = stateA.pendingTargetChatId()
                stateA.setPendingTargetChatId(0L)
                val targetChat =
                    stateA.telegramManager().chats.value.find { it.id == targetId }
                        ?: ChatModel(
                            id = targetId,
                            title = "Chat #$targetId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                actionsA.openConversation(targetChat)
            } else if (stateA.pendingOpenMissedCalls()) {
                stateA.setPendingOpenMissedCalls(false)
                actionsA.showCallsScreen(true)
            } else {
                actionsA.showChatListScreen()
            }
            maybeRequestNotificationPermission()
            siblings.selfUpdateReportFlow().maybeShowPendingUpdatePrompt()
        }
        siblings.shareDeepLinkDialogs().maybeOpenPendingShare()
        siblings.shareDeepLinkDialogs().maybeOpenPendingTelegramLink()
    }

    private fun maybeRequestNotificationPermission() {
        val requestCode = stateD.notificationPermRequestCode
        if (notificationPermissionRequested || requestCode == 0) return
        val alreadyGranted =
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (NotificationPermission.shouldRequest(Build.VERSION.SDK_INT, alreadyGranted)) {
            notificationPermissionRequested = true
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                requestCode,
            )
        }
    }

    private fun CoroutineScope.launchFolderAndAppearanceCollectors() {
        launch {
            stateA.telegramManager().chatFolders.collectLatest { folders ->
                handleChatFolders(folders)
            }
        }

        launch {
            stateA.telegramManager().folderUnreadCounts.collectLatest { unreadCounts ->
                if (stateA.currentScreen() == Screen.CHAT_LIST) {
                    val view = stateA.mainContainer().getChildAt(0)
                    if (view != null) {
                        siblings.chatFolderTabs().updateFolderUnreadBadges(view, unreadCounts)
                    }
                }
            }
        }

        launch {
            stateA.telegramManager().folderChatIds.collectLatest {
                if (stateA.currentScreen() == Screen.CHAT_LIST && stateB.isFoldersTabSelected()) {
                    actionsB.applyChatFilterAndDebounce(null, false, true)
                }
            }
        }

        launch {
            stateA.telegramManager().slowModeStates.collectLatest { states ->
                handleSlowModeStatesUpdate(states)
            }
        }

        launch {
            // B5: repaint the open conversation when its wallpaper
            // changes (picked here, or set on another client).
            stateA.telegramManager().chatWallpapers.collectLatest {
                if (stateA.currentScreen() == Screen.CONVERSATION && stateB.activeChat() != null) {
                    siblings.chatFolderAppearanceDialogs().applyChatWallpaper(stateB.activeChat()!!.id)
                }
            }
        }

        launch {
            // D2: repaint when the open chat's emoji theme changes
            // (picked here, or set on another client).
            stateA.telegramManager().chatThemes.collectLatest {
                if (stateA.currentScreen() == Screen.CONVERSATION && stateB.activeChat() != null) {
                    siblings.chatFolderAppearanceDialogs().applyChatWallpaper(stateB.activeChat()!!.id)
                }
            }
        }
    }

    private fun handleSlowModeStatesUpdate(states: Map<Long, SlowModeState>) {
        val chat = stateB.activeChat()
        if (stateA.currentScreen() != Screen.CONVERSATION || chat == null) {
            lastAppliedSlowModeChatId = null
            lastAppliedSlowModeState = null
            return
        }
        val entry = states[chat.id]
        if (chat.id == lastAppliedSlowModeChatId && entry == lastAppliedSlowModeState) {
            return
        }
        lastAppliedSlowModeChatId = chat.id
        lastAppliedSlowModeState = entry
        actionsB.startSlowModeTicker(chat.id)
    }

    @VisibleForTesting
    internal fun handleChatFolders(folders: List<ChatFolderModel>) {
        if (stateA.currentScreen() != Screen.CHAT_LIST) {
            lastRenderedFolderTabsView = null
            lastRenderedFolderTabSignatures = null
            return
        }
        val visible = actionsA.visibleFolders(folders)
        val tabSignatures = visible.map { it.toTabSignature() }
        val view = stateA.mainContainer().getChildAt(0)
        if (view != null && (view !== lastRenderedFolderTabsView || tabSignatures != lastRenderedFolderTabSignatures)) {
            lastRenderedFolderTabsView = view
            lastRenderedFolderTabSignatures = tabSignatures
            actionsB.renderChatFolderTabs(view, visible)
        }
        if (stateB.isFoldersTabSelected() && stateB.activeFolderId() != null) {
            val activeFolder = visible.find { it.id == stateB.activeFolderId() }
            if (activeFolder != null) {
                stateB.setActiveFolderFilter(activeFolder.title)
                actionsB.applyChatFilterAndDebounce(null, false, true)
            } else {
                stateB.setActiveFolderId(null)
                stateB.setActiveFolderFilter(null)
                actionsB.applyChatFilterAndDebounce(null, false, false)
            }
        } else if (stateB.isFoldersTabSelected()) {
            actionsB.applyChatFilterAndDebounce(null, false, true)
        }
    }

    private fun CoroutineScope.launchChatsCollector() {
        launch {
            stateA.telegramManager().chats.collectLatest { chats ->
                handleChatsUpdate(chats)
            }
        }
        launch {
            stateA.telegramManager().chatListLoadState.collectLatest { loadState ->
                val previous = lastObservedChatListLoadState
                lastObservedChatListLoadState = loadState
                if (previous == null || loadState == previous) return@collectLatest
                if (stateA.currentScreen() == Screen.CHAT_LIST) {
                    val chats = stateA.telegramManager().chats.value
                    val filtered = actionsB.filterChatsForCurrentTab(chats)
                    updateChatListEmptyState(filtered, wasEmpty = false)
                }
            }
        }
    }

    private fun handleChatsUpdate(chats: List<ChatModel>) {
        if (stateA.currentScreen() == Screen.CONVERSATION) {
            val currentActive = stateB.activeChat()
            if (currentActive != null) {
                val updatedActive = chats.find { it.id == currentActive.id }
                if (updatedActive != null && updatedActive != currentActive) {
                    stateB.setActiveChat(updatedActive)
                    activity.findViewById<TextView>(R.id.tv_conv_star_badge)?.visibility =
                        if (updatedActive.isPremium) View.VISIBLE else View.GONE
                    actionsC.updateJumpToBottomButton(updatedActive)
                    actionsC.updateChatActionBanner(updatedActive)
                    actionsC.updateTranslationBanner(updatedActive)
                    actionsC.updateUnreadJumpBar(updatedActive)
                }
            }
        }
        if (stateA.currentScreen() != Screen.CHAT_LIST) return

        actionsC.onChatListUpdated(chats)
        val filtered = actionsB.filterChatsForCurrentTab(chats)
        val wasEmpty = (stateB.chatListAdapter()?.itemCount ?: 0) == 0
        val rv = stateB.rvChats()
        val currentFocusedVh = activity.currentFocus?.let { rv?.findContainingViewHolder(it) }
        val isListFocused = wasEmpty || currentFocusedVh != null || !actionsB.isTabViewFocused()
        val anchorChatId = stateB.focusedChatId()
        val anchorTop = currentFocusedVh?.itemView?.top
        // If the user is sitting at the top of the list, stay at the top so
        // chats bumped by new messages are immediately visible.
        val wasAtTop =
            wasEmpty ||
                currentFocusedVh?.bindingAdapterPosition == 0 ||
                (anchorChatId != null && stateB.chatListAdapter()?.getPositionForChatId(anchorChatId) == 0)
        stateB.chatListAdapter()?.submitList(filtered) {
            restoreChatListFocusAfterSubmit(filtered, rv, isListFocused, wasAtTop, anchorChatId, anchorTop)
        }
        updateChatListEmptyState(filtered, wasEmpty)
    }

    private fun restoreChatListFocusAfterSubmit(
        filtered: List<ChatModel>,
        rv: RecyclerView?,
        isListFocused: Boolean,
        wasAtTop: Boolean,
        anchorChatId: Long?,
        anchorTop: Int?,
    ) {
        if (stateA.currentScreen() != Screen.CHAT_LIST) return
        if (filtered.isEmpty()) {
            if (!actionsB.isTabViewFocused()) {
                actionsC.focusSelectedTabView()
            }
            return
        }
        if (!isListFocused || actionsB.isTabViewFocused()) return

        val targetPos = resolveChatListTargetPosition(wasAtTop, anchorChatId)
        val lm = rv?.layoutManager as? LinearLayoutManager
        val focusedNow = rv?.focusedChild
        if (focusedNow != null && rv.getChildAdapterPosition(focusedNow) == targetPos) {
            // Focused row already where the restore
            // would put it; scrolling anyway fights
            // D-pad scrolling during sync.
            return
        }
        if (wasAtTop) {
            lm?.scrollToPositionWithOffset(0, 0)
            stateC.setFocusedChatId(filtered.firstOrNull()?.id)
        } else if (anchorTop != null && targetPos > 0) {
            lm?.scrollToPositionWithOffset(targetPos, anchorTop)
        }
        requestChatListFocusAt(rv, targetPos)
    }

    private fun resolveChatListTargetPosition(
        wasAtTop: Boolean,
        anchorChatId: Long?,
    ): Int {
        if (wasAtTop) return 0
        val adapter = stateB.chatListAdapter()
        return anchorChatId?.let { id -> adapter?.getPositionForChatId(id)?.takeIf { it >= 0 } } ?: 0
    }

    private fun requestChatListFocusAt(
        rv: RecyclerView?,
        targetPos: Int,
    ) {
        rv?.post {
            if (stateA.currentScreen() == Screen.CHAT_LIST && !actionsB.isTabViewFocused()) {
                rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.let { itemView ->
                    if (!itemView.hasFocus()) {
                        itemView.requestFocus()
                    }
                }
            }
        }
    }

    private fun updateChatListEmptyState(
        filtered: List<ChatModel>,
        wasEmpty: Boolean,
    ) {
        val emptyView = activity.findViewById<View>(R.id.layout_empty_state)
        val progressView = activity.findViewById<View>(R.id.progress_chats)

        if (filtered.isNotEmpty()) {
            stateC.tabDebounceJob()?.cancel()
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
            if (wasEmpty && !actionsB.isTabViewFocused()) {
                stateB.rvChats()?.post {
                    val targetPos =
                        stateB.focusedChatId()?.let { id ->
                            stateB.chatListAdapter()?.getPositionForChatId(id)?.takeIf { it >= 0 }
                        } ?: 0
                    stateB.rvChats()?.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                }
            }
        } else if (stateC.tabDebounceJob()?.isActive != true) {
            if (stateA.telegramManager().chatListLoadState.value == LoadState.LOADING) {
                progressView?.visibility = View.VISIBLE
                emptyView?.visibility = View.GONE
            } else {
                progressView?.visibility = View.GONE
                emptyView?.visibility = View.VISIBLE
                if (!actionsB.isTabViewFocused()) {
                    actionsC.focusSelectedTabView()
                }
            }
        }
    }

    private fun CoroutineScope.launchMessagesCollector() {
        launch {
            stateA.telegramManager().messages.collectLatest { map ->
                handleMessagesUpdate(map)
            }
        }
        launch {
            stateA.telegramManager().messageLoadStates.collectLatest {
                updateActiveConversationLoadStateUi()
            }
        }
    }

    private fun CoroutineScope.launchSavedMessagesCollectors() {
        launch {
            stateA.telegramManager().activeSavedMessagesFilter.collectLatest {
                val chat = stateB.activeChat()
                if (chat != null && stateA.currentScreen() == Screen.CONVERSATION && isSavedMessages(chat)) {
                    actionsC.onSavedMessagesFilterChanged(chat)
                    handleMessagesUpdate(stateA.telegramManager().messages.value)
                }
            }
        }
        launch {
            stateA.telegramManager().savedMessagesScopedMessages.collectLatest {
                val chat = stateB.activeChat()
                if (chat != null &&
                    stateA.currentScreen() == Screen.CONVERSATION &&
                    isSavedMessagesScoped(chat)
                ) {
                    handleMessagesUpdate(stateA.telegramManager().messages.value)
                }
            }
        }
    }

    private fun isSavedMessages(chat: ChatModel): Boolean = chat.isSavedMessages || stateA.telegramManager().isSavedMessagesChat(chat.id)

    private fun isSavedMessagesScoped(chat: ChatModel): Boolean = isSavedMessages(chat) && stateA.telegramManager().activeSavedMessagesFilter.value.isActive

    private fun resolveSavedFilterAndMessages(
        chat: ChatModel,
        map: Map<Long, List<MessageModel>>,
    ): Pair<SavedMessagesFilter, List<MessageModel>?> {
        val savedFilter =
            if (isSavedMessages(chat)) {
                stateA.telegramManager().activeSavedMessagesFilter.value
            } else {
                SavedMessagesFilter()
            }
        val rawChatMessages =
            if (savedFilter.isActive) {
                stateA.telegramManager().savedMessagesScopedMessages.value
            } else {
                map[chat.id]
            }
        return savedFilter to rawChatMessages
    }

    @Suppress("AvoidReferentialEquality")
    private fun isUnchangedConversationMessages(
        chat: ChatModel,
        savedFilter: SavedMessagesFilter,
        historyHidden: Boolean,
        hiddenMessageId: Long?,
        rawChatMessages: List<MessageModel>?,
        adapter: MessageAdapter?,
    ): Boolean {
        if (chat.id != lastRenderedMessageChatId) return false
        if (chat.activeTopicId != lastRenderedMessageTopicId) return false
        if (savedFilter != lastRenderedSavedFilter) return false
        if (historyHidden != lastRenderedHistoryHidden) return false
        if (hiddenMessageId != lastRenderedHiddenMessageId) return false
        if (rawChatMessages !== lastRenderedRawMessages) return false
        return adapter === lastRenderedMessageAdapter
    }

    private fun resetRenderedMessageTracking() {
        lastRenderedMessageChatId = null
        lastRenderedMessageTopicId = 0L
        lastRenderedSavedFilter = SavedMessagesFilter()
        lastRenderedHistoryHidden = false
        lastRenderedHiddenMessageId = null
        lastRenderedRawMessages = null
        lastRenderedMessageAdapter = null
    }

    private fun visibleMessagesForChat(
        chat: ChatModel,
        historyHidden: Boolean,
        hiddenMessageId: Long?,
        rawChatMessages: List<MessageModel>?,
    ): List<MessageModel> {
        val rawList = if (historyHidden) emptyList() else rawChatMessages ?: emptyList()
        val topicList =
            when {
                chat.isAdministeredDirectMessagesGroup && chat.activeTopicId != 0L ->
                    rawList.filter { DirectMessagesPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
                chat.isForum && chat.activeTopicId != 0L ->
                    rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
                else -> rawList
            }
        return if (hiddenMessageId != null) {
            topicList.filterNot { it.id == hiddenMessageId }
        } else {
            topicList
        }
    }

    private fun maybeAutoLoadOlderMessages(
        chatId: Long,
        list: List<MessageModel>,
    ) {
        if (list.size !in 1..9) return
        val oldestId = list.first().id
        if (oldestId != 0L && oldestId != stateD.lastAutoLoadedOldestMsgId()) {
            stateD.setLastAutoLoadedOldestMsgId(oldestId)
            stateA.telegramManager().loadMessages(chatId, fromMessageId = oldestId)
        }
    }

    private fun handleMessagesUpdate(map: Map<Long, List<MessageModel>>) {
        val chat = stateB.activeChat()
        if (chat == null || stateA.currentScreen() != Screen.CONVERSATION) {
            resetRenderedMessageTracking()
            return
        }
        val undoController = siblings.pendingUndoController()
        val historyHidden = undoController.isHistoryHidden(chat.id)
        val hiddenMessageId = undoController.hiddenMessageIdForChat(chat.id)
        val (savedFilter, rawChatMessages) = resolveSavedFilterAndMessages(chat, map)
        val adapter = stateC.messageAdapter()
        if (isUnchangedConversationMessages(chat, savedFilter, historyHidden, hiddenMessageId, rawChatMessages, adapter)) {
            return
        }
        lastRenderedMessageChatId = chat.id
        lastRenderedMessageTopicId = chat.activeTopicId
        lastRenderedSavedFilter = savedFilter
        lastRenderedHistoryHidden = historyHidden
        lastRenderedHiddenMessageId = hiddenMessageId
        lastRenderedRawMessages = rawChatMessages
        lastRenderedMessageAdapter = adapter

        val list = visibleMessagesForChat(chat, historyHidden, hiddenMessageId, rawChatMessages)
        actionsC.stopVoiceIfExpired(list)
        val rv = stateC.rvMessages()
        val lm = rv?.layoutManager as? LinearLayoutManager
        val previousCount = adapter?.itemCount ?: 0
        val previousLastId = if (previousCount > 0) adapter?.getItemAt(previousCount - 1)?.id else null
        val currentFocusedVh = activity.currentFocus?.let { rv?.findContainingViewHolder(it) }
        val isBrowsingMessages = currentFocusedVh != null || (stateC.etComposeInput()?.hasFocus() != true && stateC.focusedMessageId() != null)
        val anchorMsgId = resolveAnchorMessageId(currentFocusedVh, adapter)
        val anchorOldPos = anchorMsgId?.let { adapter?.getPositionForMessageId(it) } ?: -1
        val anchorTopOffset = currentFocusedVh?.itemView?.top

        adapter?.submitList(list) {
            restoreConversationFocusAfterSubmit(
                chat = chat,
                list = list,
                rv = rv,
                lm = lm,
                previousCount = previousCount,
                previousLastId = previousLastId,
                isBrowsingMessages = isBrowsingMessages,
                anchorMsgId = anchorMsgId,
                anchorOldPos = anchorOldPos,
                anchorTopOffset = anchorTopOffset,
            )
        }
        actionsB.updatePinnedMessageBanner(chat, list)
        actionsC.requestVisibleTranslationsIfActive(chat, list)
        updateConversationLoadStateUi(chat, list)
        if (!savedFilter.isActive) {
            maybeAutoLoadOlderMessages(chat.id, list)
        }
    }

    private fun updateActiveConversationLoadStateUi() {
        val chat = stateB.activeChat() ?: return
        if (stateA.currentScreen() != Screen.CONVERSATION) return
        val undoController = siblings.pendingUndoController()
        val historyHidden = undoController.isHistoryHidden(chat.id)
        val hiddenMessageId = undoController.hiddenMessageIdForChat(chat.id)
        val (_, rawChatMessages) = resolveSavedFilterAndMessages(chat, stateA.telegramManager().messages.value)
        val visible = visibleMessagesForChat(chat, historyHidden, hiddenMessageId, rawChatMessages)
        updateConversationLoadStateUi(chat, visible)
    }

    private fun updateConversationLoadStateUi(
        chat: ChatModel,
        visibleMessages: List<MessageModel>,
    ) {
        val progressView = activity.findViewById<View>(R.id.progress_messages)
        val emptyView = activity.findViewById<View>(R.id.layout_messages_empty)
        if (visibleMessages.isNotEmpty()) {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
            return
        }
        val topicId =
            if (chat.isAdministeredDirectMessagesGroup) {
                DirectMessagesPolicy.historyTopicId(
                    isAdministeredDirectMessagesGroup = true,
                    activeTopicId = chat.activeTopicId,
                )
            } else {
                ForumTopicNavPolicy.historyTopicId(
                    isForum = chat.isForum,
                    activeTopicId = chat.activeTopicId,
                )
            }
        val isLoading =
            !isSavedMessagesScoped(chat) &&
                stateA.telegramManager().messageLoadStateFor(chat.id, topicId) == LoadState.LOADING
        progressView?.visibility = if (isLoading) View.VISIBLE else View.GONE
        emptyView?.visibility = if (isLoading) View.GONE else View.VISIBLE
    }

    private fun resolveAnchorMessageId(
        currentFocusedVh: RecyclerView.ViewHolder?,
        adapter: MessageAdapter?,
    ): Long? {
        val focusedId = stateC.focusedMessageId()
        if (focusedId != null) return focusedId
        val pos = currentFocusedVh?.adapterPosition?.takeIf { it != RecyclerView.NO_POSITION } ?: return null
        return adapter?.getItemAt(pos)?.id
    }

    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    private fun restoreConversationFocusAfterSubmit(
        chat: ChatModel,
        list: List<MessageModel>,
        rv: RecyclerView?,
        lm: LinearLayoutManager?,
        previousCount: Int,
        previousLastId: Long?,
        isBrowsingMessages: Boolean,
        anchorMsgId: Long?,
        anchorOldPos: Int,
        anchorTopOffset: Int?,
    ) {
        if (stateA.currentScreen() != Screen.CONVERSATION || stateB.activeChat()?.id != chat.id) return
        val liveFocusedVh = activity.currentFocus?.let { rv?.findContainingViewHolder(it) }
        val liveBrowsing =
            isBrowsingMessages ||
                liveFocusedVh != null ||
                (stateC.etComposeInput()?.hasFocus() != true && stateC.focusedMessageId() != null)
        val liveAnchorId = stateC.focusedMessageId() ?: anchorMsgId
        val targetId = stateC.pendingTargetMessageId()
        if (targetId != null) {
            val pos = stateC.messageAdapter()?.getPositionForMessageId(targetId) ?: -1
            if (pos != -1) {
                rv?.scrollToPosition(pos)
                rv?.post {
                    rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                    actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
                    actionsB.markVisibleConversationRead()
                }
                stateC.setPendingTargetMessageId(null)
                stateD.setInitialConversationScrollDone(true)
            } else if (!stateC.initialConversationScrollDone() && list.isNotEmpty()) {
                rv?.scrollToPosition(list.size - 1)
                stateD.setInitialConversationScrollDone(true)
                rv?.post {
                    actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
                    actionsB.markVisibleConversationRead()
                }
            }
        } else if (maybeAnchorFirstUnreadAfterSubmit(chat, list, rv, stateB, stateD, actionsB, actionsC)) {
            return
        } else if (liveBrowsing && liveAnchorId != null) {
            val newPos = stateC.messageAdapter()?.getPositionForMessageId(liveAnchorId) ?: -1
            if (newPos != -1) {
                val targetTop = liveFocusedVh?.itemView?.top ?: anchorTopOffset
                if (targetTop != null && newPos != anchorOldPos) {
                    lm?.scrollToPositionWithOffset(newPos, targetTop)
                }
                requestFocusOnMessagePosition(rv, newPos, chat)
            } else if (list.isNotEmpty() && anchorOldPos >= 0) {
                val fallbackPos = anchorOldPos.coerceIn(0, list.lastIndex)
                rv?.scrollToPosition(fallbackPos)
                requestFocusOnMessagePosition(rv, fallbackPos, chat)
            }
        } else if (!stateC.initialConversationScrollDone() && list.isNotEmpty()) {
            rv?.scrollToPosition(list.size - 1)
            stateD.setInitialConversationScrollDone(true)
            rv?.post {
                actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
                actionsB.markVisibleConversationRead()
            }
        } else if (!liveBrowsing && list.size > previousCount && list.isNotEmpty()) {
            val newLastId = list.last().id
            val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
            if (previousCount <= 1 || (newLastId != previousLastId && lastVisible >= previousCount - 3)) {
                rv?.scrollToPosition(list.size - 1)
                rv?.post {
                    actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
                    actionsB.markVisibleConversationRead()
                }
            } else {
                actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
            }
        }
    }

    private fun requestFocusOnMessagePosition(
        rv: RecyclerView?,
        position: Int,
        chat: ChatModel,
    ) {
        rv?.post {
            val vh = rv.findViewHolderForAdapterPosition(position)
            if (vh != null && !vh.itemView.hasFocus() && stateC.etComposeInput()?.hasFocus() != true) {
                vh.itemView.requestFocus()
            }
            actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
        }
    }

    private fun CoroutineScope.launchDownloadProgressCollector() {
        launch {
            stateA.telegramManager().downloadProgress.collect { progressMap ->
                val adapter = stateC.messageAdapter() ?: return@collect
                val old = adapter.progressByFileId
                adapter.progressByFileId = progressMap
                if (stateA.currentScreen() != Screen.CONVERSATION) return@collect
                // A file id can appear in several messages (forwarded copies) —
                // poke every matching row, and only rows whose entry changed.
                val changedIds = HashSet<Int>()
                for ((fileId, progress) in progressMap) {
                    if (old[fileId] != progress) {
                        changedIds.add(fileId)
                    }
                }
                for (fileId in old.keys) {
                    if (fileId !in progressMap) {
                        changedIds.add(fileId)
                    }
                }
                if (changedIds.isEmpty()) return@collect
                for (fileId in changedIds) {
                    for (position in adapter.getPositionsForMediaFileId(fileId)) {
                        adapter.notifyItemChanged(position, MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS)
                    }
                }
            }
        }
    }

    private fun CoroutineScope.launchActiveCallCollector() {
        launch {
            try {
                stateA.telegramManager().activeCall.collectLatest { call ->
                    handleActiveCall(call)
                }
            } finally {
                siblings.inCallScreen().stopCallTimer()
            }
        }
    }

    private fun handleActiveCall(call: ActiveCall?) {
        if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
            if (stateA.currentScreen() == Screen.IN_CALL) {
                actionsB.updateInCallUI(call)
            } else if (stateD.lastHandledCallId() != call.callId) {
                stateD.setLastHandledCallId(call.callId)
                actionsB.showInCallScreen(call)
            } else {
                actionsC.updateActiveCallOverlay()
            }
        } else {
            stateD.setLastHandledCallId(null)
            siblings.inCallScreen().cleanupInCallAudio()
            actionsC.updateActiveCallOverlay()
            if (stateA.currentScreen() == Screen.IN_CALL) {
                if (stateB.activeChat() != null) {
                    actionsA.openConversation(stateB.activeChat()!!)
                } else {
                    actionsA.showChatListScreen()
                }
            } else {
                actionsC.restoreCurrentScreenSoftkeys()
            }
        }
    }

    private fun CoroutineScope.launchGroupVoiceChatCollectors() {
        launch {
            stateA.telegramManager().activeGroupCall.collectLatest { call ->
                handleActiveGroupCall(call)
            }
        }
        launch {
            stateA.telegramManager().groupCallSummaries.collectLatest {
                val chat = stateB.activeChat()
                if (stateA.currentScreen() == Screen.CONVERSATION && chat != null) {
                    siblings.updateVoiceChatBanner?.invoke(chat)
                }
            }
        }
    }

    private fun handleActiveGroupCall(call: com.teleflip.app.model.ActiveGroupCall?) {
        val screen = siblings.groupVoiceChatScreen?.invoke() ?: return
        if (call != null && call.isOngoing) {
            if (stateA.currentScreen() == Screen.GROUP_VOICE_CHAT) {
                screen.updateGroupVoiceChatUI(call)
            } else if (lastHandledGroupCallId != call.groupCallId) {
                lastHandledGroupCallId = call.groupCallId
                screen.showGroupVoiceChatScreen(call)
            } else {
                actionsC.updateActiveCallOverlay()
            }
        } else {
            lastHandledGroupCallId = null
            screen.cleanup()
            actionsC.updateActiveCallOverlay()
            if (stateA.currentScreen() == Screen.GROUP_VOICE_CHAT) {
                val chat = stateB.activeChat()
                if (chat != null) {
                    actionsA.openConversation(chat)
                } else {
                    actionsA.showChatListScreen()
                }
            } else {
                actionsC.restoreCurrentScreenSoftkeys()
            }
        }
    }
}

@Suppress("LongParameterList")
private fun maybeAnchorFirstUnreadAfterSubmit(
    chat: ChatModel,
    list: List<MessageModel>,
    rv: RecyclerView?,
    stateB: TelegramStateStateB,
    stateD: TelegramStateStateD,
    actionsB: TelegramStateActionsB,
    actionsC: TelegramStateActionsC,
): Boolean {
    if (!stateD.pendingUnreadAnchorFetch()) return false
    val anchorLastReadId = stateD.sessionUnreadAnchorMessageId()
    val anchorUnreadCount = stateD.sessionUnreadAnchorCount()
    if (anchorLastReadId <= 0L || anchorUnreadCount <= 0) {
        stateD.setPendingUnreadAnchorFetch(false)
        return false
    }
    val firstUnreadPos = UnreadDividerPolicy.firstUnreadIndex(list, anchorLastReadId, anchorUnreadCount)
    if (firstUnreadPos != -1) {
        stateD.setFocusedMessageId(list[firstUnreadPos].id)
        stateD.setPendingUnreadAnchorFetch(false)
        stateD.setInitialConversationScrollDone(true)
        rv?.scrollToPosition(firstUnreadPos)
        rv?.post {
            rv.findViewHolderForAdapterPosition(firstUnreadPos)?.itemView?.requestFocus()
            actionsC.updateJumpToBottomButton(stateB.activeChat() ?: chat)
            actionsB.markVisibleConversationRead()
        }
    }
    return true
}

internal data class FolderTabSignature(
    val id: Int,
    val title: String,
    val colorId: Int,
    val iconName: String,
    val isShareable: Boolean,
)

internal fun ChatFolderModel.toTabSignature(): FolderTabSignature =
    FolderTabSignature(
        id = id,
        title = title,
        colorId = colorId,
        iconName = iconName,
        isShareable = isShareable,
    )
