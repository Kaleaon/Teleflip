package com.teleflip.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.browser.BrowserActivity
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.LoginPasteSanitizer
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.media.ImageBrowserHelper
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.ForumTopicRecallPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.NotificationPermission
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.report.CleanShutdownMarker
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.ForumTopicMemory
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.DownloadManagerPolicy
import com.teleflip.app.telegram.PhoneNumberFormat
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.AccessibilityActions
import com.teleflip.app.ui.AccessibilityActionsHost
import com.teleflip.app.ui.AccountSwitchDialogs
import com.teleflip.app.ui.AskQuestionDialog
import com.teleflip.app.ui.AttachChatHost
import com.teleflip.app.ui.AttachComposeHost
import com.teleflip.app.ui.AttachHistoryHost
import com.teleflip.app.ui.AttachMenuDialogs
import com.teleflip.app.ui.AttachMenuMenus
import com.teleflip.app.ui.CallsScreen
import com.teleflip.app.ui.CallsScreenHost
import com.teleflip.app.ui.ChatDeletionPolicy
import com.teleflip.app.ui.ChatFolderAppearanceDialogs
import com.teleflip.app.ui.ChatFolderAppearanceHost
import com.teleflip.app.ui.ChatFolderTabs
import com.teleflip.app.ui.ChatFolderTabsHost
import com.teleflip.app.ui.ChatHistoryDialogs
import com.teleflip.app.ui.ChatHistoryHost
import com.teleflip.app.ui.ChatListAdapter
import com.teleflip.app.ui.ChatListChatHost
import com.teleflip.app.ui.ChatListMenuHolders
import com.teleflip.app.ui.ChatListNavHost
import com.teleflip.app.ui.ChatListOptionsDialogs
import com.teleflip.app.ui.ChatListOptionsHosts
import com.teleflip.app.ui.ChatListRenderFlow
import com.teleflip.app.ui.ChatListRenderHost
import com.teleflip.app.ui.ChatListRenderState
import com.teleflip.app.ui.ChatListRenderTabs
import com.teleflip.app.ui.ChatListRenderViews
import com.teleflip.app.ui.ChatListTabFilter
import com.teleflip.app.ui.ChatMuteBlockedUsersDialogs
import com.teleflip.app.ui.ContactsProfileDialogs
import com.teleflip.app.ui.ContactsProfileHost
import com.teleflip.app.ui.ConversationMenus
import com.teleflip.app.ui.ConversationMenusHost
import com.teleflip.app.ui.ConversationMenusViews
import com.teleflip.app.ui.ConversationPresenceReadFlow
import com.teleflip.app.ui.DeletionActionType
import com.teleflip.app.ui.DestructiveActionDialog
import com.teleflip.app.ui.DevicePhoneHelpers
import com.teleflip.app.ui.DialogFocusFlow
import com.teleflip.app.ui.DictationFlow
import com.teleflip.app.ui.DictationHost
import com.teleflip.app.ui.DictationViews
import com.teleflip.app.ui.DownloadManagerDialogs
import com.teleflip.app.ui.EdgeToEdge
import com.teleflip.app.ui.FocusedMessageSoftkeyHost
import com.teleflip.app.ui.FocusedMessageSoftkeyMenus
import com.teleflip.app.ui.FocusedMessageSoftkeyViews
import com.teleflip.app.ui.FocusedMessageSoftkeys
import com.teleflip.app.ui.FontSizeApplier
import com.teleflip.app.ui.FontSizePolicy
import com.teleflip.app.ui.ForumTopicDialogs
import com.teleflip.app.ui.ForumTopicHost
import com.teleflip.app.ui.ForwardSaveDialogs
import com.teleflip.app.ui.ForwardSaveHost
import com.teleflip.app.ui.GroupAdminDialogs
import com.teleflip.app.ui.GroupAdminHost
import com.teleflip.app.ui.ImageBrowserDialog
import com.teleflip.app.ui.InCallHosts
import com.teleflip.app.ui.InCallNavHost
import com.teleflip.app.ui.InCallScreen
import com.teleflip.app.ui.InCallStateHost
import com.teleflip.app.ui.InlineBotDrawerController
import com.teleflip.app.ui.InlineBotDrawerHost
import com.teleflip.app.ui.InviteJoinDialogs
import com.teleflip.app.ui.KeypadReferenceDialog
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.LocationFlow
import com.teleflip.app.ui.LoginCountryPhoneFlow
import com.teleflip.app.ui.LoginCountryPhoneViews
import com.teleflip.app.ui.LoginFocusHost
import com.teleflip.app.ui.LoginFocusSoftkeys
import com.teleflip.app.ui.LoginStatusFlow
import com.teleflip.app.ui.McpMessageAssistDialogs
import com.teleflip.app.ui.McpSettingsDialog
import com.teleflip.app.ui.McpTestDialog
import com.teleflip.app.ui.MediaMessageActions
import com.teleflip.app.ui.MediaViewerDialog
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.MessageAdapter
import com.teleflip.app.ui.MessageAssistHost
import com.teleflip.app.ui.MessageComposeHost
import com.teleflip.app.ui.MessageMediaHost
import com.teleflip.app.ui.MessageOptionsDialogs
import com.teleflip.app.ui.MessageOptionsHosts
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.OverlayFocusHost
import com.teleflip.app.ui.OverlaySoftkeyHost
import com.teleflip.app.ui.OverlaySoftkeySiblings
import com.teleflip.app.ui.OverlaySoftkeyState
import com.teleflip.app.ui.OverlaySoftkeySync
import com.teleflip.app.ui.OverlaySoftkeyViews
import com.teleflip.app.ui.PaidMediaDialogs
import com.teleflip.app.ui.PasscodeLockDialogs
import com.teleflip.app.ui.PasscodeLockHost
import com.teleflip.app.ui.PendingActionUndoController
import com.teleflip.app.ui.PendingUndoAction
import com.teleflip.app.ui.PickerResultHandlers
import com.teleflip.app.ui.PickerResultHost
import com.teleflip.app.ui.PinnedBannerFlow
import com.teleflip.app.ui.PinnedBannerHost
import com.teleflip.app.ui.PinnedBannerViews
import com.teleflip.app.ui.ProxySettingsDialog
import com.teleflip.app.ui.ReadAloudDialogs
import com.teleflip.app.ui.ReadAloudHost
import com.teleflip.app.ui.RegistrationFlow
import com.teleflip.app.ui.RegistrationViews
import com.teleflip.app.ui.ReplyEditComposeFlow
import com.teleflip.app.ui.ReplyEditComposeHost
import com.teleflip.app.ui.ReplyEditComposeViews
import com.teleflip.app.ui.ReportStatsDialogs
import com.teleflip.app.ui.SelfUpdateReportFlow
import com.teleflip.app.ui.SendOptionsDialogs
import com.teleflip.app.ui.SendOptionsHost
import com.teleflip.app.ui.SessionBackupDialogs
import com.teleflip.app.ui.ShareDeepLinkDialogs
import com.teleflip.app.ui.ShareDeepLinkHost
import com.teleflip.app.ui.SharedMediaDialogs
import com.teleflip.app.ui.SlowModeResendFlow
import com.teleflip.app.ui.SoftkeyManager
import com.teleflip.app.ui.SoftkeyUtils
import com.teleflip.app.ui.StarsTopUpRecoveryCoordinator
import com.teleflip.app.ui.StorageSettingsDialogs
import com.teleflip.app.ui.StoriesDialogs
import com.teleflip.app.ui.StoriesHost
import com.teleflip.app.ui.SymbolsDialog
import com.teleflip.app.ui.TabCycle
import com.teleflip.app.ui.TelegramFeatureMenus
import com.teleflip.app.ui.ThemeApplier
import com.teleflip.app.ui.ThemePalettes
import com.teleflip.app.ui.UndoFlow
import com.teleflip.app.ui.UndoHost
import com.teleflip.app.ui.UndoViews
import com.teleflip.app.ui.VoiceModelSettings
import com.teleflip.app.ui.VoicePlaybackFlow
import com.teleflip.app.ui.VoicePlaybackHost
import com.teleflip.app.ui.VoicePlaybackViews
import com.teleflip.app.ui.VoiceRecordingFlow
import com.teleflip.app.ui.VoiceRecordingHost
import com.teleflip.app.ui.VoiceRecordingViews
import com.teleflip.app.ui.WaitCodeFlow
import com.teleflip.app.ui.WaitCodeViews
import com.teleflip.app.ui.loadCircularAvatarOrFallback
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.URI

enum class Screen {
    LOGIN,
    CHAT_LIST,
    CALLS,
    CONVERSATION,
    SETTINGS,
    PROFILE,
    IN_CALL,
    PASSCODE_LOCK,
}

class MainActivity : AppCompatActivity() {
    private lateinit var mainContainer: FrameLayout
    private lateinit var softkeyManager: SoftkeyManager
    internal lateinit var telegramManager: TelegramManager
    internal lateinit var voiceRecorder: VoiceRecorder
    internal lateinit var voicePlayer: VoicePlayer
    internal var pendingVoiceRecording: VoiceRecording?
        get() = voiceRecordingFlow.pendingRecording
        set(value) {
            voiceRecordingFlow.pendingRecording = value
        }
    private lateinit var locationHelper: LocationHelper
    private val starsTopUpRecovery by lazy {
        StarsTopUpRecoveryCoordinator(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            activeChat = { activeChat },
            openConversation = { chat, targetMessageId ->
                openConversation(chat, targetMessageId)
            },
            showChatList = { showChatListScreen() },
        )
    }

    private val featureMenus by lazy {
        TelegramFeatureMenus(
            this,
            telegramManager,
            { text, error -> showToast(text, error) },
            { chat -> openConversation(chat) },
            { chat, messageId -> openConversation(chat, messageId) },
            { chatId ->
                activeChat?.takeIf {
                    it.id == chatId
                }?.let { locationFlow.sendLocationFlow(it) }
            },
            { url -> openBrowser(url) },
            { url -> openBrowser(url, miniApp = true) },
            starsTopUpRecovery,
        ).apply {
            onSwitchInline = { targetChat, prefill ->
                if (targetChat != null && (currentScreen != Screen.CONVERSATION || activeChat?.id != targetChat.id)) {
                    openConversation(targetChat)
                }
                inlineBotDrawerController.prefillAndQuery(prefill)
            }
        }
    }

    private val inlineBotDrawerController by lazy {
        InlineBotDrawerController(
            activity = this,
            telegramManager = telegramManager,
            softkeyManager = { softkeyManager },
            scope = { lifecycleScope },
            host =
                object : InlineBotDrawerHost {
                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun activeReplyMessage(): MessageModel? = this@MainActivity.activeReplyMessage

                    override fun activeEditMessage(): MessageModel? = this@MainActivity.activeEditMessage

                    override fun clearReplyOrEditMode() = this@MainActivity.clearReplyOrEditMode()

                    override fun cancelDraftSync() {
                        draftSyncJob?.cancel()
                    }

                    override fun updateComposeSoftkeys(chat: ChatModel) = this@MainActivity.updateComposeSoftkeys(chat)

                    override fun openChat(chat: ChatModel) = this@MainActivity.openConversation(chat)

                    override fun focusAboveDrawer(): Boolean =
                        focusConversationZoneAboveCompose(
                            count = messageAdapter?.itemCount ?: 0,
                            includeReplyEditBar = true,
                            includeJumpToBottom = true,
                            includeInlineDrawer = false,
                        )

                    override fun showToast(
                        msg: String,
                        isError: Boolean,
                    ) = this@MainActivity.showToast(msg, isError)
                },
        )
    }

    // CODE-01 slice 25: pending-action undo (archive-with-undo,
    // commit/cancel, banner + softkey, focus restore) lives in
    // ui/UndoFlow; the controller is reached through the delegating
    // property below so existing call sites are unchanged.
    private val undoFlow by lazy {
        UndoFlow(
            activity = this,
            telegramManager = telegramManager,
            softkeyManager = { softkeyManager },
            scope = { lifecycleScope },
            host =
                object : UndoHost {
                    override fun currentScreen(): Screen = this@MainActivity.currentScreen

                    override fun activeDialogCount(): Int = this@MainActivity.activeDialogCount

                    override fun showToast(msg: String) = this@MainActivity.showToast(msg)

                    override fun refreshVisibleChats() = this@MainActivity.refreshVisibleChats()

                    override fun refreshVisibleFolders() = this@MainActivity.refreshVisibleFolders()

                    override fun refreshVisibleConversationMessages(chatId: Long) = this@MainActivity.refreshVisibleConversationMessages(chatId)
                },
            views =
                UndoViews(
                    rvChats = { rvChats },
                    rvMessages = { rvMessages },
                    etComposeInput = { etComposeInput },
                    mainContainer = { mainContainer },
                ),
        )
    }

    @VisibleForTesting
    internal val pendingUndoController: PendingActionUndoController
        get() = undoFlow.controller

    // CODE-01 slice 1: storage / media settings dialogs, extracted from
    // this class into ui/StorageSettingsDialogs (same lazy-holder pattern
    // as featureMenus above).
    private val storageSettingsDialogs by lazy {
        StorageSettingsDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, REQ_STORAGE_PERM)
    }

    // CODE-01 slice 42: Settings "Ask a Question" dialog, extracted
    // into ui/AskQuestionDialog (same lazy-holder pattern as above).
    private val askQuestionDialog by lazy {
        AskQuestionDialog(
            this,
            telegramManager,
            { text, error -> showToast(text, error) },
            { commitActiveInputEngines() },
            { chat -> openConversation(chat) },
        )
    }

    // CODE-01 slice 43: chat-list tab state + filtering, extracted
    // into ui/ChatListTabFilter (same lazy-holder pattern as above).
    // Providers, not values, so delegating state properties below can
    // be touched before telegramManager exists.
    private val chatListTabFilter by lazy {
        ChatListTabFilter(
            this,
            { telegramManager },
            { chatId -> pendingUndoController.isChatHidden(chatId) },
            { folderId -> pendingUndoController.isFolderHidden(folderId) },
        )
    }

    // CODE-01 slice 44: active-call overlay + per-screen softkey/
    // focus sync, extracted into ui/OverlaySoftkeySync (same
    // lazy-holder pattern as above). State, views, and sibling
    // holders arrive as providers so nothing is forced early.
    private val overlaySoftkeySync by lazy {
        OverlaySoftkeySync(
            activity = this,
            telegramManager = { telegramManager },
            siblings =
                OverlaySoftkeySiblings(
                    softkeyManager = { softkeyManager },
                    inCallScreen = { inCallScreen },
                ),
            voicePlayer = { voicePlayer },
            state =
                OverlaySoftkeyState(
                    currentScreen = { currentScreen },
                    activeDialogCount = { activeDialogCount },
                    activeChat = { activeChat },
                    settingsSoftkeyUpdater = { settingsSoftkeyUpdater },
                    profileSoftkeyUpdater = { profileSoftkeyUpdater },
                    focusedMessageId = { focusedMessageId },
                    setFocusedMessageId = { focusedMessageId = it },
                    pendingVoiceRecording = { pendingVoiceRecording },
                    isVoiceRecording = { voiceRecorder.isRecording() },
                ),
            views =
                OverlaySoftkeyViews(
                    rvChats = { rvChats },
                    chatListAdapter = { chatListAdapter },
                    messageAdapter = { messageAdapter },
                    etComposeInput = { etComposeInput },
                    layoutPinnedBanner = { layoutPinnedBanner },
                    mainContainer = { mainContainer },
                    profileFocusControls = { profileFocusControls },
                    settingsFocusControls = { settingsFocusControls },
                ),
            host =
                object : OverlaySoftkeyHost {
                    override fun showChatListOptionsMenu() {
                        chatListOptionsDialogs.showChatListOptionsMenu()
                    }

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun updateVoiceReviewSoftkeys(
                        chat: ChatModel,
                        isPlaying: Boolean,
                    ) {
                        voiceRecordingFlow.updateVoiceReviewSoftkeys(chat, isPlaying = isPlaying)
                    }

                    override fun updateSoftkeysForFocusedMessage(
                        chat: ChatModel,
                        msg: MessageModel,
                    ) {
                        this@MainActivity.updateSoftkeysForFocusedMessage(chat, msg)
                    }

                    override fun isConversationControlFocused(): Boolean = this@MainActivity.isConversationControlFocused()

                    override fun updateComposeSoftkeys(chat: ChatModel) {
                        this@MainActivity.updateComposeSoftkeys(chat)
                    }
                },
            focusHost =
                object : OverlayFocusHost {
                    override fun focusSelectedTabView() {
                        this@MainActivity.focusSelectedTabView()
                    }

                    override fun isTabViewFocused(): Boolean = this@MainActivity.isTabViewFocused()

                    override fun focusChatAt(position: Int) {
                        this@MainActivity.focusChatAt(position)
                    }

                    override fun isViewVisible(view: View?): Boolean = this@MainActivity.isViewVisible(view)

                    override fun focusMessageAt(
                        position: Int,
                        fromDirection: Int,
                    ) {
                        this@MainActivity.focusMessageAt(position, fromDirection)
                    }

                    override fun focusConversationZoneBelowMessages(): Boolean = this@MainActivity.focusConversationZoneBelowMessages()

                    override fun rebuildProfileFocusChain(allViews: List<View>) {
                        this@MainActivity.rebuildProfileFocusChain(allViews)
                    }
                },
        )
    }

    // CODE-01 slice 45: conversation presence + read-marking,
    // extracted into ui/ConversationPresenceReadFlow (same
    // lazy-holder pattern as above; providers force nothing early).
    private val conversationPresenceReadFlow by lazy {
        ConversationPresenceReadFlow(
            activity = this,
            telegramManager = { telegramManager },
            scope = { lifecycleScope },
            currentScreen = { currentScreen },
            activeChat = { activeChat },
            tvConvSubtitle = { tvConvSubtitle },
        )
    }

    // CODE-01 slice 46: slow-mode ticker + failed-message resend,
    // extracted into ui/SlowModeResendFlow (providers force nothing
    // early; banner views stay here, assigned on render).
    private val slowModeResendFlow by lazy {
        SlowModeResendFlow(
            telegramManager = { telegramManager },
            scope = { lifecycleScope },
            currentScreen = { currentScreen },
            activeChat = { activeChat },
            layoutSlowModeBanner = { layoutSlowModeBanner },
            tvSlowModeBannerText = { tvSlowModeBannerText },
            notify = { text, error -> showToast(text, error) },
        )
    }

    // CODE-01 slice 47: dialog focus capture / restore, extracted
    // into ui/DialogFocusFlow (providers force nothing early; the
    // test-visible count / saved view delegate to the holder).
    private val dialogFocusFlow by lazy {
        DialogFocusFlow(
            activity = this,
            softkeyManager = { softkeyManager },
            mainContainer = { mainContainer },
            rvChats = { rvChats },
            updateActiveCallOverlay = { updateActiveCallOverlay() },
            updateUndoBannerAndSoftkey = { undoFlow.updateUndoBannerAndSoftkey() },
        )
    }

    // CODE-01 slice 48: chat-list screen render, extracted into
    // ui/ChatListRenderFlow (providers force nothing early; the
    // render stub keeps call sites unchanged).
    private val chatListRenderFlow by lazy {
        ChatListRenderFlow(
            activity = this,
            telegramManager = { telegramManager },
            state =
                ChatListRenderState(
                    currentScreen = { currentScreen },
                    setCurrentScreen = { currentScreen = it },
                    activeChat = { activeChat },
                    setActiveChat = { activeChat = it },
                    activeEditMessage = { activeEditMessage },
                    setActiveEditMessage = { activeEditMessage = it },
                    setActiveReplyMessage = { activeReplyMessage = it },
                    focusedChatId = { focusedChatId },
                    setFocusedChatId = { focusedChatId = it },
                ),
            views =
                ChatListRenderViews(
                    mainContainer = { mainContainer },
                    rvChats = { rvChats },
                    setRvChats = { rvChats = it },
                    chatListAdapter = { chatListAdapter },
                    setChatListAdapter = { chatListAdapter = it },
                    etComposeInput = { etComposeInput },
                    setTvConvSubtitle = { tvConvSubtitle = it },
                    draftSyncJob = { draftSyncJob },
                    setDraftSyncJob = { draftSyncJob = it },
                ),
            host =
                object : ChatListRenderHost {
                    override fun commitActiveInputEngines() {
                        this@MainActivity.commitActiveInputEngines()
                    }

                    override fun cancelStatusUpdates() {
                        conversationPresenceReadFlow.cancelStatusUpdates()
                    }

                    override fun cancelActiveVoiceOperations() {
                        this@MainActivity.cancelActiveVoiceOperations(targetChat = null)
                    }

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun handleChatAccessibilityAction(
                        actionId: Int,
                        chat: ChatModel,
                    ): Boolean = this@MainActivity.handleChatAccessibilityAction(actionId, chat)

                    override fun loadMoreChatsForActiveTab() {
                        this@MainActivity.loadMoreChatsForActiveTab()
                    }

                    override fun focusChatAt(position: Int) {
                        this@MainActivity.focusChatAt(position)
                    }

                    override fun updateActiveCallOverlay() {
                        this@MainActivity.updateActiveCallOverlay()
                    }
                },
            tabs =
                object : ChatListRenderTabs {
                    override fun setupTabs(rootView: View) {
                        this@MainActivity.setupTabs(rootView)
                    }

                    override fun renderChatFolderTabs(rootView: View) {
                        this@MainActivity.renderChatFolderTabs(
                            rootView,
                            visibleFolders(telegramManager.chatFolders.value),
                        )
                    }

                    override fun applyChatListSoftkeys() {
                        this@MainActivity.applyChatListSoftkeys()
                    }

                    override fun applyChatFilterAndDebounce() {
                        this@MainActivity.applyChatFilterAndDebounce(
                            currentChatTypeFilter,
                            archivedMode = isArchivedTabSelected,
                            foldersMode = isFoldersTabSelected,
                        )
                    }
                },
        )
    }

    // Parity B8: download manager (active downloads, pause/cancel),
    // reached from Settings (same lazy-holder pattern as above).
    private val downloadManagerDialogs by lazy {
        DownloadManagerDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        })
    }

    // Parity B10 slice 2: on-device voice model download, reached
    // from Settings beside the speech server (same lazy-holder pattern).
    private val voiceModelSettings by lazy {
        VoiceModelSettings(this) { text, error -> showToast(text, error) }
    }

    // Parity B9: shared-media browser (photos/videos/files/links/
    // voice/audio per chat), reached from Attach & Actions beside
    // Search and Jump to Date. Selecting a row jumps the
    // conversation to that message.
    private val sharedMediaDialogs by lazy {
        SharedMediaDialogs(
            this,
            telegramManager,
            { text, error -> showToast(text, error) },
            { chatId, messageId -> chatHistoryDialogs.jumpConversationToMessage(chatId, messageId) },
        )
    }

    // Parity B12 slice 2: Settings account list (switch / add up
    // to 3 accounts). On a switch the host leaves Settings for the
    // login/connecting screen — the auth collector does not
    // navigate away from Settings, and the new slot may need the
    // login flow (free slot) or go straight to Ready (occupied).
    private val accountSwitchDialogs by lazy {
        AccountSwitchDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }) {
            showLoginScreen(AuthState.Initial)
        }
    }

    // Parity A1: SD-card session backup / restore Settings entries
    // (same lazy-holder pattern as storageSettingsDialogs above).
    private val sessionBackupDialogs by lazy {
        SessionBackupDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, REQ_STORAGE_PERM)
    }

    // CODE-01 slice 2: chat mute + blocked-users dialogs, extracted
    // into ui/ChatMuteBlockedUsersDialogs (same lazy-holder pattern).
    private val chatMuteBlockedUsersDialogs by lazy {
        ChatMuteBlockedUsersDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, { commitActiveInputEngines() }, { currentScreen == Screen.SETTINGS })
    }

    // CODE-01 slice 3: passcode lock dialogs + unlock screen,
    // extracted into ui/PasscodeLockDialogs (same lazy-holder pattern).
    // The entry field and the unlock method stay here: the
    // NavigationInterceptorTest suite reaches both by reflection.
    private val passcodeLockDialogs by lazy {
        PasscodeLockDialogs(
            activity = this,
            notify = { text, error ->
                showToast(
                    text,
                    error,
                )
            },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : PasscodeLockHost {
                    override fun navigateToPasscode(render: () -> Unit) {
                        navigateTo(Screen.PASSCODE_LOCK, render)
                    }

                    override fun setCurrentScreen(screen: Screen) {
                        currentScreen = screen
                    }

                    override fun showMainOrLogin() {
                        this@MainActivity.showMainOrLogin()
                    }

                    override fun onPasscodeReset() {
                        handlePasscodeReset()
                    }

                    override fun onUnlocked() {
                        handlePasscodeUnlocked()
                    }
                },
            mainContainer = mainContainer,
            softkeyManager = softkeyManager,
            getPasscodeEntry = { passcodeEntry },
            setPasscodeEntry = { passcodeEntry = it },
            passcodePinLength = PASSCODE_PIN_LENGTH,
        )
    }

    // CODE-01 slice 4: send-options menus (silent / schedule /
    // effect / dice / poll / video-GIF picker), extracted into
    // ui/SendOptionsDialogs (same lazy-holder pattern). Dispatch,
    // draft/edit state, and the system video picker stay here
    // behind the SendOptionsHost seams.
    private val sendOptionsDialogs by lazy {
        SendOptionsDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : SendOptionsHost {
                    override fun dispatchOutbound(
                        chat: ChatModel,
                        disableNotification: Boolean,
                        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState?,
                        disableLinkPreview: Boolean,
                        effectId: Long,
                    ) {
                        dispatchOutboundMessageWithOptions(
                            chat,
                            disableNotification,
                            schedulingState,
                            disableLinkPreview,
                            effectId,
                        )
                    }

                    override fun draftText(): String = etComposeInput?.text?.toString().orEmpty()

                    override fun isEditing(): Boolean = activeEditMessage != null

                    override fun clearDraft() {
                        etComposeInput?.setText("")
                    }

                    override fun launchVideoPicker() {
                        videoPickerLauncher.launch(pickerIntent("video/*"))
                    }
                },
        )
    }

    // CODE-01 slice 5: forum-topic menus (topic list, create
    // name/colour flow, pin submenu), extracted into
    // ui/ForumTopicDialogs (same lazy-holder pattern). Opening a
    // conversation stays here behind the ForumTopicHost seam.
    private val forumTopicDialogs by lazy {
        ForumTopicDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : ForumTopicHost {
                    override fun openConversation(
                        chat: ChatModel,
                        forceConversation: Boolean,
                    ) {
                        this@MainActivity.openConversation(
                            chat,
                            forceConversation = forceConversation,
                        )
                    }
                },
        )
    }

    // CODE-01 slice 6: Attach & Actions menu, extracted into
    // ui/AttachMenuDialogs (same lazy-holder pattern). Every flow
    // the menu starts that still lives here arrives through the
    // three host seams below.
    private val attachMenuDialogs by lazy {
        AttachMenuDialogs(
            activity = this,
            commitInputEngines = { commitActiveInputEngines() },
            composeHost =
                object : AttachComposeHost {
                    override fun pasteClipboard(text: String) {
                        etComposeInput?.requestFocus()
                        composeInputEngine?.insertText(text)
                    }

                    override fun initiateCall(chat: ChatModel) = initiateCallFlow(chat)

                    override fun startVoiceRecording(chat: ChatModel) = startVoiceRecordingFlow(chat)

                    override fun startVideoNote(chat: ChatModel) = startVideoNoteFlow(chat)

                    override fun startDictation(chat: ChatModel) = dictationFlow.startDictationFlow(chat)

                    override fun showSendMediaPicker(
                        chat: ChatModel,
                        isPhoto: Boolean,
                    ) = this@MainActivity.showSendMediaPicker(chat, isPhoto)

                    override fun sendLocation(chat: ChatModel) = locationFlow.sendLocationFlow(chat)

                    override fun showGifStickerPicker(
                        chat: ChatModel,
                        initialIsGif: Boolean,
                    ) = showGifStickerPickerDialog(chat, initialIsGif)

                    override fun showSymbols() {
                        showSymbolsDialog { sym -> composeInputEngine?.insertSymbol(sym) }
                    }
                },
            chatHost =
                object : AttachChatHost {
                    override fun showBotCommands(chat: ChatModel) = showBotCommandsMenu(chat)

                    override fun showQuickReplies(chat: ChatModel) = showQuickRepliesMenu(chat)

                    override fun showGroupMembers(chat: ChatModel) = groupAdminDialogs.showGroupMembersMenu(chat)

                    override fun showGroupInfoEdit(chat: ChatModel) = groupAdminDialogs.showGroupInfoEditMenu(chat)

                    override fun showSelfDestructTimer(chat: ChatModel) = showSelfDestructTimerMenu(chat)

                    override fun showProfile(chat: ChatModel) = showProfileScreen(chat)

                    override fun showSearchInChat(chat: ChatModel) = chatHistoryDialogs.showSearchInChatDialog(chat)

                    override fun showJumpToDate(chat: ChatModel) = chatHistoryDialogs.showJumpToDateMenu(chat)

                    override fun isChatMuted(chatId: Long) = telegramManager.isChatMuted(chatId)
                },
            historyHost =
                object : AttachHistoryHost {
                    override fun showImportCloudHistory(chat: ChatModel) = chatHistoryDialogs.showImportCloudHistoryDialog(chat)

                    override fun showExportChatHistory(chat: ChatModel) = chatHistoryDialogs.showExportChatHistoryDialog(chat)

                    override fun showClearChatHistory(chat: ChatModel) = chatHistoryDialogs.showClearChatHistoryDialog(chat)

                    override fun showChatExportFormat(
                        chatId: Long,
                        title: String,
                    ) = chatListOptionsDialogs.showChatExportFormatDialog(chatId, title)

                    override fun pickPhotoAlbum(chat: ChatModel) = pickerResultHandlers.pickPhotoAlbum(chat)

                    override fun showFormattingMenu() = this@MainActivity.showFormattingMenu()

                    override fun showDeleteChat(chat: ChatModel) = showDeleteChatDialog(chat)

                    override fun showReportChat(chat: ChatModel) {
                        reportStatsDialogs.showReportChatMenu(chat, longArrayOf())
                    }
                },
            menus =
                AttachMenuMenus(
                    featureMenus = featureMenus,
                    sendOptionsDialogs = sendOptionsDialogs,
                    forumTopicDialogs = forumTopicDialogs,
                    chatMuteBlockedUsersDialogs = chatMuteBlockedUsersDialogs,
                    sharedMediaDialogs = sharedMediaDialogs,
                ),
        )
    }

    // CODE-01 slice 7: chat-history flows (jump to date/message,
    // search in chat, clear/import/export history), extracted
    // into ui/ChatHistoryDialogs (same lazy-holder pattern).
    // Conversation-screen state stays here behind the
    // ChatHistoryHost seam.
    private val chatHistoryDialogs by lazy {
        ChatHistoryDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            scope = lifecycleScope,
            host =
                object : ChatHistoryHost {
                    override fun isActiveConversation(chatId: Long): Boolean = activeChat?.id == chatId && currentScreen == Screen.CONVERSATION

                    override fun focusConversationMessage(messageId: Long) {
                        this@MainActivity.focusConversationMessage(messageId)
                    }

                    override fun focusSearchResult(messageId: Long): Boolean {
                        val pos = messageAdapter?.getPositionForMessageId(messageId) ?: -1
                        if (pos == -1) return false
                        rvMessages?.scrollToPosition(pos)
                        rvMessages?.post {
                            rvMessages?.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                        }
                        return true
                    }

                    override fun openConversation(
                        chat: ChatModel,
                        targetMessageId: Long?,
                    ) {
                        this@MainActivity.openConversation(chat, targetMessageId = targetMessageId)
                    }

                    override fun refreshImportedMessages(chatId: Long) {
                        val updated = telegramManager.messages.value[chatId] ?: emptyList()
                        messageAdapter?.submitList(updated)
                        if (updated.isNotEmpty()) {
                            rvMessages?.scrollToPosition(updated.size - 1)
                        }
                    }

                    override fun scheduleClearChatHistory(
                        chat: ChatModel,
                        revoke: Boolean,
                    ) {
                        pendingUndoController.schedule(
                            PendingUndoAction.ClearHistory(
                                chatId = chat.id,
                                chatTitle = chat.title,
                                revoke = revoke,
                            ),
                        )
                        refreshVisibleConversationMessages(chat.id)
                    }
                },
        )
    }

    // CODE-01 slice 8: group-admin menus (members, info edit,
    // permissions, member admin, ban/unban), extracted into
    // ui/GroupAdminDialogs (same lazy-holder pattern). The photo
    // picker's pending id + launcher stay here behind the seam.
    private val groupAdminDialogs by lazy {
        GroupAdminDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : GroupAdminHost {
                    override fun showAddMember(chat: ChatModel) {
                        inviteJoinDialogs.showAddMemberToGroupMenu(chat)
                    }

                    override fun showInviteLinks(chat: ChatModel) {
                        inviteJoinDialogs.showInviteLinksMenu(chat)
                    }

                    override fun showJoinRequests(chat: ChatModel) {
                        inviteJoinDialogs.showJoinRequestsMenu(chat)
                    }

                    override fun showChatStatistics(chat: ChatModel) {
                        reportStatsDialogs.showChatStatisticsMenu(chat)
                    }

                    override fun showChatBoost(chat: ChatModel) {
                        reportStatsDialogs.showChatBoostMenu(chat)
                    }

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun launchGroupPhotoPicker(chatId: Long): Boolean {
                        pickerResultHandlers.setPendingGroupPhotoChatId(chatId)
                        return try {
                            groupPhotoPickerLauncher.launch(pickerIntent("image/*"))
                            true
                        } catch (e: Exception) {
                            pickerResultHandlers.clearPendingGroupPhotoChatId()
                            false
                        }
                    }
                },
        )
    }

    // CODE-01 slice 9: contacts / own-profile / active-sessions
    // menus, extracted into ui/ContactsProfileDialogs (same
    // lazy-holder pattern). The profile-photo launcher stays here
    // behind the seam.
    private val contactsProfileDialogs by lazy {
        ContactsProfileDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : ContactsProfileHost {
                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun launchProfilePhotoPicker(): Boolean =
                        try {
                            profilePhotoPickerLauncher.launch(pickerIntent("image/*"))
                            true
                        } catch (e: Exception) {
                            false
                        }

                    override fun refreshSettingsScreenIfShowing() {
                        if (currentScreen == Screen.SETTINGS) renderSettingsScreen()
                    }
                },
        )
    }

    // CODE-01 slice 10: invite-links / join-requests / add-member
    // menus, extracted into ui/InviteJoinDialogs (same lazy-holder
    // pattern).
    private val inviteJoinDialogs by lazy {
        InviteJoinDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
        )
    }

    // CODE-01 slice 11: report / statistics / boost-giveaway /
    // premium-stars menus, extracted into ui/ReportStatsDialogs
    // (same lazy-holder pattern).
    private val reportStatsDialogs by lazy {
        ReportStatsDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            openConversation = { chat -> openConversation(chat) },
        )
    }

    // CODE-01 slice 12: forward + save-to-device menus, extracted
    // into ui/ForwardSaveDialogs (same lazy-holder pattern).
    private val forwardSaveDialogs by lazy {
        ForwardSaveDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            host =
                object : ForwardSaveHost {
                    override fun showChatPickerDialog(
                        title: String,
                        chats: List<ChatModel>,
                        onChatChosen: (ChatModel) -> Unit,
                        onCancel: (() -> Unit)?,
                        rowLabel: (ChatModel) -> String,
                    ) {
                        shareDeepLinkDialogs.showChatPickerDialog(
                            title,
                            chats,
                            onChatChosen,
                            onCancel,
                            rowLabel,
                        )
                    }

                    override fun withDownloadedMedia(
                        msg: MessageModel,
                        onReady: (MessageModel) -> Unit,
                    ) {
                        this@MainActivity.withDownloadedMedia(msg, onReady)
                    }

                    override fun activeChatTitle(): String = activeChat?.title ?: ""
                },
        )
    }

    // CODE-01 slice 13: stories list/viewer/posting menus,
    // extracted into ui/StoriesDialogs (same lazy-holder pattern).
    private val storiesDialogs by lazy {
        StoriesDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : StoriesHost {
                    override fun launchStoryPicker(mimeType: String) {
                        storyPickerLauncher.launch(pickerIntent(mimeType))
                    }

                    override fun takePickerUriPermission(uri: Uri): Boolean = this@MainActivity.takePickerUriPermission(uri)

                    override fun openMediaViewer(
                        msg: MessageModel,
                        onStepAdjacent: ((Int) -> Boolean)?,
                    ): MediaViewerDialog =
                        this@MainActivity.openMediaViewer(
                            msg = msg,
                            onStepAdjacent = onStepAdjacent,
                        )
                },
        )
    }

    // CODE-01 slice 14: chat folder + wallpaper/theme menus,
    // extracted into ui/ChatFolderAppearanceDialogs (same
    // lazy-holder pattern).
    private val chatFolderAppearanceDialogs by lazy {
        ChatFolderAppearanceDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : ChatFolderAppearanceHost {
                    override fun folderOpenerView(): View? = savedFocusView ?: currentFocus

                    override fun selectAllFolderChats() {
                        activeFolderId = null
                        activeFolderFilter = null
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }

                    override fun selectFolder(
                        folderId: Int,
                        folderTitle: String,
                    ) {
                        activeFolderId = folderId
                        activeFolderFilter = folderTitle
                        telegramManager.loadFolderChats(folderId)
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }

                    override fun isFolderSelected(folderId: Int): Boolean {
                        return isFoldersTabSelected && activeFolderId == folderId
                    }

                    override fun showChatFoldersManager(
                        startInCreateMode: Boolean,
                        initialIncludedChatId: Long?,
                        openerView: View?,
                    ) {
                        showChatFoldersManagerDialog(
                            startInCreateMode = startInCreateMode,
                            initialIncludedChatId = initialIncludedChatId,
                            openerView = openerView,
                        )
                    }

                    override fun messagesList(): RecyclerView? = rvMessages
                },
        )
    }

    // CODE-01 slice 15: per-message actions menu, extracted into
    // ui/MessageOptionsDialogs (same lazy-holder pattern).
    private val messageOptionsDialogs by lazy {
        MessageOptionsDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            forwardSaveDialogs = forwardSaveDialogs,
            featureMenus = featureMenus,
            reportStatsDialogs = reportStatsDialogs,
            voicePlayer = { voicePlayer },
            hosts =
                MessageOptionsHosts(
                    compose =
                        object : MessageComposeHost {
                            override fun resendMessage(msg: MessageModel) = handleResendMessage(msg)

                            override fun showReactionPicker(msg: MessageModel) = showReactionPickerDialog(msg)

                            override fun startReply(msg: MessageModel) = startReplyToMessage(msg)

                            override fun jumpToQuotedMessage(quotedMessageId: Long) {
                                this@MainActivity.jumpToQuotedMessage(quotedMessageId)
                            }

                            override fun isCaptionableMedia(msg: MessageModel): Boolean = this@MainActivity.isCaptionableMedia(msg)

                            override fun startEditing(msg: MessageModel) = startEditingMessage(msg)

                            override fun currentChat(): ChatModel? = activeChat
                        },
                    assist =
                        object : MessageAssistHost {
                            override fun readAloud(msg: MessageModel) = readAloudDialogs.readMessageAloud(msg)

                            override fun translate(msg: MessageModel) = mcpAssistDialogs.translateMessage(msg)

                            override fun summarize(msg: MessageModel) = mcpAssistDialogs.summarizeMessage(msg)

                            override fun hasLocalPhotoFile(msg: MessageModel): Boolean = mcpAssistDialogs.hasLocalPhotoFile(msg)

                            override fun describeImage(msg: MessageModel) = mcpAssistDialogs.describeMessageImage(msg)
                        },
                    media =
                        object : MessageMediaHost {
                            override fun openMediaViewer(msg: MessageModel) {
                                this@MainActivity.openMediaViewer(msg)
                            }

                            override fun handlePaidMedia(msg: MessageModel) = paidMediaDialogs.handlePaidMediaAction(msg)

                            override fun showPollVote(msg: MessageModel) = showPollVoteMenu(msg)

                            override fun playVoice(msg: MessageModel) = voicePlaybackFlow.handlePlayVoiceMessage(msg)

                            override fun transcribeVoice(msg: MessageModel) = handleTranscribeVoiceMessage(msg)

                            override fun setVoiceSpeed(
                                msg: MessageModel,
                                speed: Float,
                            ) {
                                voicePlayer.setPlaybackSpeed(speed)
                                messageAdapter?.setPlaybackSpeed(speed)
                                activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                            }
                        },
                ),
        )
    }

    // CODE-01 slice 16: chat-list options / new-chat / search /
    // export menus, extracted into ui/ChatListOptionsDialogs
    // (same lazy-holder pattern).
    private val chatListOptionsDialogs by lazy {
        ChatListOptionsDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            holders =
                ChatListMenuHolders(
                    featureMenus = featureMenus,
                    storiesDialogs = storiesDialogs,
                    reportStatsDialogs = reportStatsDialogs,
                    contactsProfileDialogs = contactsProfileDialogs,
                    chatMuteBlockedUsersDialogs = chatMuteBlockedUsersDialogs,
                    chatFolderAppearanceDialogs = chatFolderAppearanceDialogs,
                ),
            hosts =
                ChatListOptionsHosts(
                    nav =
                        object : ChatListNavHost {
                            override fun focusedOrTopChat(): ChatModel? = getFocusedOrTopChat()

                            override fun openConversation(
                                chat: ChatModel,
                                targetMessageId: Long?,
                            ) {
                                this@MainActivity.openConversation(chat, targetMessageId)
                            }

                            override fun showSettings() = showSettingsScreen()

                            override fun showChatFoldersManager(openerView: View?) {
                                showChatFoldersManagerDialog(openerView = openerView)
                            }

                            override fun folderOpenerView(): View? = savedFocusView ?: currentFocus

                            override fun openBrowser() = this@MainActivity.openBrowser()

                            override fun showImageBrowser() = this@MainActivity.showImageBrowser()

                            override fun showMcpTest() = showMcpTestDialog()

                            override fun performLogout() = this@MainActivity.performLogout()
                        },
                    chat =
                        object : ChatListChatHost {
                            override fun archiveOrUnarchive(chat: ChatModel) {
                                undoFlow.archiveOrUnarchiveChatWithUndo(chat)
                            }

                            override fun showDeleteChat(chat: ChatModel) = showDeleteChatDialog(chat)
                        },
                    showCalls = { onlyMissed -> showCallsScreen(onlyMissed) },
                ),
        )
    }

    // CODE-01 slice 17: share-menu + deep-link handling,
    // extracted into ui/ShareDeepLinkDialogs (same lazy-holder
    // pattern).
    private val shareDeepLinkDialogs by lazy {
        ShareDeepLinkDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            host =
                object : ShareDeepLinkHost {
                    override fun holdProxyItem(item: ProxyItem) {
                        pendingProxyItem = item
                    }

                    override fun isOnLoginScreen(): Boolean = currentScreen == Screen.LOGIN

                    override fun refreshLoginConnection() {
                        updateLoginConnectionState(telegramManager.connectionState.value)
                    }

                    override fun openTelegramLink(link: String) {
                        featureMenus.openTelegramLink(link)
                    }

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }
                },
        )
    }

    // CODE-01 slice 18: read-aloud (MCP/device TTS), extracted
    // into ui/ReadAloudDialogs (same lazy-holder pattern).
    private val readAloudDialogs by lazy {
        ReadAloudDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            voicePlayer = { voicePlayer },
            host =
                object : ReadAloudHost {
                    override fun clearPlayingMessage() {
                        messageAdapter?.setPlayingMessageId(null)
                    }

                    override fun refreshMessageSoftkeys(msg: MessageModel) {
                        activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                    }
                },
        )
    }

    // CODE-01 slice 26: voice/audio playback + 4/6 seek, extracted
    // into ui/VoicePlaybackFlow (same lazy-holder pattern).
    private val voicePlaybackFlow by lazy {
        VoicePlaybackFlow(
            activity = this,
            voicePlayer = { voicePlayer },
            readAloud = { readAloudDialogs },
            host =
                object : VoicePlaybackHost {
                    override fun currentScreen(): Screen = this@MainActivity.currentScreen

                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun withDownloadedMedia(
                        msg: MessageModel,
                        onReady: (MessageModel) -> Unit,
                    ) = this@MainActivity.withDownloadedMedia(msg, onReady)

                    override fun updateSoftkeysForFocusedMessage(
                        chat: ChatModel,
                        msg: MessageModel,
                    ) = this@MainActivity.updateSoftkeysForFocusedMessage(chat, msg)

                    override fun showToast(
                        msg: String,
                        isError: Boolean,
                    ) = this@MainActivity.showToast(msg, isError)
                },
            views =
                VoicePlaybackViews(
                    rvMessages = { rvMessages },
                    etComposeInput = { etComposeInput },
                    messageAdapter = { messageAdapter },
                ),
        )
    }

    // CODE-01 slice 28: voice-note recording, extracted into
    // ui/VoiceRecordingFlow (same lazy-holder pattern); the pending
    // recording lives there behind the delegating property above.
    private val voiceRecordingFlow by lazy {
        VoiceRecordingFlow(
            activity = this,
            reqAudioPerm = REQ_AUDIO_PERM,
            notify = { text, error -> showToast(text, error) },
            voiceRecorder = { voiceRecorder },
            voicePlayer = { voicePlayer },
            softkeyManager = { softkeyManager },
            sendVoiceNote = { chatId, path, durationSeconds ->
                telegramManager.sendVoiceNote(chatId, path, durationSeconds)
            },
            views =
                VoiceRecordingViews(
                    layoutCompose = { layoutCompose },
                    layoutVoiceRecording = { layoutVoiceRecording },
                    tvRecordTimer = { tvRecordTimer },
                    tvRecordStatus = { tvRecordStatus },
                ),
            host =
                object : VoiceRecordingHost {
                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun restoreConversationSoftkeys(chat: ChatModel) {
                        this@MainActivity.restoreConversationSoftkeys(chat)
                    }

                    override fun cancelDictation() = dictationFlow.cancelDictation()

                    override fun stopTts() = readAloudDialogs.stopTts()

                    override fun cancelPcmIfRecording(): Boolean = dictationFlow.cancelPcmIfRecording()

                    override fun onVoiceRecordingAction(
                        chat: ChatModel,
                        action: org.drinkless.tdlib.TdApi.ChatAction,
                    ) {
                        telegramManager.sendChatAction(chat.id, action, chat.activeTopicId)
                    }
                },
        )
    }

    // CODE-01 slice 33: device telephony lookups for login
    // prefill (SIM country, PhoneFormat default country, own
    // number across API levels), extracted into
    // ui/DevicePhoneHelpers.
    private val devicePhoneHelpers by lazy {
        DevicePhoneHelpers(activity = this)
    }

    // CODE-01 slice 32: login focus chain + center-softkey
    // labelling, extracted into ui/LoginFocusSoftkeys.
    private val loginFocusSoftkeys by lazy {
        LoginFocusSoftkeys(
            activity = this,
            host =
                object : LoginFocusHost {
                    override fun loginInput(): EditText? = etLoginInput

                    override fun registerFirstName(): EditText? = etRegisterFirstName

                    override fun registerLastName(): EditText? = etRegisterLastName
                },
        )
    }

    // CODE-01 slice 34: new-number registration (register
    // views, submit validation, terms prompt, dispatch),
    // extracted into ui/RegistrationFlow.
    private val registrationFlow by lazy {
        RegistrationFlow(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            views =
                RegistrationViews(
                    etRegisterFirstName = { etRegisterFirstName },
                    etRegisterLastName = { etRegisterLastName },
                ),
        )
    }

    // CODE-01 slice 35: verification-code login step
    // (WaitCode render, resend state/countdown/click),
    // extracted into ui/WaitCodeFlow.
    private val waitCodeFlow by lazy {
        WaitCodeFlow(
            activity = this,
            telegramManager = telegramManager,
            notify = { text -> showToast(text) },
            setLoginProgress = { inProgress -> updateLoginProgressState(inProgress) },
            clockMs = { loginClockMs() },
            isOnLoginScreen = { currentScreen == Screen.LOGIN },
            views =
                WaitCodeViews(
                    etLoginInput = { etLoginInput },
                    loginInputEngine = { loginInputEngine },
                ),
        )
    }

    // CODE-01 slice 36: login country picker + phone
    // prefill, extracted into ui/LoginCountryPhoneFlow.
    private val loginCountryPhoneFlow by lazy {
        LoginCountryPhoneFlow(
            activity = this,
            telegramManager = telegramManager,
            devicePhoneHelpers = devicePhoneHelpers,
            views =
                LoginCountryPhoneViews(
                    etLoginInput = { etLoginInput },
                    loginInputEngine = { loginInputEngine },
                ),
        )
    }

    // CODE-01 slice 37: login connection/progress status
    // (retry button, status-line ownership guard, submit
    // progress), extracted into ui/LoginStatusFlow.
    private val loginStatusFlow by lazy {
        LoginStatusFlow(
            activity = this,
            telegramManager = telegramManager,
            loginFocusSoftkeys = loginFocusSoftkeys,
            waitCodeFlow = waitCodeFlow,
        )
    }

    // CODE-01 slice 38: pinned-message banner (snippet,
    // pin cycling, jump-to-pinned with history load),
    // extracted into ui/PinnedBannerFlow.
    private val pinnedBannerFlow by lazy {
        PinnedBannerFlow(
            activity = this,
            telegramManager = telegramManager,
            views =
                PinnedBannerViews(
                    layoutPinnedBanner = { layoutPinnedBanner },
                    tvPinnedBannerText = { tvPinnedBannerText },
                    messageAdapter = { messageAdapter },
                ),
            host =
                object : PinnedBannerHost {
                    override fun restoreFocusAfterBannerHidden() {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = true)
                    }

                    override fun focusMessageAt(position: Int) {
                        this@MainActivity.focusMessageAt(position)
                    }

                    override fun setPendingTargetMessageId(messageId: Long) {
                        pendingTargetMessageId = messageId
                    }
                },
        )
    }

    // CODE-01 slice 39: focused-message softkeys + center
    // action, extracted into ui/FocusedMessageSoftkeys.
    private val focusedMessageSoftkeys by lazy {
        FocusedMessageSoftkeys(
            activity = this,
            softkeyManager = { softkeyManager },
            voicePlayer = { voicePlayer },
            menus =
                FocusedMessageSoftkeyMenus(
                    featureMenus = featureMenus,
                    readAloud = { readAloudDialogs },
                    voicePlayback = { voicePlaybackFlow },
                    paidMedia = { paidMediaDialogs },
                ),
            views =
                FocusedMessageSoftkeyViews(
                    messageAdapter = { messageAdapter },
                    etComposeInput = { etComposeInput },
                ),
            host =
                object : FocusedMessageSoftkeyHost {
                    override fun conversationRightSoftkeyLabel(): String {
                        return this@MainActivity.conversationRightSoftkeyLabel()
                    }

                    override fun showMessageOptionsMenu(msg: MessageModel) {
                        this@MainActivity.showMessageOptionsMenu(msg)
                    }

                    override fun handleResendMessage(msg: MessageModel) {
                        this@MainActivity.handleResendMessage(msg)
                    }

                    override fun handleConversationRightSoftkey() {
                        this@MainActivity.handleConversationRightSoftkey()
                    }

                    override fun openMediaViewer(msg: MessageModel) {
                        this@MainActivity.openMediaViewer(msg)
                    }

                    override fun openDocument(msg: MessageModel) {
                        this@MainActivity.openDocument(msg)
                    }

                    override fun showPollVoteMenu(msg: MessageModel) {
                        this@MainActivity.showPollVoteMenu(msg)
                    }

                    override fun updateActiveCallOverlay() {
                        this@MainActivity.updateActiveCallOverlay()
                    }
                },
        )
    }

    // CODE-01 slice 40: media message actions, extracted
    // into ui/MediaMessageActions.
    private val mediaMessageActions by lazy {
        MediaMessageActions(
            activity = this,
            telegramManager = telegramManager,
            notify = { msg, isError -> showToast(msg, isError) },
            commitInputEngines = { commitActiveInputEngines() },
            saveMessageToDevice = { msg -> forwardSaveDialogs.saveMessageToDevice(msg) },
            requestVideoNotePermissions = {
                ActivityCompat.requestPermissions(this, VideoNoteRecorder.requiredPermissions, REQ_VIDEO_NOTE_PERM)
            },
        )
    }

    // CODE-01 slice 41: reply/edit + compose dispatch,
    // extracted into ui/ReplyEditComposeFlow.
    private val replyEditComposeFlow by lazy {
        ReplyEditComposeFlow(
            telegramManager = telegramManager,
            notify = { msg, isError -> showToast(msg, isError) },
            commitInputEngines = { commitActiveInputEngines() },
            views =
                object : ReplyEditComposeViews {
                    override fun etComposeInput(): EditText? = this@MainActivity.etComposeInput

                    override fun layoutReplyEditBar(): View? = this@MainActivity.layoutReplyEditBar

                    override fun tvReplyEditPreview(): TextView? = this@MainActivity.tvReplyEditPreview

                    override fun layoutSlowModeBanner(): View? = this@MainActivity.layoutSlowModeBanner
                },
            host =
                object : ReplyEditComposeHost {
                    override fun activeReplyMessage(): MessageModel? = this@MainActivity.activeReplyMessage

                    override fun setActiveReplyMessage(msg: MessageModel?) {
                        this@MainActivity.activeReplyMessage = msg
                    }

                    override fun activeEditMessage(): MessageModel? = this@MainActivity.activeEditMessage

                    override fun setActiveEditMessage(msg: MessageModel?) {
                        this@MainActivity.activeEditMessage = msg
                    }

                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun updateComposeSoftkeys(chat: ChatModel) {
                        this@MainActivity.updateComposeSoftkeys(chat)
                    }

                    override fun cancelDraftSync() {
                        draftSyncJob?.cancel()
                        draftSyncJob = null
                    }

                    override fun showFormattingMenu(onInsertTag: (prefix: String, suffix: String) -> Unit) {
                        featureMenus.formatting(onInsertTag)
                    }
                },
        )
    }

    // CODE-01 slice 31: chat-list tab strip (dynamic folder
    // tabs, focus chain, fixed-tab clicks), extracted into
    // ui/ChatFolderTabs.
    private val chatFolderTabs by lazy {
        ChatFolderTabs(
            activity = this,
            host =
                object : ChatFolderTabsHost {
                    override fun isFoldersTabSelected(): Boolean = this@MainActivity.isFoldersTabSelected

                    override fun activeFolderId(): Int? = this@MainActivity.activeFolderId

                    override fun activeFolderFilter(): String? = this@MainActivity.activeFolderFilter

                    override fun selectFolder(
                        folderId: Int,
                        folderTitle: String,
                    ) {
                        activeFolderId = folderId
                        activeFolderFilter = folderTitle
                        telegramManager.loadFolderChats(folderId)
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }

                    override fun selectTab(
                        filter: ChatType?,
                        archivedMode: Boolean,
                    ) {
                        activeFolderId = null
                        activeFolderFilter = null
                        applyChatFilterAndDebounce(filter, archivedMode = archivedMode)
                    }

                    override fun showFolderFilterMenu() {
                        chatFolderAppearanceDialogs.showFolderFilterMenu()
                    }
                },
        )
    }

    // CODE-01 slice 30: chat/message accessibility actions,
    // extracted into ui/AccessibilityActions.
    private val accessibilityActions by lazy {
        AccessibilityActions(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            host =
                object : AccessibilityActionsHost {
                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun archiveOrUnarchiveChat(chat: ChatModel) {
                        undoFlow.archiveOrUnarchiveChatWithUndo(chat)
                    }

                    override fun startReply(msg: MessageModel) {
                        startReplyToMessage(msg)
                    }

                    override fun jumpToQuotedMessage(quotedMessageId: Long): Boolean = this@MainActivity.jumpToQuotedMessage(quotedMessageId)

                    override fun showReactionPicker(msg: MessageModel) {
                        showReactionPickerDialog(msg)
                    }

                    override fun transcribeVoice(msg: MessageModel) {
                        handleTranscribeVoiceMessage(msg)
                    }

                    override fun playVoice(msg: MessageModel) {
                        voicePlaybackFlow.handlePlayVoiceMessage(msg)
                    }

                    override fun openLinks(msg: MessageModel) {
                        featureMenus.links(msg)
                    }
                },
        )
    }

    // CODE-01 slice 29: conversation menus (auto-delete timer,
    // send-media/GIF/sticker pickers, bot commands, reactions,
    // call menu), extracted into ui/ConversationMenus.
    private val conversationMenus by lazy {
        ConversationMenus(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            views =
                ConversationMenusViews(
                    etComposeInput = { etComposeInput },
                ),
            host =
                object : ConversationMenusHost {
                    override fun refreshAfterTimerChange(updated: ChatModel) {
                        activeChat = updated
                        if (currentScreen == Screen.CONVERSATION) {
                            openConversation(updated)
                        } else if (currentScreen == Screen.PROFILE) {
                            showProfileScreen(updated)
                        }
                    }

                    override fun pickerIntent(type: String): Intent = this@MainActivity.pickerIntent(type)

                    override fun launchStickerPicker(intent: Intent) {
                        stickerPickerLauncher.launch(intent)
                    }

                    override fun launchPhotoPicker(intent: Intent) {
                        photoPickerLauncher.launch(intent)
                    }

                    override fun launchDocumentPicker(intent: Intent) {
                        documentPickerLauncher.launch(intent)
                    }

                    override fun showBotCommands(chat: ChatModel) {
                        featureMenus.commands(chat)
                    }

                    override fun initiateAudioCall(
                        userId: Long,
                        onResult: (Boolean, String?) -> Unit,
                    ) {
                        inCallScreen.initiateAudioCall(userId, onResult)
                    }
                },
        )
    }

    // CODE-01 slice 27: self-update + bug-report plumbing,
    // extracted into ui/SelfUpdateReportFlow (same lazy-holder
    // pattern); its download/report-flush state lives there.
    private val selfUpdateReportFlow by lazy {
        SelfUpdateReportFlow(this) { text, error -> showToast(text, error) }
    }

    // CODE-01 slice 19: MCP message assist (describe/translate/
    // summarize), extracted into ui/McpMessageAssistDialogs.
    private val mcpAssistDialogs by lazy {
        McpMessageAssistDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            readAloud = { readAloudDialogs },
        )
    }

    // CODE-01 slice 20: paid-media unlock + Stars top-up recovery,
    // extracted into ui/PaidMediaDialogs.
    private val paidMediaDialogs by lazy {
        PaidMediaDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            starsTopUpRecovery = starsTopUpRecovery,
            openMediaViewer = { msg -> openMediaViewer(msg) },
        )
    }

    // CODE-01 slice 21: dictation, extracted into ui/DictationFlow.
    private val dictationFlow by lazy {
        DictationFlow(
            activity = this,
            notify = { text, error -> showToast(text, error) },
            keypadTimeoutMs = { telegramManager.keypadTimeoutMs },
            reqAudioPerm = REQ_AUDIO_PERM,
            voiceRecorder = { voiceRecorder },
            softkeyManager = { softkeyManager },
            views =
                DictationViews(
                    layoutCompose = { layoutCompose },
                    layoutVoiceRecording = { layoutVoiceRecording },
                    tvRecordTimer = { tvRecordTimer },
                    tvRecordStatus = { tvRecordStatus },
                    etComposeInput = { etComposeInput },
                    composeInputEngine = { composeInputEngine },
                ),
            host =
                object : DictationHost {
                    override fun handleVoiceRecordingError(
                        chat: ChatModel,
                        error: VoiceRecorderError,
                    ) {
                        this@MainActivity.handleVoiceRecordingError(chat, error)
                    }

                    override fun cancelActiveVoiceOperations(chat: ChatModel) {
                        this@MainActivity.cancelActiveVoiceOperations(chat)
                    }

                    override fun restoreConversationSoftkeys(chat: ChatModel) {
                        this@MainActivity.restoreConversationSoftkeys(chat)
                    }

                    override fun mcpFailureLine(failure: McpFailure): String = readAloudDialogs.mcpFailureLine(failure)
                },
        )
    }

    // CODE-01 slice 22: picker-result handlers (attach, group /
    // profile photo, photo album), extracted into
    // ui/PickerResultHandlers. The launchers stay here.
    private val pickerResultHandlers by lazy {
        PickerResultHandlers(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            host =
                object : PickerResultHost {
                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun composeInput(): EditText? = etComposeInput

                    override fun activeReplyMessageId(): Long = activeReplyMessage?.id ?: 0L

                    override fun commitInputEngines() {
                        commitActiveInputEngines()
                    }

                    override fun launchAlbumPicker() {
                        albumPickerLauncher.launch(pickerIntent("image/*", allowMultiple = true))
                    }

                    override fun takePickerUriPermission(uri: Uri): Boolean = this@MainActivity.takePickerUriPermission(uri)

                    override fun clearReplyOrEditMode() {
                        this@MainActivity.clearReplyOrEditMode()
                    }
                },
        )
    }

    // CODE-01 slice 23: in-call screen core (render, status UI,
    // mic-permission gate, call actions, minimize/return),
    // extracted into ui/InCallScreen. The active-call overlay
    // and softkey sync stay here.
    private val inCallScreen by lazy {
        InCallScreen(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            softkeyManager = { softkeyManager },
            callAudioPermissionRequestCode = REQ_CALL_AUDIO_PERM,
            hosts =
                InCallHosts(
                    nav =
                        object : InCallNavHost {
                            override fun navigateToInCall(render: () -> Unit) {
                                navigateTo(Screen.IN_CALL, render)
                            }

                            override fun cancelVoiceOperations(targetChat: ChatModel?) {
                                cancelActiveVoiceOperations(targetChat)
                            }

                            override fun commitInputEngines() {
                                commitActiveInputEngines()
                            }

                            override fun mainContainer(): FrameLayout = this@MainActivity.mainContainer

                            override fun markInCallScreen() {
                                currentScreen = Screen.IN_CALL
                            }

                            override fun isInCallScreen(): Boolean = currentScreen == Screen.IN_CALL

                            override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                            override fun openConversation(chat: ChatModel) {
                                this@MainActivity.openConversation(chat)
                            }

                            override fun showChatList() {
                                showChatListScreen()
                            }
                        },
                    state =
                        object : InCallStateHost {
                            override fun callDurationSec(): Int = this@MainActivity.callDurationSec

                            override fun setCallDurationSec(seconds: Int) {
                                callDurationSec = seconds
                            }

                            override fun isTelegramManagerInitialized(): Boolean = ::telegramManager.isInitialized
                        },
                ),
        )
    }

    internal val callsScreen by lazy {
        CallsScreen(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            softkeyManager = { softkeyManager },
            host =
                object : CallsScreenHost {
                    override fun navigateToCalls(render: () -> Unit) {
                        navigateTo(Screen.CALLS, render)
                    }

                    override fun setCurrentScreen(screen: Screen) {
                        currentScreen = screen
                    }

                    override fun mainContainer(): FrameLayout = this@MainActivity.mainContainer

                    override fun showChatList() {
                        showChatListScreen()
                    }

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun showProfile(chat: ChatModel) {
                        showProfileScreen(chat)
                    }

                    override fun initiateAudioCall(userId: Long) {
                        inCallScreen.initiateAudioCall(userId)
                    }

                    override fun commitInputEngines() {
                        commitActiveInputEngines()
                    }
                },
        )
    }

    // CODE-01 slice 24: location flows (send-location menu, venue
    // entry, GPS send, live-share refresh loop), extracted into
    // ui/LocationFlow. Permission-result handling stays here.
    private val locationFlow by lazy {
        LocationFlow(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            locationHelper = { locationHelper },
            scope = { lifecycleScope },
            locationPermissionRequestCode = REQ_LOC_PERM,
        )
    }

    private val photoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResult(result, "jpg", "Sending photo…") { id, path, caption ->
                telegramManager.sendPhoto(id, path, caption)
            }
        }

    private val videoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResult(result, "mp4", "Sending video…") { id, path, caption ->
                telegramManager.sendVideo(id, path, 0, caption)
            }
        }

    private val documentPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResult(result, "bin", "Sending file…") { id, path, caption ->
                telegramManager.sendDocument(id, path, caption)
            }
        }

    private val stickerPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResult(result, "webp", "") { id, path, _ ->
                telegramManager.sendLocalSticker(id, path)
            }
        }

    // Story posting (parity A2 step 6): one picker for photo or
    // video stories; the kind is resolved from the returned URI's
    // MIME type, so no pending-kind state is needed. Unlike the
    // attach pickers this needs no active chat.
    private val storyPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            storiesDialogs.handleStoryPickerResult(result)
        }

    // C1 slice 2: group/channel photo picker. The target chat id
    // is held by pickerResultHandlers (CODE-01 slice 22) because
    // the edit menu is not the active chat flow.

    private val groupPhotoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handleGroupPhotoPickerResult(result)
        }

    // C12: own profile photo picker, same SAF route as the
    // group photo above; no target state needed, it is always
    // the signed-in account.
    private val profilePhotoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handleProfilePhotoPickerResult(result)
        }

    private val albumPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.receivePhotoAlbum(result.resultCode, result.data)
        }

    /**
     * System picker intent (Joe-reported Dec 9 2026: attaching a photo
     * failed with "Permission Denial ... requires READ_EXTERNAL_STORAGE,
     * or grantUriPermission()" on a raw media:// URI). ACTION_GET_CONTENT
     * hands back a URI with only a temporary grant, and some pickers
     * (notably the stock gallery on Joe's Schok) return a bare MediaStore
     * URI with no grant at all — reading it then needs the storage
     * permission the app deliberately does not request. ACTION_OPEN_DOCUMENT
     * (Storage Access Framework, API 19+) returns a URI the app can keep
     * via [takePickerUriPermission], so the attach works with no storage
     * permission at all.
     */
    internal fun pickerIntent(
        type: String,
        allowMultiple: Boolean = false,
    ): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            this.type = type
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
        }

    /**
     * Take the persistable read grant for a URI returned by the system
     * picker. Returns true when the grant stuck; false when the URI
     * came from a picker that only gives a temporary grant (or none) —
     * the copy in the attach path still runs while that grant is live,
     * so a false here is not fatal, it just means no lasting access.
     * Never throws.
     */
    internal fun takePickerUriPermission(uri: Uri): Boolean {
        return try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    internal var currentScreen: Screen = Screen.CHAT_LIST
    internal var activeChat: ChatModel? = null

    internal var pendingTargetChatId: Long = 0L
    internal var pendingOpenMissedCalls: Boolean = false
    internal var pendingProxyItem: ProxyItem? = null

    private var pendingTargetMessageId: Long? = null
    private var callDurationSec: Int = 0
    private var pendingNavigationAction: (() -> Unit)? = null
    private var lastHandledCallId: Int? = null

    private fun navigateTo(
        targetScreen: Screen,
        action: () -> Unit,
    ) {
        if (currentScreen == Screen.IN_CALL && targetScreen != Screen.IN_CALL) {
            inCallScreen.cleanupInCallAudio()
        }
        if (PasscodeManager.isLocked(this) && targetScreen != Screen.PASSCODE_LOCK) {
            pendingNavigationAction = action
            passcodeLockDialogs.renderPasscodeUnlockScreen()
            return
        }
        if (targetScreen != Screen.PASSCODE_LOCK) {
            pendingNavigationAction = null
        }
        action()
    }

    // Chat List State (tab/filter fields live in chatListTabFilter,
    // CODE-01 slice 43; delegating properties keep call sites)
    private var currentChatTypeFilter: ChatType?
        get() = chatListTabFilter.currentChatTypeFilter
        set(value) {
            chatListTabFilter.currentChatTypeFilter = value
        }
    private var isArchivedTabSelected: Boolean
        get() = chatListTabFilter.isArchivedTabSelected
        set(value) {
            chatListTabFilter.isArchivedTabSelected = value
        }
    private var isFoldersTabSelected: Boolean
        get() = chatListTabFilter.isFoldersTabSelected
        set(value) {
            chatListTabFilter.isFoldersTabSelected = value
        }
    private var activeFolderId: Int?
        get() = chatListTabFilter.activeFolderId
        set(value) {
            chatListTabFilter.activeFolderId = value
        }
    private var activeFolderFilter: String?
        get() = chatListTabFilter.activeFolderFilter
        set(value) {
            chatListTabFilter.activeFolderFilter = value
        }
    private var chatListAdapter: ChatListAdapter?
        get() = chatListTabFilter.chatListAdapter
        set(value) {
            chatListTabFilter.chatListAdapter = value
        }
    private var rvChats: RecyclerView? = null
    private var tabDebounceJob: kotlinx.coroutines.Job?
        get() = chatListTabFilter.tabDebounceJob
        set(value) {
            chatListTabFilter.tabDebounceJob = value
        }
    private var focusedChatId: Long? = null

    // Conversation State
    private var messageAdapter: MessageAdapter? = null
    private var rvMessages: RecyclerView? = null
    private var etComposeInput: EditText? = null
    private var composeInputEngine: KeypadInputEngine? = null
    private var draftSyncJob: Job? = null
    private var tvConvSubtitle: TextView? = null
    private var activeReplyMessage: MessageModel? = null
    private var activeEditMessage: MessageModel? = null
    private var layoutReplyEditBar: View? = null
    private var btnCancelReplyEdit: Button? = null
    private var btnJumpToBottom: Button? = null
    private var btnSendMessage: Button? = null
    private var focusedMessageId: Long? = null
    private var initialConversationScrollDone: Boolean = false
    private var lastAutoLoadedOldestMsgId: Long = 0L
    private var tvReplyEditPreview: TextView? = null
    private var layoutPinnedBanner: View? = null
    private var tvPinnedBannerText: TextView? = null
    private var layoutSlowModeBanner: View? = null
    private var tvSlowModeBannerText: TextView? = null

    // Voice Recording State
    private var layoutVoiceRecording: LinearLayout? = null
    private var layoutCompose: LinearLayout? = null
    private var tvRecordTimer: TextView? = null
    private var tvRecordStatus: TextView? = null

    // Login State
    private var etLoginInput: EditText? = null
    private var loginInputEngine: KeypadInputEngine? = null

    // CODE-01 slice 36: selected country + catalog live in
    // ui/LoginCountryPhoneFlow; delegating properties keep
    // the phone-submit reads unchanged.
    private var selectedLoginCountry: com.teleflip.app.ui.CountryEntry?
        get() = loginCountryPhoneFlow.selectedLoginCountry
        set(value) {
            loginCountryPhoneFlow.selectedLoginCountry = value
        }
    private var loginCountryCatalog: List<com.teleflip.app.ui.CountryEntry>
        get() = loginCountryPhoneFlow.loginCountryCatalog
        set(value) {
            loginCountryPhoneFlow.loginCountryCatalog = value
        }
    private var etRegisterFirstName: EditText? = null
    private var etRegisterLastName: EditText? = null
    private var registerFirstNameEngine: KeypadInputEngine? = null
    private var registerLastNameEngine: KeypadInputEngine? = null

    // CODE-01 slice 34: pending registration names live in
    // ui/RegistrationFlow; delegating properties keep the
    // auth-reset clear sites unchanged.
    private var pendingRegisterFirstName: String
        get() = registrationFlow.pendingFirstName
        set(value) {
            registrationFlow.pendingFirstName = value
        }
    private var pendingRegisterLastName: String
        get() = registrationFlow.pendingLastName
        set(value) {
            registrationFlow.pendingLastName = value
        }
    private var qrGenerationJob: Job? = null

    // CODE-01 slice 35: the resend countdown job lives in
    // ui/WaitCodeFlow; a delegating property keeps the cancel
    // sites (destroy, login re-render) unchanged.
    private var resendCountdownJob: Job?
        get() = waitCodeFlow.resendCountdownJob
        set(value) {
            waitCodeFlow.resendCountdownJob = value
        }

    @VisibleForTesting
    internal var loginClockMs: () -> Long = { System.currentTimeMillis() }

    // Settings State
    private val settingsInputEngines = mutableMapOf<Int, KeypadInputEngine>()

    // Passcode Lock State — the entry stays here (not in
    // ui/PasscodeLockDialogs): NavigationInterceptorTest reaches it
    // by reflection, and the keypad router below reads it directly.
    internal var passcodeEntry: String = ""

    companion object {
        private const val REQ_CALL_AUDIO_PERM = 1015
        private const val REQ_VIDEO_NOTE_PERM = 1016
        private const val REQ_AUDIO_PERM = 1001
        private const val REQ_LOC_PERM = 1002
        private const val REQ_PHONE_PERM = 1003
        private const val REQ_STORAGE_PERM = 1004
        private const val REQ_NOTIFICATION_PERM = 1005
        private const val BYTES_PER_MB = 1024 * 1024L
        private const val MUTE_1_HOUR_SEC = 3600
        private const val MUTE_8_HOURS_SEC = 28800
        private const val MUTE_2_DAYS_SEC = 172800
        private const val MUTE_FOREVER_SEC = Int.MAX_VALUE
        private const val PASSCODE_PIN_LENGTH = 4

        /**
         * Intent extra the theme cycle button sets before recreate():
         * onCreate re-opens Settings after the restart so Joe stays
         * where he was instead of dropping to the chat list.
         */
        internal const val EXTRA_REOPEN_SETTINGS: String = "com.teleflip.app.extra.REOPEN_SETTINGS"

        internal val SETTINGS_CENTER_LABELS: Map<Int, String> =
            mapOf(
                R.id.layout_settings_profile_card to "Edit",
                R.id.sp_keypad_timeout to "Select",
                R.id.btn_toggle_bg_notifications to "Toggle",
                R.id.btn_sync_contacts to "Toggle",
                R.id.btn_edit_profile to "Edit",
                R.id.btn_profile_photo to "Edit",
                R.id.btn_change_phone to "Change",
                R.id.btn_accounts to "Open",
                R.id.btn_chat_folders to "Open",
                R.id.btn_star_subscriptions to "Open",
                R.id.btn_telegram_privacy to "Open",
                R.id.btn_two_step to "Open",
                R.id.btn_active_sessions to "Open",
                R.id.btn_blocked_users to "Open",
                R.id.btn_passcode_lock to "Open",
                R.id.btn_proxy_settings to "Open",
                R.id.btn_mcp_settings to "Open",
                R.id.btn_voice_model to "Open",
                R.id.btn_storage_location to "Select",
                R.id.btn_theme to "Switch",
                R.id.btn_font_size to "Switch",
                R.id.btn_keypad to "Open",
                R.id.btn_auto_download to "Select",
                R.id.btn_downloads to "Open",
                R.id.btn_keep_media to "Select",
                R.id.btn_chat_cache_size to "Select",
                R.id.btn_save_to_gallery to "Toggle",
                R.id.btn_clear_cache to "Clear",
                R.id.btn_backup_session to "Back Up",
                R.id.btn_restore_session to "Restore",
                R.id.btn_check_updates to "Check",
                R.id.btn_ask_question to "Open",
                R.id.btn_telegram_faq to "Open",
                R.id.btn_send_bug_reports to "Send",
                R.id.btn_save_config to "Save",
                R.id.btn_logout to "Log Out",
                R.id.btn_back_to_chats to "Back",
            )

        internal fun cleanAndFormatPhoneNumber(raw: String?): String? = PhoneNumberFormat.cleanAndFormat(raw)
    }

    override fun attachBaseContext(newBase: Context) {
        // Font-size setting (parity B6): scale every sp in the app
        // by wrapping the base context before inflation.
        super.attachBaseContext(FontSizeApplier.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Stored theme BEFORE super.onCreate(), or the window keeps
        // the manifest theme (1.1.0 scope, Joe-reported 1.0.7 bug (f)).
        ThemeApplier.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        EdgeToEdge.apply(this)

        // Crash-report port (P-01): the handler already installed
        // in TeleFlipApp.onCreate; this second init re-attaches
        // the log file / queue and does not re-wrap the handler.
        selfUpdateReportFlow.initCrashReporter()
        selfUpdateReportFlow.registerReportFlushNetworkCallback()

        val phonePerms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_CONTACTS)
        }
        if (phonePerms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, phonePerms.toTypedArray(), REQ_PHONE_PERM)
        }
        // MAN-01: POST_NOTIFICATIONS is a runtime permission from API 33;
        // without asking, message alerts stay silently off on newer phones.
        // Below API 33 it is auto-granted, so the gate skips the request.
        if (NotificationPermission.shouldRequest(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            )
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION_PERM)
        }

        mainContainer = findViewById(R.id.main_container)

        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        val tvLsk = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRsk = findViewById<TextView>(R.id.tv_softkey_right)
        softkeyManager = SoftkeyManager(softkeyBar, tvLsk, tvCenter, tvRsk)
        setupActiveCallOverlay()

        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (voiceRecorder.isRecording() || pendingVoiceRecording != null) {
                        activeChat?.let { cancelVoiceRecordingUI(it) }
                        return
                    }
                    if (currentScreen == Screen.CONVERSATION && inlineBotDrawerController.isVisible()) {
                        inlineBotDrawerController.dismiss(preserveText = true)
                        return
                    }
                    if (currentScreen == Screen.CONVERSATION && (activeReplyMessage != null || activeEditMessage != null)) {
                        clearReplyOrEditMode()
                        return
                    }
                    when (currentScreen) {
                        Screen.PASSCODE_LOCK -> finish()
                        Screen.CONVERSATION -> {
                            val chat = activeChat
                            if (starsTopUpRecovery.returnFromTopUpIfActive(chat)) {
                                return
                            }
                            // Back from a forum topic returns to the
                            // topic list (slice 4); the chat list goes
                            // underneath first so dismissing the list
                            // cannot trap Back in the conversation.
                            if (chat != null &&
                                ForumTopicRecallPolicy.backTarget(chat.isForum) ==
                                ForumTopicRecallPolicy.BackTarget.TOPIC_LIST
                            ) {
                                showChatListScreen()
                                forumTopicDialogs.showForumTopicsMenu(chat)
                            } else {
                                showChatListScreen()
                            }
                        }
                        Screen.PROFILE -> {
                            if (activeChat != null) {
                                openConversation(activeChat!!)
                            } else {
                                showChatListScreen()
                            }
                        }
                        Screen.IN_CALL -> {
                            inCallScreen.minimizeCall()
                        }
                        Screen.SETTINGS -> {
                            if (telegramManager.authState.value is AuthState.Ready) {
                                showChatListScreen()
                            } else {
                                showLoginScreen(telegramManager.authState.value)
                            }
                        }
                        Screen.LOGIN -> {
                            if (telegramManager.authState.value is AuthState.WaitCode) {
                                if (!telegramManager.isAuthQueryInProgress) {
                                    telegramManager.showPhoneNumberLogin()
                                }
                            } else {
                                finish()
                            }
                        }
                        Screen.CALLS -> showChatListScreen()
                        Screen.CHAT_LIST -> finish()
                    }
                }
            },
        )

        telegramManager = TelegramManager.getInstance(this)
        voiceRecorder = VoiceRecorder(this)
        voicePlayer = VoicePlayer(this)
        locationHelper = LocationHelper(this)

        NotificationHelper.ensureChannels(this)
        if (telegramManager.backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(this, true)
        }

        observeTelegramState()

        telegramManager.start()

        shareDeepLinkDialogs.handleDeepLinkIntent(intent)
        shareDeepLinkDialogs.handleShareIntent(intent)

        pendingTargetChatId = intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L
        pendingOpenMissedCalls = intent?.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false) ?: false

        intent?.data?.let { uri -> shareDeepLinkDialogs.handleTelegramDeepLink(uri) }

        val hadPendingChatTarget = handleInitialNotificationTargets()

        // Theme change (1.1.0 scope, bug (f)): recreate() drops the
        // activity back to its default screen, so re-open Settings
        // when the cycle button asked for it — unless a notification
        // deep-link target was pending, which wins and opens its chat.
        // When locked, showSettingsScreen() defers via
        // pendingNavigationAction and Settings returns after unlock.
        if (intent?.getBooleanExtra(EXTRA_REOPEN_SETTINGS, false) == true) {
            intent.removeExtra(EXTRA_REOPEN_SETTINGS)
            if (!hadPendingChatTarget) {
                showSettingsScreen()
            }
        }
    }

    private fun handleInitialNotificationTargets(): Boolean {
        val hadPendingTarget = pendingTargetChatId != 0L || pendingOpenMissedCalls
        when {
            PasscodeManager.isLocked(this) -> passcodeLockDialogs.showPasscodeUnlockScreen()
            pendingTargetChatId != 0L -> {
                val targetId = pendingTargetChatId
                pendingTargetChatId = 0L
                val targetChat =
                    telegramManager.chats.value.find { it.id == targetId }
                        ?: ChatModel(
                            id = targetId,
                            title = "Chat #$targetId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                openConversation(targetChat)
            }
            pendingOpenMissedCalls -> {
                pendingOpenMissedCalls = false
                showCallsScreen(onlyMissed = true)
            }
        }
        return hadPendingTarget
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        shareDeepLinkDialogs.handleDeepLinkIntent(intent)
        shareDeepLinkDialogs.handleShareIntent(intent)
        intent?.data?.let { uri -> shareDeepLinkDialogs.handleTelegramDeepLink(uri) }
        val targetOpenChatId = intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L
        if (targetOpenChatId != 0L) {
            pendingTargetChatId = targetOpenChatId
            if (!PasscodeManager.isLocked(this) && telegramManager.authState.value is AuthState.Ready) {
                val targetChat =
                    telegramManager.chats.value.find { it.id == targetOpenChatId }
                        ?: ChatModel(
                            id = targetOpenChatId,
                            title = "Chat #$targetOpenChatId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                pendingTargetChatId = 0L
                openConversation(targetChat)
            }
        }
        val openMissedCalls = intent?.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false) ?: false
        if (openMissedCalls) {
            pendingOpenMissedCalls = true
            if (!PasscodeManager.isLocked(this) && telegramManager.authState.value is AuthState.Ready) {
                pendingOpenMissedCalls = false
                showCallsScreen(onlyMissed = true)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PasscodeManager.onAppForegrounded(this)
        if (PasscodeManager.isLocked(this) && currentScreen != Screen.PASSCODE_LOCK) {
            val targetScreen = currentScreen
            val restorationAction: () -> Unit =
                when (targetScreen) {
                    Screen.CONVERSATION -> {
                        activeChat?.let { chat -> { renderConversation(chat, pendingTargetMessageId) } }
                            ?: { renderChatListScreen() }
                    }
                    Screen.PROFILE -> {
                        activeChat?.let { chat -> { renderProfileScreen(chat) } }
                            ?: { renderChatListScreen() }
                    }
                    Screen.SETTINGS -> {
                        { renderSettingsScreen() }
                    }
                    Screen.CALLS -> {
                        { callsScreen.renderCallsScreen(callsScreen.isOnlyMissedTab) }
                    }
                    Screen.LOGIN -> {
                        { renderLoginScreen(telegramManager.authState.value) }
                    }
                    else -> {
                        { renderChatListScreen() }
                    }
                }
            navigateTo(targetScreen, restorationAction)
        }
        reopenActiveChatIfReturning()
    }

    /**
     * Returning to the foreground with a conversation open: the chat was
     * closed in onStop, so re-open it. (When locked, the
     * passcode-restoration path above re-renders the conversation, which
     * re-opens it.)
     */
    private fun reopenActiveChatIfReturning() {
        if (PasscodeManager.isLocked(this) || currentScreen != Screen.CONVERSATION) return
        activeChat?.let { telegramManager.openChat(it.id) }
    }

    override fun onResume() {
        super.onResume()
        // Messages that arrived while backgrounded produce no fresh
        // collector emission on return, so re-mark what is now visibly
        // open. markVisibleConversationRead re-checks the gate: nothing
        // is marked unless the conversation is current and resumed.
        markVisibleConversationRead()
        // B3 step 2: a share started before an app restart still
        // needs its refresh loop once we are back in the foreground.
        if (telegramManager.activeLiveShares.value.isNotEmpty()) {
            locationFlow.ensureLiveLocationRefreshLoop()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isActiveCallOverlayFocused()) return
        if (currentScreen == Screen.CHAT_LIST && !isTabViewFocused()) {
            val rv = rvChats ?: return
            val hasItemFocus = currentFocus?.let { rv.findContainingViewHolder(it) } != null
            if (!hasItemFocus) {
                val count = chatListAdapter?.itemCount ?: 0
                if (count > 0) {
                    val targetPos =
                        focusedChatId?.let { id ->
                            chatListAdapter?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                        } ?: 0
                    focusChatAt(targetPos)
                }
            }
        } else if (currentScreen == Screen.CALLS) {
            callsScreen.restoreFocusIfNeeded()
        } else if (currentScreen == Screen.CONVERSATION) {
            val rv = rvMessages
            val hasMsgFocus = currentFocus?.let { rv?.findContainingViewHolder(it) } != null
            if (!hasMsgFocus && !isConversationControlFocused() && etComposeInput?.hasFocus() != true) {
                val msgId = focusedMessageId
                val pos = msgId?.let { messageAdapter?.getPositionForMessageId(it) } ?: -1
                if (pos >= 0) {
                    focusMessageAt(pos)
                } else {
                    etComposeInput?.requestFocus()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        cancelActiveVoiceOperations()
        PasscodeManager.onAppBackgrounded()
        // The conversation is no longer on screen: close the TDLib chat
        // so its open state — and the read marking that rides on it —
        // does not linger while the app is backgrounded (Joe-reported
        // 1.0.7 bug (d): phantom read receipts). Re-opened in onStart
        // when the user returns to the conversation.
        activeChat?.let { telegramManager.closeChat(it.id) }
    }

    override fun onDestroy() {
        super.onDestroy()
        locationFlow.cancelLiveLocationRefresh()
        selfUpdateReportFlow.unregisterReportFlushNetworkCallback()
        mcpAssistDialogs.cancelAll()
        qrGenerationJob?.cancel()
        qrGenerationJob = null
        resendCountdownJob?.cancel()
        resendCountdownJob = null
        cancelActiveVoiceOperations()
        voiceRecorder.cancelRecording()
        dictationFlow.cancelPcmIfRecording()
        voicePlayer.stop()
        readAloudDialogs.shutdownDeviceTts()
        dictationFlow.shutdownDeviceStt()
        inCallScreen.cleanupInCallAudio()
        pendingUndoController.commitPendingImmediately()
        if (isFinishing && !telegramManager.backgroundPushEnabled && !telegramManager.hasOngoingCall) {
            // Crash-report port (P-06, spec §5.4): this is a clean
            // exit — the activity is finishing and nothing (no
            // background service, no ongoing call) keeps the
            // process alive — so the clean-shutdown marker comes
            // off and the next launch files no "previous run ended
            // uncleanly" report. When the service keeps running,
            // the run is NOT over: the marker stays, so a later
            // native crash in the background service is still
            // caught. (The spec's shorthand "when isFinishing"
            // would blind exactly that case on Joe's phone, where
            // the service runs TelegramManager.) The service's own
            // onDestroy owns no shutdown: it also fires on a
            // mid-session push toggle, where the app is still
            // alive and the marker must stay — so it removes
            // nothing.
            // 1.1.4: the removal itself is guarded — a reporter
            // failure during teardown must never crash the exit.
            try {
                CleanShutdownMarker.remove(filesDir)
            } catch (ignored: Throwable) {
                // Diagnostics only; teardown continues regardless.
            }
        }
        if (!telegramManager.backgroundPushEnabled && !telegramManager.hasOngoingCall) {
            telegramManager.stop()
        }
    }

    private fun observeTelegramState() {
        lifecycleScope.launch {
            telegramManager.authState.collectLatest { state ->
                when (state) {
                    is AuthState.Initial, is AuthState.WaitParameters -> {}
                    is AuthState.WaitPhoneNumber -> {
                        if (currentScreen != Screen.SETTINGS) {
                            showLoginScreen(state)
                            // Parity A1 step 5: fresh install / no
                            // session — offer a found session backup
                            // once per process before sign-in.
                            sessionBackupDialogs.maybeOfferFirstRunRestore()
                        }
                    }
                    is AuthState.WaitOtherDeviceConfirmation,
                    is AuthState.WaitCode,
                    is AuthState.WaitPassword,
                    is AuthState.WaitPasswordRecoveryCode,
                    is AuthState.WaitRegistration,
                    is AuthState.Error,
                    -> {
                        if (currentScreen != Screen.SETTINGS) {
                            showLoginScreen(state)
                        }
                    }
                    is AuthState.Ready -> {
                        pendingRegisterFirstName = ""
                        pendingRegisterLastName = ""
                        if (PasscodeManager.isLocked(this@MainActivity)) {
                            // Locked behind passcode screen
                        } else if (currentScreen == Screen.LOGIN || mainContainer.childCount == 0) {
                            if (pendingTargetChatId != 0L) {
                                val targetId = pendingTargetChatId
                                pendingTargetChatId = 0L
                                val targetChat =
                                    telegramManager.chats.value.find { it.id == targetId }
                                        ?: ChatModel(
                                            id = targetId,
                                            title = "Chat #$targetId",
                                            lastMessage = "",
                                            time = "",
                                            unreadCount = 0,
                                            chatType = ChatType.DIRECT,
                                            avatarLetters = "TG",
                                        )
                                openConversation(targetChat)
                            } else if (pendingOpenMissedCalls) {
                                pendingOpenMissedCalls = false
                                showCallsScreen(onlyMissed = true)
                            } else {
                                showChatListScreen()
                            }
                            selfUpdateReportFlow.maybeShowPendingUpdatePrompt()
                        }
                        shareDeepLinkDialogs.maybeOpenPendingShare()
                        shareDeepLinkDialogs.maybeOpenPendingTelegramLink()
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.operationError.collectLatest { error ->
                if (error != null) {
                    showToast(error, isError = true)
                    telegramManager.clearOperationError()
                }
            }
        }
        lifecycleScope.launch {
            telegramManager.connectionState.collectLatest { status ->
                val tvConnectionStatus = findViewById<TextView>(R.id.tv_connection_status)
                tvConnectionStatus?.text = status
                tvConnectionStatus?.announceForAccessibility("Connection status: $status")
                if (currentScreen == Screen.LOGIN) {
                    updateLoginConnectionState(status)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.isAuthQueryInProgressFlow.collectLatest { inProgress ->
                if (currentScreen == Screen.LOGIN) {
                    updateLoginProgressState(inProgress)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.failoverStatus.collectLatest { failoverMsg ->
                if (!failoverMsg.isNullOrBlank() && currentScreen == Screen.LOGIN && !loginStatusOwnedByAuthState()) {
                    val tvStatus = findViewById<TextView>(R.id.tv_login_status)
                    tvStatus?.text = failoverMsg
                    if (failoverMsg.startsWith("🟢")) {
                        tvStatus?.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.focus_highlight_gold))
                    } else if (failoverMsg.startsWith("🔴") || failoverMsg.startsWith("⚠️")) {
                        tvStatus?.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_error))
                    }
                    tvStatus?.announceForAccessibility(failoverMsg)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.chatFolders.collectLatest { folders ->
                if (currentScreen == Screen.CHAT_LIST) {
                    val visible = visibleFolders(folders)
                    val view = mainContainer.getChildAt(0)
                    if (view != null) {
                        renderChatFolderTabs(view, visible)
                    }
                    if (isFoldersTabSelected && activeFolderId != null) {
                        val activeFolder = visible.find { it.id == activeFolderId }
                        if (activeFolder != null) {
                            activeFolderFilter = activeFolder.title
                            applyChatFilterAndDebounce(null, foldersMode = true)
                        } else {
                            activeFolderId = null
                            activeFolderFilter = null
                            applyChatFilterAndDebounce(null)
                        }
                    } else if (isFoldersTabSelected) {
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.folderUnreadCounts.collectLatest { unreadCounts ->
                if (currentScreen == Screen.CHAT_LIST) {
                    val view = mainContainer.getChildAt(0)
                    if (view != null) {
                        chatFolderTabs.updateFolderUnreadBadges(view, unreadCounts)
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.folderChatIds.collectLatest {
                if (currentScreen == Screen.CHAT_LIST && isFoldersTabSelected) {
                    applyChatFilterAndDebounce(null, foldersMode = true)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.slowModeStates.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    startSlowModeTicker(activeChat!!.id)
                }
            }
        }

        lifecycleScope.launch {
            // B5: repaint the open conversation when its wallpaper
            // changes (picked here, or set on another client).
            telegramManager.chatWallpapers.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    chatFolderAppearanceDialogs.applyChatWallpaper(activeChat!!.id)
                }
            }
        }

        lifecycleScope.launch {
            // D2: repaint when the open chat's emoji theme changes
            // (picked here, or set on another client).
            telegramManager.chatThemes.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    chatFolderAppearanceDialogs.applyChatWallpaper(activeChat!!.id)
                }
            }
        }

        undoFlow.startCollecting()

        lifecycleScope.launch {
            telegramManager.chats.collectLatest { chats ->
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    val updatedActive = chats.find { it.id == activeChat?.id }
                    if (updatedActive != null) {
                        activeChat = updatedActive
                        findViewById<TextView>(R.id.tv_conv_star_badge)?.visibility = if (updatedActive.isPremium) View.VISIBLE else View.GONE
                    }
                }
                if (currentScreen == Screen.CHAT_LIST) {
                    val filtered = filterChatsForCurrentTab(chats)
                    val wasEmpty = (chatListAdapter?.itemCount ?: 0) == 0
                    val rv = rvChats
                    val currentFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                    val isListFocused = wasEmpty || currentFocusedVh != null || !isTabViewFocused()
                    val anchorChatId = focusedChatId
                    val anchorTop = currentFocusedVh?.itemView?.top
                    // If the user is sitting at the top of the list, stay at the top so
                    // chats bumped by new messages are immediately visible.
                    val wasAtTop =
                        wasEmpty ||
                            currentFocusedVh?.bindingAdapterPosition == 0 ||
                            (anchorChatId != null && chatListAdapter?.getPositionForChatId(anchorChatId) == 0)
                    chatListAdapter?.submitList(filtered) {
                        if (currentScreen == Screen.CHAT_LIST && filtered.isNotEmpty() && isListFocused && !isTabViewFocused()) {
                            val targetPos =
                                if (wasAtTop) {
                                    0
                                } else {
                                    anchorChatId?.let { id ->
                                        chatListAdapter?.getPositionForChatId(id)?.takeIf { it >= 0 }
                                    } ?: 0
                                }
                            val lm = rv?.layoutManager as? LinearLayoutManager
                            val focusedNow = rv?.focusedChild
                            val alreadyOnTarget =
                                focusedNow != null &&
                                    rv.getChildAdapterPosition(focusedNow) == targetPos
                            if (alreadyOnTarget) {
                                // Focused row already where the restore
                                // would put it; scrolling anyway fights
                                // D-pad scrolling during sync.
                            } else if (wasAtTop) {
                                lm?.scrollToPositionWithOffset(0, 0)
                                focusedChatId = filtered.firstOrNull()?.id
                            } else if (anchorTop != null && targetPos > 0) {
                                lm?.scrollToPositionWithOffset(targetPos, anchorTop)
                            }
                            if (!alreadyOnTarget) {
                                rv?.post {
                                    if (currentScreen == Screen.CHAT_LIST && !isTabViewFocused()) {
                                        rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.let { itemView ->
                                            if (!itemView.hasFocus()) {
                                                itemView.requestFocus()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val emptyView = findViewById<View>(R.id.layout_empty_state)
                    val progressView = findViewById<View>(R.id.progress_chats)

                    if (filtered.isNotEmpty()) {
                        tabDebounceJob?.cancel()
                        progressView?.visibility = View.GONE
                        emptyView?.visibility = View.GONE
                        if (wasEmpty && !isTabViewFocused()) {
                            rvChats?.post {
                                val targetPos =
                                    focusedChatId?.let { id ->
                                        chatListAdapter?.getPositionForChatId(id)?.takeIf { it >= 0 }
                                    } ?: 0
                                rvChats?.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                            }
                        }
                    } else {
                        if (tabDebounceJob?.isActive != true) {
                            if (chats.isEmpty() && telegramManager.connectionState.value != "Offline") {
                                progressView?.visibility = View.VISIBLE
                                emptyView?.visibility = View.GONE
                            } else {
                                progressView?.visibility = View.GONE
                                emptyView?.visibility = View.VISIBLE
                            }
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.messages.collectLatest { map ->
                activeChat?.let { chat ->
                    if (currentScreen == Screen.CONVERSATION) {
                        val rawList =
                            if (pendingUndoController.isHistoryHidden(chat.id)) {
                                emptyList()
                            } else {
                                map[chat.id] ?: emptyList()
                            }
                        val list =
                            if (chat.isForum && chat.activeTopicId != 0L) {
                                rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
                            } else {
                                rawList
                            }
                        val rv = rvMessages
                        val lm = rv?.layoutManager as? LinearLayoutManager
                        val previousCount = messageAdapter?.itemCount ?: 0
                        val previousLastId = if (previousCount > 0) messageAdapter?.getItemAt(previousCount - 1)?.id else null
                        val currentFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                        val isBrowsingMessages = currentFocusedVh != null || (etComposeInput?.hasFocus() != true && focusedMessageId != null)
                        val anchorMsgId =
                            focusedMessageId ?: currentFocusedVh?.adapterPosition?.takeIf { it != RecyclerView.NO_POSITION }?.let {
                                messageAdapter?.getItemAt(it)?.id
                            }
                        val anchorOldPos = anchorMsgId?.let { messageAdapter?.getPositionForMessageId(it) } ?: -1
                        val anchorTopOffset = currentFocusedVh?.itemView?.top

                        messageAdapter?.submitList(list) {
                            if (currentScreen != Screen.CONVERSATION || activeChat?.id != chat.id) return@submitList
                            val liveFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                            val liveBrowsing =
                                isBrowsingMessages ||
                                    liveFocusedVh != null ||
                                    (etComposeInput?.hasFocus() != true && focusedMessageId != null)
                            val liveAnchorId = focusedMessageId ?: anchorMsgId
                            val targetId = pendingTargetMessageId
                            if (targetId != null) {
                                val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
                                if (pos != -1) {
                                    rv?.scrollToPosition(pos)
                                    rv?.post {
                                        rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                                    }
                                    pendingTargetMessageId = null
                                    initialConversationScrollDone = true
                                } else if (!initialConversationScrollDone && list.isNotEmpty()) {
                                    rv?.scrollToPosition(list.size - 1)
                                    initialConversationScrollDone = true
                                }
                            } else if (liveBrowsing && liveAnchorId != null) {
                                val newPos = messageAdapter?.getPositionForMessageId(liveAnchorId) ?: -1
                                if (newPos != -1) {
                                    val targetTop = liveFocusedVh?.itemView?.top ?: anchorTopOffset
                                    if (targetTop != null && newPos != anchorOldPos) {
                                        lm?.scrollToPositionWithOffset(newPos, targetTop)
                                    }
                                    rv?.post {
                                        val vh = rv.findViewHolderForAdapterPosition(newPos)
                                        if (vh != null && !vh.itemView.hasFocus() && etComposeInput?.hasFocus() != true) {
                                            vh.itemView.requestFocus()
                                        }
                                    }
                                }
                            } else if (!initialConversationScrollDone && list.isNotEmpty()) {
                                rv?.scrollToPosition(list.size - 1)
                                initialConversationScrollDone = true
                            } else if (!liveBrowsing && list.size > previousCount && list.isNotEmpty()) {
                                val newLastId = list.last().id
                                val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
                                if (previousCount <= 1 || (newLastId != previousLastId && lastVisible >= previousCount - 3)) {
                                    rv?.scrollToPosition(list.size - 1)
                                }
                            }
                        }
                        updatePinnedMessageBanner(chat, list)
                        markVisibleConversationRead()
                        if (list.size in 1..9) {
                            val oldestId = list.first().id
                            if (oldestId != 0L && oldestId != lastAutoLoadedOldestMsgId) {
                                lastAutoLoadedOldestMsgId = oldestId
                                telegramManager.loadMessages(chat.id, fromMessageId = oldestId)
                            }
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.downloadProgress.collect { progressMap ->
                val adapter = messageAdapter ?: return@collect
                val old = adapter.progressByFileId
                adapter.progressByFileId = progressMap
                if (currentScreen != Screen.CONVERSATION) return@collect
                // A file id can appear in several messages (forwarded copies) —
                // poke every matching row, and only rows whose entry changed.
                val changedIds =
                    (old.keys + progressMap.keys).filterTo(HashSet()) { old[it] != progressMap[it] }
                if (changedIds.isEmpty()) return@collect
                // One pass over the list, not one pass per changed
                // file (progress ticks arrive many times a second
                // during a download; render audit Dec 12 2026).
                adapter.currentList.forEachIndexed { index, message ->
                    if (message.mediaFileId in changedIds) {
                        adapter.notifyItemChanged(index, MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS)
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.activeCall.collectLatest { call ->
                if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
                    if (currentScreen == Screen.IN_CALL) {
                        updateInCallUI(call)
                    } else if (lastHandledCallId != call.callId) {
                        lastHandledCallId = call.callId
                        showInCallScreen(call)
                    } else {
                        updateActiveCallOverlay()
                    }
                } else {
                    lastHandledCallId = null
                    inCallScreen.cleanupInCallAudio()
                    updateActiveCallOverlay()
                    if (currentScreen == Screen.IN_CALL) {
                        if (activeChat != null) {
                            openConversation(activeChat!!)
                        } else {
                            showChatListScreen()
                        }
                    } else {
                        restoreCurrentScreenSoftkeys()
                    }
                }
            }
        }
    }

    private fun commitActiveInputEngines() {
        composeInputEngine?.commitCurrentChar()
        loginInputEngine?.commitCurrentChar()
        registerFirstNameEngine?.commitCurrentChar()
        registerLastNameEngine?.commitCurrentChar()
        settingsInputEngines.values.forEach { it.commitCurrentChar() }
    }

    // =========================================================================
    // SCREEN 1: CHAT LIST
    // =========================================================================
    private fun showChatListScreen() {
        navigateTo(Screen.CHAT_LIST) {
            renderChatListScreen()
        }
    }

    internal fun showCallsScreen(onlyMissed: Boolean = false) {
        callsScreen.showCallsScreen(onlyMissed)
    }

    // CODE-01 slice 48: chat-list render lives in
    // ui/ChatListRenderFlow; stub keeps call sites unchanged.
    private fun renderChatListScreen() {
        chatListRenderFlow.renderChatListScreen()
        inlineBotDrawerController.unbind()
        starsTopUpRecovery.maybePromptRetry(null)
    }

    // CODE-01 slice 43: tab focus / paging / filtering live in
    // ui/ChatListTabFilter; stubs keep call sites unchanged.
    private fun isTabViewFocused(): Boolean = chatListTabFilter.isTabViewFocused()

    private fun loadMoreChatsForActiveTab() {
        chatListTabFilter.loadMoreChatsForActiveTab()
    }

    private fun filterChatsForCurrentTab(allChats: List<ChatModel>): List<ChatModel> = chatListTabFilter.filterChatsForCurrentTab(allChats)

    private fun applyChatFilterAndDebounce(
        filter: ChatType?,
        archivedMode: Boolean = false,
        foldersMode: Boolean = false,
    ) {
        chatListTabFilter.applyChatFilterAndDebounce(filter, archivedMode, foldersMode)
    }

    private fun visibleFolders(folders: List<com.teleflip.app.model.ChatFolderModel>): List<com.teleflip.app.model.ChatFolderModel> {
        return folders.filterNot { pendingUndoController.isFolderHidden(it.id) }
    }

    private fun renderChatFolderTabs(
        rootView: View,
        folders: List<com.teleflip.app.model.ChatFolderModel>,
    ) {
        chatFolderTabs.renderChatFolderTabs(rootView, folders, telegramManager.folderUnreadCounts.value)
    }

    private fun refreshVisibleFolders() {
        if (currentScreen != Screen.CHAT_LIST) return
        val visible = visibleFolders(telegramManager.chatFolders.value)
        val view = mainContainer.getChildAt(0)
        if (view != null) {
            renderChatFolderTabs(view, visible)
        }
        if (isFoldersTabSelected && activeFolderId != null) {
            val activeFolder = visible.find { it.id == activeFolderId }
            if (activeFolder != null) {
                activeFolderFilter = activeFolder.title
                applyChatFilterAndDebounce(null, foldersMode = true)
            } else {
                activeFolderId = null
                activeFolderFilter = null
                applyChatFilterAndDebounce(null)
            }
        } else if (isFoldersTabSelected) {
            applyChatFilterAndDebounce(null, foldersMode = true)
        }
    }

    private fun scheduleFolderDeletionWithUndo(
        folderId: Int,
        folderTitle: String,
    ) {
        pendingUndoController.schedule(
            PendingUndoAction.DeleteFolder(
                folderId = folderId,
                folderTitle = folderTitle,
            ),
        )
        refreshVisibleFolders()
    }

    private fun setupTabs(rootView: View) {
        chatFolderTabs.setupTabs(rootView)
    }

    private fun showChatFoldersManagerDialog(
        startInCreateMode: Boolean = false,
        initialIncludedChatId: Long? = null,
        openerView: View? = null,
        onChanged: (() -> Unit)? = null,
    ) {
        if (openerView != null && activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = openerView
        }
        com.teleflip.app.ui.ChatFoldersDialog(
            context = this,
            telegramManager = telegramManager,
            timeoutMs = telegramManager.keypadTimeoutMs,
            startInCreateMode = startInCreateMode,
            initialIncludedChatId = initialIncludedChatId,
            onFoldersChanged = onChanged,
            onRequestDeleteFolder = { folderId, folderTitle ->
                scheduleFolderDeletionWithUndo(folderId, folderTitle)
                onChanged?.invoke()
            },
            isFolderHidden = { folderId -> pendingUndoController.isFolderHidden(folderId) },
        ).show()
    }

    private fun showToast(
        msg: String,
        isError: Boolean = false,
    ) {
        com.teleflip.app.report.AdbReporter.reportPopup("UI_Popup", msg, isError)
        android.widget.Toast.makeText(this, msg, if (isError) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
        com.teleflip.app.ui.StatusMessageDispatcher.showStatus(this, msg, isError)
    }

    // CODE-01 slice 47: dialog focus state lives in
    // ui/DialogFocusFlow; delegating properties + stubs keep the
    // test-visible surface and BaseDialog call sites unchanged.
    @VisibleForTesting
    internal var activeDialogCount: Int
        get() = dialogFocusFlow.activeDialogCount
        set(value) {
            dialogFocusFlow.activeDialogCount = value
        }

    @VisibleForTesting
    internal var savedFocusView: View?
        get() = dialogFocusFlow.savedFocusView
        set(value) {
            dialogFocusFlow.savedFocusView = value
        }

    fun captureFocusForDialog() {
        dialogFocusFlow.captureFocusForDialog()
    }

    fun onDialogShown() {
        dialogFocusFlow.onDialogShown()
    }

    fun onDialogDismissed() {
        dialogFocusFlow.onDialogDismissed()
    }

    private fun getFocusedOrTopChat(): ChatModel? {
        val focusedView = currentFocus
        val rv = rvChats
        if (focusedView != null && rv != null) {
            val itemView = rv.findContainingItemView(focusedView)
            if (itemView != null) {
                val pos = rv.getChildAdapterPosition(itemView)
                if (pos != RecyclerView.NO_POSITION) {
                    return chatListAdapter?.getItemAt(pos)
                }
            }
        }
        return chatListAdapter?.getItemAt(0)
    }

    // =========================================================================
    // SCREEN 2: CONVERSATION / CHAT
    // =========================================================================
    @androidx.annotation.VisibleForTesting
    @JvmName("openConversation")
    internal fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
        forceConversation: Boolean = false,
    ) {
        // Joe-reported 1.0.7 bug (e): tapping a notification didn't
        // clear it. The notification's own auto-cancel is defeated
        // whenever a TDLib replay re-posts it after the tap, so opening
        // the chat cancels its notification outright — this is the one
        // funnel every open path runs through (chat list, notification
        // tap, deep link, passcode restore), so it also covers the
        // cold-start race where the replay lands before the open.
        NotificationHelper.cancelMessageNotification(this, chat.id)
        // Forum supergroups open on their topic list until a topic
        // is chosen (Joe, Dec 10 2026) instead of one flattened
        // chat; target messages and the explicit all-topics row
        // (forceConversation) go straight to the conversation.
        // Slice 4: a remembered last topic reopens directly, so
        // returning to the group lands where Joe left off; Back
        // from there returns to the topic list.
        if (!forceConversation &&
            ForumTopicNavPolicy.entryFor(
                isForum = chat.isForum,
                activeTopicId = chat.activeTopicId,
                hasTargetMessage = targetMessageId != null,
            ) == ForumTopicNavPolicy.Entry.TOPIC_LIST
        ) {
            val remembered =
                ForumTopicRecallPolicy.reopenTopic(
                    isForum = chat.isForum,
                    activeTopicId = chat.activeTopicId,
                    hasTargetMessage = targetMessageId != null,
                    remembered = ForumTopicMemory.remembered(this, chat.id),
                )
            if (remembered == null) {
                forumTopicDialogs.showForumTopicsMenu(chat)
                return
            }
            telegramManager.selectForumTopic(chat.id, remembered.topicId, remembered.name)
            navigateTo(Screen.CONVERSATION) {
                renderConversation(
                    chat.copy(
                        isForum = true,
                        activeTopicId = remembered.topicId,
                        activeTopicName = remembered.name,
                    ),
                    targetMessageId,
                )
            }
            return
        }
        navigateTo(Screen.CONVERSATION) {
            renderConversation(chat, targetMessageId)
        }
    }

    // CODE-01 slice 45: conversation presence + read-marking live
    // in ui/ConversationPresenceReadFlow; stubs keep call sites.
    private fun conversationStatusText(chat: ChatModel): String = conversationPresenceReadFlow.conversationStatusText(chat)

    private fun startConversationStatusUpdates(chat: ChatModel) {
        conversationPresenceReadFlow.startConversationStatusUpdates(chat)
    }

    private fun visibleTopicMessages(
        chat: ChatModel,
        rawList: List<MessageModel>,
    ): List<MessageModel> = conversationPresenceReadFlow.visibleTopicMessages(chat, rawList)

    private fun markVisibleConversationRead() {
        conversationPresenceReadFlow.markVisibleConversationRead()
    }

    private fun markReadBounded(
        chatId: Long,
        list: List<MessageModel>,
        forumTopicId: Long = 0L,
    ) {
        conversationPresenceReadFlow.markReadBounded(chatId, list, forumTopicId)
    }

    private fun renderConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    ) {
        commitActiveInputEngines()
        activeChat = chat
        pendingTargetMessageId = targetMessageId
        currentScreen = Screen.CONVERSATION
        telegramManager.openChat(chat.id)
        if (chat.chatType == ChatType.CHANNEL) {
            telegramManager.loadSponsoredMessages(chat.id)
        }
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_chat_conversation, mainContainer, true)

        val tvConvTitle = view.findViewById<TextView>(R.id.tv_conv_title)
        tvConvTitle.text = chat.title
        val tvConvStarBadge = view.findViewById<TextView>(R.id.tv_conv_star_badge)
        tvConvStarBadge?.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        val subtitle = view.findViewById<TextView>(R.id.tv_conv_subtitle)
        tvConvSubtitle = subtitle
        subtitle.text = conversationPresenceReadFlow.conversationHeaderSubtitle(chat)
        startConversationStatusUpdates(chat)

        val ivConvAvatar = view.findViewById<ImageView>(R.id.iv_conv_avatar)
        val tvConvAvatar = view.findViewById<TextView>(R.id.tv_conv_avatar)
        ivConvAvatar?.contentDescription = com.teleflip.app.ui.ContentDescriptionFormatter.getAvatarDescription(this, chat.title)
        ivConvAvatar?.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvConvAvatar)

        val openProfileListener = View.OnClickListener { showProfileScreen(chat) }
        tvConvTitle.setOnClickListener(openProfileListener)
        tvConvTitle.isFocusable = false
        ivConvAvatar?.setOnClickListener(openProfileListener)
        ivConvAvatar?.isFocusable = false
        tvConvAvatar?.setOnClickListener(openProfileListener)
        tvConvAvatar?.isFocusable = false

        focusedMessageId = null
        initialConversationScrollDone = false
        lastAutoLoadedOldestMsgId = 0L

        rvMessages = view.findViewById(R.id.rv_messages)
        val layoutManager =
            object : LinearLayoutManager(this) {
                init {
                    stackFromEnd = true
                }

                override fun onRequestChildFocus(
                    parent: RecyclerView,
                    state: RecyclerView.State,
                    child: View,
                    focused: View?,
                ): Boolean {
                    // Prevent RecyclerView from performing unexpected jump-scrolls on tall messages
                    // when focus is managed deterministically via D-Pad in dispatchKeyEvent.
                    return true
                }
            }
        rvMessages?.layoutManager = layoutManager
        rvMessages?.itemAnimator = null
        chatFolderAppearanceDialogs.applyChatWallpaper(chat.id)

        layoutVoiceRecording = view.findViewById(R.id.layout_voice_recording)
        layoutCompose = view.findViewById(R.id.layout_compose)
        tvRecordTimer = view.findViewById(R.id.tv_record_timer)
        tvRecordStatus = view.findViewById(R.id.tv_record_status)
        layoutReplyEditBar = view.findViewById(R.id.layout_reply_edit_bar)
        layoutReplyEditBar?.isFocusable = true
        layoutReplyEditBar?.isClickable = true
        layoutReplyEditBar?.setOnClickListener {
            val targetId = activeReplyMessage?.id ?: activeEditMessage?.id
            if (targetId != null) {
                val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
                if (pos >= 0) {
                    focusMessageAt(pos)
                } else {
                    showToast("Quoted message not found")
                }
            }
        }
        tvReplyEditPreview = view.findViewById(R.id.tv_reply_edit_preview)
        layoutPinnedBanner = view.findViewById(R.id.layout_pinned_banner)
        layoutPinnedBanner?.isFocusable = true
        layoutPinnedBanner?.isClickable = true
        tvPinnedBannerText = view.findViewById(R.id.tv_pinned_banner_text)
        layoutSlowModeBanner = view.findViewById(R.id.layout_slow_mode_banner)
        tvSlowModeBannerText = view.findViewById(R.id.tv_slow_mode_banner_text)
        startSlowModeTicker(chat.id)
        btnCancelReplyEdit = view.findViewById(R.id.btn_cancel_reply_edit)
        btnCancelReplyEdit?.setOnClickListener {
            clearReplyOrEditMode()
        }
        btnJumpToBottom = view.findViewById(R.id.btn_jump_to_bottom)
        btnJumpToBottom?.setOnClickListener {
            val count = messageAdapter?.itemCount ?: 0
            if (count > 0) {
                rvMessages?.smoothScrollToPosition(count - 1)
                focusMessageAt(count - 1)
            }
        }
        activeReplyMessage = null
        activeEditMessage = null

        messageAdapter =
            MessageAdapter(
                onMessageFocused = { focusedMsg ->
                    focusedMessageId = focusedMsg.id
                    updateSoftkeysForFocusedMessage(chat, focusedMsg)
                },
                onMessageAction = { clickedMsg ->
                    handleMessageActionClick(clickedMsg)
                },
                onTranscribeClick = { msg ->
                    handleTranscribeVoiceMessage(msg)
                },
                customEmojiResolver = { key ->
                    telegramManager.getCustomEmojiFilePath(key)
                },
                onMessageAccessibilityAction = { actionId, msg ->
                    handleMessageAccessibilityAction(actionId, msg)
                },
                onQuoteClick = { quotedMessageId ->
                    jumpToQuotedMessage(quotedMessageId)
                },
                onReplyQuoteClick = { quoteMsg ->
                    jumpToQuotedMessage(quoteMsg.replyToMessageId)
                },
                onReactionsClick = { rxnMsg ->
                    showReactionPickerDialog(rxnMsg)
                },
                onInlineControlFocused = { focusedMsg, controlId ->
                    focusedMessageId = focusedMsg.id
                    updateSoftkeysForInlineControl(focusedMsg, controlId)
                },
            )
        rvMessages?.adapter = messageAdapter

        val currentMsgs =
            visibleTopicMessages(chat, telegramManager.messages.value[chat.id] ?: emptyList())
        messageAdapter?.submitList(currentMsgs)
        updatePinnedMessageBanner(chat, currentMsgs)
        // Fresh open: forget the watermark so a chat Joe marked
        // unread by hand is marked read again on opening.
        conversationPresenceReadFlow.resetReadMark()
        markReadBounded(chat.id, currentMsgs, chat.activeTopicId)
        var needsTargetHistoryFetch = false
        if (targetMessageId != null) {
            val pos = messageAdapter?.getPositionForMessageId(targetMessageId) ?: -1
            if (pos != -1) {
                rvMessages?.scrollToPosition(pos)
                rvMessages?.post {
                    rvMessages?.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                }
                pendingTargetMessageId = null
                initialConversationScrollDone = true
            } else {
                pendingTargetMessageId = targetMessageId
                initialConversationScrollDone = true
                needsTargetHistoryFetch = true
            }
        } else if (currentMsgs.isNotEmpty()) {
            rvMessages?.scrollToPosition(currentMsgs.size - 1)
            initialConversationScrollDone = true
        }

        // Fetch live chat history from TDLib (or surrounding window when jumping to an uncached message)
        if (needsTargetHistoryFetch && targetMessageId != null) {
            telegramManager.jumpToMessage(chat.id, targetMessageId) { found ->
                if (!found && activeChat?.id == chat.id && currentScreen == Screen.CONVERSATION) {
                    telegramManager.loadMessages(chat.id)
                }
            }
        } else {
            telegramManager.loadMessages(chat.id)
        }

        // Lazy load older messages when scrolling up to the top
        rvMessages?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val lastVisible = lm.findLastVisibleItemPosition()
                    val totalCount = lm.itemCount
                    if (totalCount > 0 && lastVisible < totalCount - 2) {
                        btnJumpToBottom?.visibility = View.VISIBLE
                    } else {
                        val hadFocus = btnJumpToBottom?.hasFocus() == true
                        btnJumpToBottom?.visibility = View.GONE
                        if (hadFocus) {
                            restoreFocusAfterConversationControlHidden(preferTopMessage = false)
                        }
                    }

                    if (dy < 0) {
                        val firstVisible = lm.findFirstVisibleItemPosition()
                        if (firstVisible <= 1) {
                            val msgs =
                                visibleTopicMessages(
                                    chat,
                                    telegramManager.messages.value[chat.id] ?: emptyList(),
                                )
                            if (msgs.isNotEmpty()) {
                                telegramManager.loadMessages(chat.id, fromMessageId = msgs.first().id)
                            }
                        }
                    }
                }
            },
        )

        etComposeInput = view.findViewById(R.id.et_message_input)
        inlineBotDrawerController.bind(view, etComposeInput)
        val tvMode = view.findViewById<TextView>(R.id.tv_input_mode)
        btnSendMessage = view.findViewById(R.id.btn_send)

        composeInputEngine =
            KeypadInputEngine(
                editText = etComposeInput!!,
                modeIndicator = tvMode,
                timeoutMs = telegramManager.keypadTimeoutMs,
                onSymbolRequested = { showSymbolsDialog { symbol -> composeInputEngine?.insertSymbol(symbol) } },
            )

        val savedDraft = telegramManager.getChatDraft(chat.id)
        if (savedDraft.isNotBlank()) {
            etComposeInput?.setText(savedDraft)
            etComposeInput?.setSelection(savedDraft.length)
        }

        val doSend = {
            dispatchOutboundMessageWithOptions(chat)
        }

        btnSendMessage?.setOnClickListener { doSend() }

        etComposeInput?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    if (!s.isNullOrEmpty()) {
                        telegramManager.sendTypingAction(chat.id, chat.activeTopicId)
                    } else if (before > 0) {
                        telegramManager.cancelTypingAction(chat.id, chat.activeTopicId)
                    }
                }

                override fun afterTextChanged(s: android.text.Editable?) {
                    inlineBotDrawerController.onComposeTextChanged(s?.toString().orEmpty())
                    draftSyncJob?.cancel()
                    draftSyncJob =
                        lifecycleScope.launch {
                            delay(500L)
                            val text = s?.toString()?.trim().orEmpty()
                            telegramManager.saveChatDraft(chat.id, text)
                        }
                }
            },
        )

        etComposeInput?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                focusedMessageId = null
            }
            if (hasFocus && !voiceRecorder.isRecording() && pendingVoiceRecording == null) {
                updateComposeSoftkeys(chat)
            } else if (!hasFocus) {
                composeInputEngine?.commitCurrentChar()
            }
        }

        bindConversationControlFocusListeners(chat)

        // Default softkeys
        softkeyManager.update(
            left = "Attach",
            center = "Send",
            right = conversationRightSoftkeyLabel(),
            onLeft = { showAttachMenu(chat) },
            onCenter = {
                if (etComposeInput?.hasFocus() == true) {
                    doSend()
                } else {
                    etComposeInput?.requestFocus()
                }
            },
            onRight = { handleConversationRightSoftkey() },
        )

        etComposeInput?.requestFocus()
        updateActiveCallOverlay()
        starsTopUpRecovery.maybePromptRetry(chat)
    }

    // CODE-01 slice 46: slow-mode ticker + resend live in
    // ui/SlowModeResendFlow; these delegating stubs keep the
    // call sites unchanged.
    private fun startSlowModeTicker(chatId: Long) {
        slowModeResendFlow.startSlowModeTicker(chatId)
    }

    private fun handleResendMessage(msg: MessageModel) {
        slowModeResendFlow.handleResendMessage(msg)
    }

    // CODE-01 slice 39: focused-message softkeys + center
    // action live in ui/FocusedMessageSoftkeys; these
    // delegating stubs keep the call sites unchanged.
    private fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    ) {
        focusedMessageSoftkeys.updateSoftkeysForFocusedMessage(chat, msg)
    }

    private fun handleMessageActionClick(msg: MessageModel) {
        focusedMessageSoftkeys.handleMessageActionClick(msg)
    }

    // CODE-01 slice 20: paid-media unlock / Stars recovery lives in
    // ui/PaidMediaDialogs. This delegating stub stays because
    // MainActivityStarsRecoveryTest reaches it by reflection.
    private fun showPaidMediaUnlockConfirmation(msg: MessageModel) {
        paidMediaDialogs.showPaidMediaUnlockConfirmation(msg)
    }

    // CODE-01 slice 40: media message actions (viewer, poll
    // vote, transcribe, download-then-open, document, video
    // note) live in ui/MediaMessageActions; these delegating
    // stubs keep the existing call sites unchanged.
    private fun openMediaViewer(
        msg: MessageModel,
        playlist: List<MessageModel> = emptyList(),
        playlistPosition: Int = 0,
        onStepAdjacent: ((Int) -> Boolean)? = null,
    ): MediaViewerDialog = mediaMessageActions.openMediaViewer(msg, playlist, playlistPosition, onStepAdjacent)

    private fun showPollVoteMenu(msg: MessageModel) {
        mediaMessageActions.showPollVoteMenu(msg)
    }

    private fun handleTranscribeVoiceMessage(msg: MessageModel) {
        mediaMessageActions.handleTranscribeVoiceMessage(msg)
    }

    private fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    ) {
        mediaMessageActions.withDownloadedMedia(msg, onReady)
    }

    private fun openDocument(msg: MessageModel) {
        mediaMessageActions.openDocument(msg)
    }

    // CODE-01 slice 28: voice-note recording (record, review,
    // preview, send/discard, cancel-all) lives in
    // ui/VoiceRecordingFlow; these delegating stubs keep the
    // existing call sites (keypad routing, dictation host, tests)
    // unchanged.
    private fun startVoiceRecordingFlow(chat: ChatModel): Unit = voiceRecordingFlow.startVoiceRecordingFlow(chat)

    internal fun stopVoiceRecordingForReview(chat: ChatModel): Unit = voiceRecordingFlow.stopVoiceRecordingForReview(chat)

    internal fun togglePendingVoicePlayback(chat: ChatModel): Unit = voiceRecordingFlow.togglePendingVoicePlayback(chat)

    internal fun sendPendingVoiceRecording(chat: ChatModel): Unit = voiceRecordingFlow.sendPendingVoiceRecording(chat)

    internal fun discardPendingVoiceRecording(
        chat: ChatModel,
        showDiscardToast: Boolean = true,
    ): Unit = voiceRecordingFlow.discardPendingVoiceRecording(chat, showDiscardToast)

    internal fun cancelActiveVoiceOperations(targetChat: ChatModel? = activeChat): Unit = voiceRecordingFlow.cancelActiveVoiceOperations(targetChat)

    private fun cancelVoiceRecordingUI(chat: ChatModel): Unit = voiceRecordingFlow.cancelVoiceRecordingUI(chat)

    private fun handleVoiceRecordingError(
        chat: ChatModel,
        error: VoiceRecorderError,
    ): Unit = voiceRecordingFlow.handleVoiceRecordingError(chat, error)

    internal fun voiceRecorderErrorMessage(error: VoiceRecorderError): String = voiceRecordingFlow.voiceRecorderErrorMessage(error)

    private fun startVideoNoteFlow(chat: ChatModel) {
        mediaMessageActions.startVideoNoteFlow(chat)
    }

    // CODE-01 slice 21: dictation (record -> transcribe -> insert)
    // lives in ui/DictationFlow; stopRecordingFlow routes into it.

    /** Stop the live recording: transcribe it when dictating, enter review mode otherwise. */
    private fun stopRecordingFlow(chat: ChatModel) {
        if (dictationFlow.isDictating()) {
            dictationFlow.stopAndTranscribe(chat)
        } else {
            stopVoiceRecordingForReview(chat)
        }
    }

    private fun restoreConversationSoftkeys(chat: ChatModel) {
        updateComposeSoftkeys(chat)
        etComposeInput?.requestFocus()
    }

    // CODE-01 slice 41: reply/edit mode + compose dispatch
    // live in ui/ReplyEditComposeFlow; these delegating stubs
    // keep the call sites (and test reflection on the state
    // fields, which stay here) unchanged.
    private fun startReplyToMessage(msg: MessageModel) {
        replyEditComposeFlow.startReplyToMessage(msg)
    }

    private fun isCaptionableMedia(msg: MessageModel?): Boolean = replyEditComposeFlow.isCaptionableMedia(msg)

    @androidx.annotation.VisibleForTesting
    internal fun startEditingMessage(msg: MessageModel) {
        replyEditComposeFlow.startEditingMessage(msg)
    }

    private fun clearReplyOrEditMode() {
        replyEditComposeFlow.clearReplyOrEditMode()
    }

    // CODE-01 slice 38: the pinned-message banner lives in
    // ui/PinnedBannerFlow; this delegating stub stays because
    // MainActivityConversationDpadTest reaches it by reflection.
    private fun updatePinnedMessageBanner(
        chat: ChatModel,
        messagesList: List<MessageModel>,
    ) {
        pinnedBannerFlow.updatePinnedMessageBanner(chat, messagesList)
    }

    // CODE-01 slice 6: the Attach & Actions menu itself lives in
    // ui/AttachMenuDialogs; this delegating stub stays because
    // GifStickerPickerDialogTest reaches showAttachMenu by
    // reflection.
    private fun showAttachMenu(chat: ChatModel) {
        attachMenuDialogs.showAttachMenu(chat)
    }

    @androidx.annotation.VisibleForTesting
    internal fun showFormattingMenu() {
        replyEditComposeFlow.showFormattingMenu()
    }

    private fun dispatchOutboundMessageWithOptions(
        chat: ChatModel,
        disableNotification: Boolean = false,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
    ) {
        replyEditComposeFlow.dispatchOutboundMessageWithOptions(
            chat,
            disableNotification,
            schedulingState,
            disableLinkPreview,
            effectId,
        )
    }

    /**
     * Jump-to-date (parity queue B7): preset rows plus a numeric
     * YYYYMMDD entry, all D-pad driven. The manager resolves the
     * date to a message and merges a history page ending there;
     * the conversation then scrolls to it through the same
     * pending-target path search results use.
     */
    private fun focusConversationMessage(messageId: Long) {
        // If the target is already in the adapter (it was loaded
        // before the jump), the merge emits nothing new, so focus
        // it directly; otherwise the messages collector scrolls
        // to the pending target when the page lands.
        val pos = messageAdapter?.getPositionForMessageId(messageId) ?: -1
        if (pos >= 0) {
            rvMessages?.scrollToPosition(pos)
            focusMessageAt(pos)
        } else {
            pendingTargetMessageId = messageId
            initialConversationScrollDone = true
        }
    }

    private fun showDeleteChatDialog(chat: ChatModel) {
        commitActiveInputEngines()
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)
        DestructiveActionDialog(
            context = this,
            spec = spec,
            onConfirm = { scope ->
                if (currentScreen == Screen.CONVERSATION && activeChat?.id == chat.id) {
                    showChatListScreen()
                }
                pendingUndoController.schedule(
                    PendingUndoAction.DeleteChat(
                        chatId = chat.id,
                        chatTitle = chat.title,
                        chatType = chat.chatType,
                        isSecretChat = chat.isSecretChat,
                        secretChatId = chat.secretChatId,
                        revoke = scope.revoke,
                        deleteForAllMembers = scope.deleteForAllMembers,
                    ),
                )
                refreshVisibleChats()
            },
        ).show()
    }

    private fun refreshVisibleChats() {
        if (currentScreen != Screen.CHAT_LIST) return
        val filtered = filterChatsForCurrentTab(telegramManager.chats.value)
        chatListAdapter?.submitList(filtered)
        val emptyView = findViewById<View>(R.id.layout_empty_state)
        emptyView?.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun refreshVisibleConversationMessages(chatId: Long) {
        if (currentScreen != Screen.CONVERSATION || activeChat?.id != chatId) return
        val chat = activeChat ?: return
        val rawList =
            if (pendingUndoController.isHistoryHidden(chatId)) {
                emptyList()
            } else {
                telegramManager.messages.value[chatId] ?: emptyList()
            }
        val list =
            if (chat.isForum && chat.activeTopicId != 0L) {
                rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
            } else {
                rawList
            }
        messageAdapter?.submitList(list)
    }

    private fun performLogout() {
        pendingUndoController.commitPendingImmediately()
        telegramManager.logOut()
    }

    // MainActivitySessionsTest reaches this by reflection; the menu
    // itself lives in ui/ContactsProfileDialogs (CODE-01 slice 9).
    private fun showActiveSessionsMenu() {
        contactsProfileDialogs.showActiveSessionsMenu()
    }

    // =========================================================================
    // Passcode Lock — dialogs + unlock screen live in
    // ui/PasscodeLockDialogs (CODE-01 slice 3). What stays here is the
    // reflection surface the NavigationInterceptorTest suite reaches
    // (passcodeEntry + attemptPasscodeUnlock) and the three host
    // behaviours the helper calls back into.
    // =========================================================================
    @JvmName("attemptPasscodeUnlock")
    internal fun attemptPasscodeUnlock() {
        passcodeLockDialogs.attemptPasscodeUnlock()
    }

    // Post-unlock continuation, verbatim from the old
    // attemptPasscodeUnlock: a pending proxy prompt, share, Telegram
    // link or navigation action runs first; otherwise the chat list
    // or the login screen.
    private fun handlePasscodeUnlocked() {
        if (pendingProxyItem != null) {
            val proxyItem = pendingProxyItem
            pendingProxyItem = null
            ProxySettingsDialog(
                context = this,
                telegramManager = telegramManager,
                initialProxyItem = proxyItem,
                onProxyChanged = {
                    if (currentScreen == Screen.LOGIN) {
                        updateLoginConnectionState(telegramManager.connectionState.value)
                    }
                },
            ).show()
        }
        shareDeepLinkDialogs.maybeOpenPendingShare()
        shareDeepLinkDialogs.maybeOpenPendingTelegramLink()
        if (pendingTargetChatId != 0L) {
            val targetId = pendingTargetChatId
            pendingTargetChatId = 0L
            pendingNavigationAction = null
            val targetChat =
                telegramManager.chats.value.find { it.id == targetId }
                    ?: ChatModel(
                        id = targetId,
                        title = "Chat #$targetId",
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.DIRECT,
                        avatarLetters = "TG",
                    )
            openConversation(targetChat)
        } else if (pendingOpenMissedCalls) {
            pendingOpenMissedCalls = false
            pendingNavigationAction = null
            showCallsScreen(onlyMissed = true)
        } else {
            val pending = pendingNavigationAction
            pendingNavigationAction = null
            if (pending != null) {
                pending.invoke()
            } else {
                showMainOrLogin()
            }
        }
    }

    // Shared by the biometric unlock success path (via the host) and
    // the post-unlock continuation above: the chat list when signed
    // in, otherwise the login screen for the current auth state.
    private fun showMainOrLogin() {
        if (telegramManager.authState.value is AuthState.Ready) {
            showChatListScreen()
        } else {
            showLoginScreen(telegramManager.authState.value)
        }
    }

    // "Log Out & Reset" from the forgot-passcode dialog: clear pending
    // navigation state, clear the passcode, sign out, and show login.
    private fun handlePasscodeReset() {
        pendingTargetChatId = 0L
        pendingOpenMissedCalls = false
        pendingNavigationAction = null
        PasscodeManager.disablePasscode(this)
        performLogout()
        showLoginScreen(AuthState.WaitPhoneNumber())
    }

    private fun handlePasscodeLockKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        return when {
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                passcodeLockDialogs.focusForgotButton()
                true
            }
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                passcodeLockDialogs.focusPasscodeDots()
                true
            }
            keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                passcodeLockDialogs.focusPasscodeDots()
                val digit = (keyCode - KeyEvent.KEYCODE_0).toString()
                passcodeLockDialogs.onDigitPressed(digit)
                true
            }
            keyCode == KeyEvent.KEYCODE_DEL -> {
                passcodeLockDialogs.focusPasscodeDots()
                passcodeLockDialogs.onBackspacePressed()
                true
            }
            SoftkeyUtils.isCenterKey(keyCode) -> {
                if (passcodeLockDialogs.isForgotButtonFocused()) {
                    passcodeLockDialogs.performForgotClick()
                } else if (passcodeEntry.length == PASSCODE_PIN_LENGTH) {
                    attemptPasscodeUnlock()
                } else {
                    softkeyManager.handleKeyEvent(keyCode, event)
                }
                true
            }
            else -> false
        }
    }

    private fun formatAutoDeleteTimer(sec: Int): String = conversationMenus.formatAutoDeleteTimer(sec)

    private fun showSelfDestructTimerMenu(chat: ChatModel): Unit = conversationMenus.showSelfDestructTimerMenu(chat)

    private fun showSendMediaPicker(
        chat: ChatModel,
        isPhoto: Boolean,
        isSticker: Boolean = false,
    ): Unit = conversationMenus.showSendMediaPicker(chat, isPhoto, isSticker)

    private fun showGifStickerPickerDialog(
        chat: ChatModel,
        initialIsGif: Boolean = true,
    ): Unit = conversationMenus.showGifStickerPickerDialog(chat, initialIsGif)

    internal fun showStickerPickerMenu(chat: ChatModel): Unit = conversationMenus.showStickerPickerMenu(chat)

    internal fun showGifPickerMenu(chat: ChatModel): Unit = conversationMenus.showGifPickerMenu(chat)

    private fun showBotCommandsMenu(chat: ChatModel): Unit = conversationMenus.showBotCommandsMenu(chat)

    private fun showReactionPickerDialog(msg: MessageModel): Unit = conversationMenus.showReactionPickerDialog(msg)

    private fun showCustomEmojiPickerDialog(msg: MessageModel): Unit = conversationMenus.showCustomEmojiPickerDialog(msg)

    private fun initiateCallFlow(chat: ChatModel): Unit = conversationMenus.initiateCallFlow(chat)

    private fun showMessageOptionsMenu(msg: MessageModel) {
        messageOptionsDialogs.showMessageOptionsMenu(msg)
    }

    private fun handleChatAccessibilityAction(
        actionId: Int,
        chat: ChatModel,
    ): Boolean = accessibilityActions.handleChatAccessibilityAction(actionId, chat)

    private fun handleMessageAccessibilityAction(
        actionId: Int,
        msg: MessageModel,
    ): Boolean = accessibilityActions.handleMessageAccessibilityAction(actionId, msg)

    private fun showQuickRepliesMenu(chat: ChatModel) {
        commitActiveInputEngines()
        val quicks =
            listOf(
                "OK! 👍",
                "On my way! 🚗",
                "Call you in a few minutes.",
                "Sounds good!",
                "Can't talk right now, will reply later.",
                "Sent from my Android Flip Phone 📱",
            )
        val options =
            quicks.mapIndexed { index, text ->
                MenuOption(index + 1, text) {
                    telegramManager.sendMessage(chat.id, text)
                }
            }
        OptionsMenuDialog(this, "Quick Replies", options).show()
    }

    private fun showSymbolsDialog(onSelected: (String) -> Unit) {
        commitActiveInputEngines()
        SymbolsDialog(this, onSelected).show()
    }

    // =========================================================================
    // SCREEN 3: LOGIN
    // =========================================================================
    private fun showLoginScreen(state: AuthState) {
        navigateTo(Screen.LOGIN) {
            renderLoginScreen(state)
        }
    }

    private fun renderLoginScreen(state: AuthState) {
        commitActiveInputEngines()
        currentScreen = Screen.LOGIN
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_login, mainContainer, true)

        val livLoginInput = view.findViewById<LabeledInputView>(R.id.liv_login_input)
        val btnCountry = view.findViewById<Button>(R.id.btn_login_country)
        val layoutRegistrationContainer = view.findViewById<View>(R.id.layout_registration_container)
        val livRegisterFirstName = view.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val livRegisterLastName = view.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        val tvStatus = view.findViewById<TextView>(R.id.tv_login_status)
        val tvMode = livLoginInput?.modeView
        etLoginInput = livLoginInput?.editText
        etRegisterFirstName = livRegisterFirstName?.editText
        etRegisterLastName = livRegisterLastName?.editText
        val btnSubmit = view.findViewById<Button>(R.id.btn_login_submit)
        val btnResendCode = view.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = view.findViewById<Button>(R.id.btn_edit_phone)

        if (state !is AuthState.WaitRegistration) {
            pendingRegisterFirstName = ""
            pendingRegisterLastName = ""
        }

        val layoutQrContainer = view.findViewById<View>(R.id.layout_qr_container)
        val ivQrCode = view.findViewById<ImageView>(R.id.iv_login_qr)
        val btnPhoneLogin = view.findViewById<Button>(R.id.btn_phone_login)
        val btnQrLogin = view.findViewById<Button>(R.id.btn_qr_login)

        val btnRetry = view.findViewById<Button>(R.id.btn_retry_connection)
        val btnForgotPassword = view.findViewById<Button>(R.id.btn_forgot_password)
        val btnResetAccount = view.findViewById<Button>(R.id.btn_reset_account)
        val btnUseSim = view.findViewById<Button>(R.id.btn_use_sim_number)
        val btnLoginProxy = view.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = view.findViewById<Button>(R.id.btn_config_credentials)

        btnLoginProxy?.setOnClickListener {
            ProxySettingsDialog(this, telegramManager) {
                updateLoginConnectionState(telegramManager.connectionState.value)
            }.show()
        }

        btnQrLogin?.setOnClickListener {
            telegramManager.requestQrCodeLogin()
        }
        btnPhoneLogin?.setOnClickListener {
            telegramManager.showPhoneNumberLogin()
        }

        loginInputEngine =
            KeypadInputEngine(
                editText = etLoginInput!!,
                modeIndicator = tvMode,
                timeoutMs = telegramManager.keypadTimeoutMs,
            ) {
                showSymbolsDialog { symbol -> loginInputEngine?.insertSymbol(symbol) }
            }

        registerFirstNameEngine =
            etRegisterFirstName?.let { firstField ->
                firstField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = firstField,
                    modeIndicator = livRegisterFirstName?.modeView,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ) {
                    showSymbolsDialog { symbol -> registerFirstNameEngine?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            }
        registerLastNameEngine =
            etRegisterLastName?.let { lastField ->
                lastField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = lastField,
                    modeIndicator = livRegisterLastName?.modeView,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ) {
                    showSymbolsDialog { symbol -> registerLastNameEngine?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            }
        layoutRegistrationContainer?.visibility = View.GONE

        btnRetry?.setOnClickListener {
            telegramManager.retryConnection()
        }
        btnCountry?.visibility = View.GONE
        btnResendCode?.visibility = View.GONE
        btnEditPhone?.visibility = View.GONE
        btnForgotPassword?.visibility = View.GONE
        btnResetAccount?.visibility = View.GONE
        loginInputEngine?.isPhonePlusEnabled = false

        qrGenerationJob?.cancel()
        resendCountdownJob?.cancel()

        when (state) {
            is AuthState.WaitPhoneNumber -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Phone Number (with +country code):"
                    liv.modeView.visibility = View.VISIBLE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.VISIBLE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_PHONE
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = true
                loginInputEngine?.isSymbolPickerEnabled = true
                loginInputEngine?.isPhonePlusEnabled = true
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnSubmit.text = "Send Code"
                setupLoginCountryPicker(btnCountry, btnUseSim, btnSubmit, tvStatus, state)
            }
            is AuthState.WaitOtherDeviceConfirmation -> {
                livLoginInput?.visibility = View.GONE
                layoutQrContainer?.visibility = View.VISIBLE
                btnSubmit.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                btnQrLogin?.visibility = View.GONE

                qrGenerationJob =
                    lifecycleScope.launch {
                        val qrBitmap = com.teleflip.app.ui.QrCodeGenerator.generateQrCodeBitmapAsync(state.link)
                        if (qrBitmap != null) {
                            ivQrCode?.setImageBitmap(qrBitmap)
                        }
                    }

                if (state.errorMessage != null) {
                    val errorMessage = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    tvStatus.text = "Scan QR code with Telegram on your main phone"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitCode -> {
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                renderWaitCodeState(state, livLoginInput, tvStatus, btnSubmit, btnResendCode, btnEditPhone)
            }
            is AuthState.WaitPassword -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "2-Step Verification Password:"
                    liv.modeView.visibility = View.VISIBLE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = true
                loginInputEngine?.isSymbolPickerEnabled = true
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.LOWER)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.VISIBLE
                btnResetAccount?.visibility = View.VISIBLE

                btnForgotPassword?.setOnClickListener {
                    telegramManager.requestPasswordRecovery()
                }
                btnResetAccount?.setOnClickListener {
                    showAccountResetConfirmationDialog()
                }
                etLoginInput?.hint = "Cloud Password (letters, numbers, symbols)"
                btnSubmit.text = "Submit Password"
                if (state.errorMessage != null) {
                    val errorMessage = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    val statusText =
                        buildString {
                            if (state.hint.isNotBlank()) append("Hint: ${state.hint}") else append("Enter 2-Step Verification Password")
                            if (state.hasRecoveryEmailAddress && state.recoveryEmailAddressPattern.isNotBlank()) {
                                append(" • Email: ${state.recoveryEmailAddressPattern}")
                            }
                        }
                    tvStatus.text = statusText
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitPasswordRecoveryCode -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Email Recovery Code (numbers only):"
                    liv.modeView.visibility = View.GONE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_NUMBER
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = false
                loginInputEngine?.isSymbolPickerEnabled = false
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.GONE
                btnResetAccount?.visibility = View.GONE

                etLoginInput?.hint = "123456"
                etLoginInput?.setText("")
                btnSubmit.text = "Submit Recovery Code"

                if (state.errorMessage != null) {
                    tvStatus.text = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                } else {
                    tvStatus.text =
                        if (state.recoveryEmailPattern.isNotBlank()) {
                            "Code sent to ${state.recoveryEmailPattern}"
                        } else {
                            "Enter code sent to recovery email"
                        }
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitRegistration -> {
                configureRegistrationLoginViews(view, state)
            }
            is AuthState.Error -> {
                livLoginInput?.visibility = View.VISIBLE
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                val errorMessage = "⚠️ Error: ${state.message}"
                tvStatus.text = errorMessage
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                tvStatus.announceForAccessibility(errorMessage)
                com.teleflip.app.report.AdbReporter.reportError("Auth", state.message)
            }
            else -> {}
        }

        val progressLogin = view.findViewById<View>(R.id.progress_login)
        val doSubmit: () -> Unit = doSubmit@{
            loginInputEngine?.commitCurrentChar()
            registerFirstNameEngine?.commitCurrentChar()
            registerLastNameEngine?.commitCurrentChar()
            if (telegramManager.authState.value is AuthState.WaitRegistration) {
                handleRegistrationSubmit(
                    livRegisterFirstName = livRegisterFirstName,
                    livRegisterLastName = livRegisterLastName,
                    tvStatus = tvStatus,
                    btnSubmit = btnSubmit,
                    progressLogin = progressLogin,
                )
            } else if (telegramManager.isAuthQueryInProgress) {
                com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submit ignored: authorization query already in flight")
            } else {
                val text = etLoginInput?.text?.toString()?.trim() ?: ""
                if (text.isNotEmpty()) {
                    val currentAuth = telegramManager.authState.value
                    var normalizedPhone: String? = null
                    if (currentAuth is AuthState.WaitPhoneNumber) {
                        val knownCodes = loginCountryCatalog.map { it.callingCode }.toSet()
                        when (
                            val result =
                                com.teleflip.app.input.PhoneNumberNormalizer.normalize(
                                    rawInput = text,
                                    defaultCallingCode = selectedLoginCountry?.callingCode,
                                    knownCallingCodes = knownCodes,
                                )
                        ) {
                            is com.teleflip.app.input.PhoneNormalizationResult.Valid -> {
                                normalizedPhone = result.e164
                            }
                            is com.teleflip.app.input.PhoneNormalizationResult.Invalid -> {
                                val errMsg = "⚠️ ${result.reason}"
                                tvStatus.text = errMsg
                                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                                tvStatus.announceForAccessibility(result.reason)
                                showToast(result.reason, true)
                                etLoginInput?.requestFocus()
                                return@doSubmit
                            }
                        }
                    }
                    btnSubmit.isEnabled = false
                    btnSubmit.text = "Sending..."
                    tvStatus.text = "Contacting Telegram servers..."
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.focus_highlight_gold))
                    progressLogin?.visibility = View.VISIBLE
                    val authStateName =
                        when (currentAuth) {
                            is AuthState.WaitPhoneNumber -> "phone"
                            is AuthState.WaitCode -> "code"
                            is AuthState.WaitPassword -> "password"
                            is AuthState.WaitPasswordRecoveryCode -> "recovery-code"
                            else -> "other"
                        }
                    com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submitting credentials/code for $authStateName")
                    when (currentAuth) {
                        is AuthState.WaitPhoneNumber ->
                            telegramManager.sendPhoneNumber(
                                normalizedPhone ?: text,
                                selectedLoginCountry?.callingCode,
                            )
                        is AuthState.WaitCode -> telegramManager.checkCode(text)
                        is AuthState.WaitPassword -> telegramManager.checkPassword(text)
                        is AuthState.WaitPasswordRecoveryCode -> telegramManager.recoverPassword(text)
                        else -> {
                            btnSubmit.isEnabled = true
                            progressLogin?.visibility = View.GONE
                        }
                    }
                } else {
                    val hint =
                        when (telegramManager.authState.value) {
                            is AuthState.WaitCode -> "Please enter verification code"
                            is AuthState.WaitPassword -> "Please enter password"
                            is AuthState.WaitPasswordRecoveryCode -> "Please enter recovery code"
                            else -> "Please enter a phone number"
                        }
                    showToast(hint, true)
                }
            }
        }

        btnSubmit.setOnClickListener { doSubmit() }
        btnConfig.setOnClickListener { showSettingsScreen() }

        // Paste for the login fields: keypad phones have no long-press, so a
        // copied phone number / verification code / password could not be
        // entered at all. The button only appears when the input is visible
        // and the clipboard holds text.
        val btnPaste = view.findViewById<Button>(R.id.btn_paste_login)
        val clipboardText =
            (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                .orEmpty()
        val inputVisible = livLoginInput?.visibility == View.VISIBLE
        btnPaste?.visibility = if (inputVisible && clipboardText.isNotBlank()) View.VISIBLE else View.GONE
        btnPaste?.setOnClickListener {
            val (digitsOnly, allowLeadingPlus) =
                when (val currentAuth = telegramManager.authState.value) {
                    is AuthState.WaitCode -> (!currentAuth.isAlphanumeric) to false
                    is AuthState.WaitPasswordRecoveryCode -> true to false
                    is AuthState.WaitPhoneNumber -> true to true
                    else -> false to false
                }
            val pasted = LoginPasteSanitizer.sanitize(clipboardText, digitsOnly, allowLeadingPlus)
            if (pasted.isEmpty()) {
                showToast("Clipboard has nothing to paste here", true)
            } else {
                etLoginInput?.requestFocus()
                loginInputEngine?.insertText(pasted)
                showToast("Pasted")
            }
        }

        updateLoginConnectionState(telegramManager.connectionState.value)
        updateLoginProgressState(telegramManager.isAuthQueryInProgress)

        val isPasswordScreen = state is AuthState.WaitPassword
        val isRegistrationScreen = state is AuthState.WaitRegistration
        val onLeftSoftkey: () -> Unit = {
            if (isPasswordScreen) {
                showSymbolsDialog { symbol -> loginInputEngine?.insertSymbol(symbol) }
            } else if (isRegistrationScreen) {
                val activeEngine =
                    if (etRegisterLastName?.hasFocus() == true) {
                        registerLastNameEngine
                    } else {
                        registerFirstNameEngine
                    }
                showSymbolsDialog { symbol -> activeEngine?.insertSymbol(symbol) }
            } else {
                showSettingsScreen()
            }
        }
        val updateLoginSoftkeysForView: (View?) -> Unit = { focusedView ->
            val (centerLabel, centerAction) = loginCenterSoftkeyForView(focusedView, state, doSubmit)
            softkeyManager.update(
                left = if (isPasswordScreen || isRegistrationScreen) "Symbols" else "Settings",
                center = centerLabel,
                right = if (state is AuthState.WaitCode) "Back" else "Exit",
                onLeft = onLeftSoftkey,
                onCenter = centerAction,
                onRight = {
                    if (state is AuthState.WaitCode) {
                        if (!telegramManager.isAuthQueryInProgress) {
                            telegramManager.showPhoneNumberLogin()
                        }
                    } else {
                        finish()
                    }
                },
            )
        }

        collectLoginFocusControls().forEach { control ->
            val existingListener = control.onFocusChangeListener
            control.setOnFocusChangeListener { v, hasFocus ->
                existingListener?.onFocusChange(v, hasFocus)
                if (hasFocus) {
                    updateLoginSoftkeysForView(v)
                }
            }
        }

        val initialFocus: View? =
            when {
                state is AuthState.WaitRegistration -> etRegisterFirstName
                livLoginInput?.visibility == View.VISIBLE -> etLoginInput
                state is AuthState.WaitOtherDeviceConfirmation -> btnPhoneLogin
                else -> collectLoginFocusControls().firstOrNull { isLoginControlVisible(it) }
            }
        updateLoginSoftkeysForView(initialFocus)
        initialFocus?.requestFocus()
    }

    private fun renderWaitCodeState(
        state: AuthState.WaitCode,
        livLoginInput: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
        btnResendCode: Button?,
        btnEditPhone: Button?,
    ) {
        waitCodeFlow.renderWaitCodeState(
            state,
            livLoginInput,
            tvStatus,
            btnSubmit,
            btnResendCode,
            btnEditPhone,
        )
    }

    private fun updateResendButtonState(
        btnResendCode: Button,
        state: AuthState.WaitCode,
        nextMethod: String,
    ) {
        waitCodeFlow.updateResendButtonState(btnResendCode, state, nextMethod)
    }

    private fun configureRegistrationLoginViews(
        view: View,
        state: AuthState.WaitRegistration,
    ) {
        registrationFlow.configureRegistrationLoginViews(view, state)
    }

    private fun handleRegistrationSubmit(
        livRegisterFirstName: LabeledInputView?,
        livRegisterLastName: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        registrationFlow.handleRegistrationSubmit(
            livRegisterFirstName,
            livRegisterLastName,
            tvStatus,
            btnSubmit,
            progressLogin,
        )
    }

    private fun updateLoginConnectionState(status: String) {
        loginStatusFlow.updateLoginConnectionState(status)
    }

    private fun loginStatusOwnedByAuthState(): Boolean = loginStatusFlow.loginStatusOwnedByAuthState()

    private fun updateLoginProgressState(inProgress: Boolean) {
        loginStatusFlow.updateLoginProgressState(inProgress)
    }

    private fun setupLoginCountryPicker(
        btnCountry: Button?,
        btnUseSim: Button?,
        btnSubmit: Button,
        tvStatus: TextView,
        state: AuthState.WaitPhoneNumber,
    ) {
        loginCountryPhoneFlow.setupLoginCountryPicker(btnCountry, btnUseSim, btnSubmit, tvStatus, state)
    }

    private fun getSimCountryIso(): String? = devicePhoneHelpers.getSimCountryIso()

    private fun getPhoneFormatDefaultCountry(): String? = devicePhoneHelpers.getPhoneFormatDefaultCountry()

    private fun isLoginControlVisible(view: View): Boolean = loginFocusSoftkeys.isLoginControlVisible(view)

    private fun collectLoginFocusControls(): List<View> = loginFocusSoftkeys.collectLoginFocusControls()

    private fun loginCenterSoftkeyForView(
        focusedView: View?,
        state: AuthState,
        doSubmit: () -> Unit,
    ): Pair<String, () -> Unit> = loginFocusSoftkeys.loginCenterSoftkeyForView(focusedView, state, doSubmit)

    private fun updateLoginFocusChain() {
        loginFocusSoftkeys.updateLoginFocusChain()
    }

    private fun showAccountResetConfirmationDialog() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Reset Account?")
            .setMessage(
                "Warning: Resetting your account will permanently delete your session and cloud messages for this account. This action cannot be undone. Are you sure you want to reset your account?",
            )
            .setPositiveButton("Reset Account") { dialog, _ ->
                dialog.dismiss()
                telegramManager.resetAccount()
            }
            .setNegativeButton("Cancel") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun getDevicePhoneNumber(): String? = devicePhoneHelpers.getDevicePhoneNumber()

    // =========================================================================
    // SCREEN 4: SETTINGS & CONFIGURATION
    // =========================================================================
    private fun openBrowser(
        url: String? = null,
        miniApp: Boolean = false,
    ) {
        val intent = Intent(this, BrowserActivity::class.java)
        if (!url.isNullOrBlank()) intent.putExtra(BrowserActivity.EXTRA_URL, url)
        if (miniApp) intent.putExtra(BrowserActivity.EXTRA_MINI_APP, true)
        startActivity(intent)
    }

    /**
     * Image browser (phase108 spec §2a/§2b): the dialog lists SD-card
     * pictures; opening one builds a synthetic [MessageModel] so the
     * media viewer can show it — `.gif` maps to ANIMATION so it routes
     * through the animated path, the rest are PHOTO. `mediaFileId = 0`
     * is the guard: the viewer's `!= 0` checks never fire a download
     * request for a gallery file, and Save copies the file to the
     * phone's Pictures folder. The whole sorted list rides along as
     * the viewer's playlist, so `7`/`9` step through it (step 4).
     */
    private fun showImageBrowser() {
        ImageBrowserDialog(
            context = this,
            onOpenImage = { _, entries, position ->
                val playlist = entries.map { galleryMessage(it) }
                openMediaViewer(playlist[position], playlist, position)
            },
        ).show()
    }

    /** Synthetic viewer model for one gallery file (phase108 spec §2b). */
    private fun galleryMessage(entry: ImageBrowserHelper.ImageEntry): MessageModel =
        MessageModel(
            id = -1L,
            chatId = 0L,
            senderName = "",
            text = entry.name,
            time = "",
            isOutbound = false,
            mediaType = ImageBrowserHelper.mediaTypeForFile(entry.name),
            mediaFilePath = entry.path,
            mediaFileId = 0,
        )

    private fun showMcpTestDialog() {
        val config = McpStorage.getConfig(this)
        McpTestDialog(this, lifecycleScope, config) {
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs).show()
        }.show()
    }

    private fun showSettingsScreen() {
        navigateTo(Screen.SETTINGS) {
            renderSettingsScreen()
        }
    }

    private fun renderSettingsScreen() {
        commitActiveInputEngines()
        currentScreen = Screen.SETTINGS
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_settings, mainContainer, true)

        val layoutProfileCard = view.findViewById<View>(R.id.layout_settings_profile_card)
        val livId = view.findViewById<LabeledInputView>(R.id.liv_api_id)
        val livHash = view.findViewById<LabeledInputView>(R.id.liv_api_hash)
        val etId = livId?.editText
        val etHash = livHash?.editText
        val spTimeout = view.findViewById<Spinner>(R.id.sp_keypad_timeout)
        val btnBgPush = view.findViewById<Button>(R.id.btn_toggle_bg_notifications)
        val btnSyncContacts = view.findViewById<Button>(R.id.btn_sync_contacts)
        val btnEditProfile = view.findViewById<Button>(R.id.btn_edit_profile)
        val btnProfilePhoto = view.findViewById<Button>(R.id.btn_profile_photo)
        val btnChangePhone = view.findViewById<Button>(R.id.btn_change_phone)
        val btnAccounts = view.findViewById<Button>(R.id.btn_accounts)
        val btnChatFolders = view.findViewById<Button>(R.id.btn_chat_folders)
        val btnStarSubscriptions = view.findViewById<Button>(R.id.btn_star_subscriptions)
        val btnTelegramPrivacy = view.findViewById<Button>(R.id.btn_telegram_privacy)
        val btnTwoStep = view.findViewById<Button>(R.id.btn_two_step)
        btnStarSubscriptions?.setOnClickListener { featureMenus.starSubscriptions.openSubscriptions() }
        btnTelegramPrivacy?.setOnClickListener { featureMenus.privacy() }
        btnTwoStep?.setOnClickListener { featureMenus.twoStep() }
        val btnActiveSessions = view.findViewById<Button>(R.id.btn_active_sessions)
        val btnBlockedUsers = view.findViewById<Button>(R.id.btn_blocked_users)
        val btnPasscodeLock = view.findViewById<Button>(R.id.btn_passcode_lock)
        val btnProxySettings = view.findViewById<Button>(R.id.btn_proxy_settings)
        val btnMcpSettings = view.findViewById<Button>(R.id.btn_mcp_settings)
        val btnVoiceModel = view.findViewById<Button>(R.id.btn_voice_model)
        val btnStorageLocation = view.findViewById<Button>(R.id.btn_storage_location)
        val btnTheme = view.findViewById<Button>(R.id.btn_theme)
        val btnFontSize = view.findViewById<Button>(R.id.btn_font_size)
        val btnKeypad = view.findViewById<Button>(R.id.btn_keypad)
        val btnAutoDownload = view.findViewById<Button>(R.id.btn_auto_download)
        val btnDownloads = view.findViewById<Button>(R.id.btn_downloads)
        val btnKeepMedia = view.findViewById<Button>(R.id.btn_keep_media)
        val btnChatCacheSize = view.findViewById<Button>(R.id.btn_chat_cache_size)
        val btnSaveToGallery = view.findViewById<Button>(R.id.btn_save_to_gallery)
        val btnClearCache = view.findViewById<Button>(R.id.btn_clear_cache)
        val btnBackupSession = view.findViewById<Button>(R.id.btn_backup_session)
        val btnRestoreSession = view.findViewById<Button>(R.id.btn_restore_session)
        val btnCheckUpdates = view.findViewById<Button>(R.id.btn_check_updates)
        val btnAskQuestion = view.findViewById<Button>(R.id.btn_ask_question)
        val btnTelegramFaq = view.findViewById<Button>(R.id.btn_telegram_faq)
        val btnSendBugReports = view.findViewById<Button>(R.id.btn_send_bug_reports)
        val btnSave = view.findViewById<Button>(R.id.btn_save_config)
        val btnLogout = view.findViewById<Button>(R.id.btn_logout)
        val btnBack = view.findViewById<Button>(R.id.btn_back_to_chats)

        val tvUser = view.findViewById<TextView>(R.id.tv_settings_user)
        val tvStatus = view.findViewById<TextView>(R.id.tv_settings_status)

        telegramManager.loadCurrentUser()
        lifecycleScope.launch {
            telegramManager.currentUser.collectLatest { profile ->
                if (profile != null) {
                    val name = "${profile.firstName} ${profile.lastName}".trim().ifBlank { "User #${profile.userId}" }
                    val phone = if (profile.phoneNumber.isNotBlank()) " (${profile.phoneNumber})" else ""
                    tvUser?.text = "Account: $name$phone"
                    val handle = if (profile.username.isNotBlank()) "@${profile.username} • " else ""
                    tvStatus?.text = "${handle}Bio: ${profile.bio.ifBlank { "None" }}"
                    btnProfilePhoto?.text =
                        ProfilePhotoPolicy.settingsLabel(profile.profilePhotoId)
                    btnChangePhone?.text =
                        ChangePhonePolicy.settingsLabel(profile.phoneNumber)
                }
            }
        }

        fun updateStorageLabels() {
            val currentStorage = com.teleflip.app.storage.StorageManager.getSelectedStorageType(this)
            val storageLabel =
                if (currentStorage == com.teleflip.app.storage.StorageLocationType.SD_CARD) {
                    "MicroSD Card"
                } else {
                    "Internal Storage"
                }
            btnStorageLocation?.text = "💾 Storage: $storageLabel"

            val autoMode = com.teleflip.app.storage.StorageManager.getAutoDownloadMode(this)
            btnAutoDownload?.text = "📥 Auto-Download: ${autoMode.label}"

            val keepMedia = com.teleflip.app.storage.StorageManager.getKeepMediaDuration(this)
            btnKeepMedia?.text = "⏳ Keep Media: ${keepMedia.label}"

            btnChatCacheSize?.text = "💬 Chat Cache Size: ${ChatCacheSizeOptions.labelFor(telegramManager.getChatCacheMaxBytes())}"

            val saveEnabled = com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(this)
            btnSaveToGallery?.text = "📁 Save to Downloads: ${if (saveEnabled) "ON" else "OFF"}"
        }
        updateStorageLabels()

        layoutProfileCard?.setOnClickListener { contactsProfileDialogs.showEditProfileMenu() }
        btnEditProfile?.setOnClickListener { contactsProfileDialogs.showEditProfileMenu() }
        btnProfilePhoto?.setOnClickListener { contactsProfileDialogs.showProfilePhotoMenu() }
        btnChangePhone?.setOnClickListener { contactsProfileDialogs.showChangePhoneFlow() }

        // Accounts (parity B12 slice 2): label names the active
        // slot and the count against the 3-account cap; selecting
        // opens the D-pad account list (switch / add account).
        btnAccounts?.text =
            com.teleflip.app.model.AccountListLabels.settingsLabel(
                activeSlot = com.teleflip.app.storage.AccountSlots.activeSlot(this),
                occupied = com.teleflip.app.storage.AccountSlots.occupiedSlots(this),
                savedLabel =
                    com.teleflip.app.storage.AccountSlots.label(
                        this,
                        com.teleflip.app.storage.AccountSlots.activeSlot(this),
                    ),
            )
        btnAccounts?.setOnClickListener { accountSwitchDialogs.showAccountsDialog() }

        fun updateChatFoldersLabel() {
            val count = telegramManager.chatFolders.value.size
            btnChatFolders?.text = if (count > 0) "📁 Chat Folders ($count)" else "📁 Chat Folders"
        }
        updateChatFoldersLabel()
        btnChatFolders?.setOnClickListener {
            showChatFoldersManagerDialog {
                updateChatFoldersLabel()
            }
        }
        btnActiveSessions?.setOnClickListener { showActiveSessionsMenu() }
        btnBlockedUsers?.setOnClickListener { chatMuteBlockedUsersDialogs.showBlockedUsersDialog() }

        fun updatePasscodeLabel() {
            val isEnabled = PasscodeManager.isEnabled(this)
            val timeoutLabel = PasscodeManager.getAutoLockLabel(this)
            btnPasscodeLock?.text = if (isEnabled) "🔒 App Passcode: ON ($timeoutLabel)" else "🔒 App Passcode Lock: OFF"
        }
        updatePasscodeLabel()
        btnPasscodeLock?.setOnClickListener {
            passcodeLockDialogs.showPasscodeSettingsDialog {
                updatePasscodeLabel()
            }
        }

        fun updateProxyLabel() {
            val enabledProxy = telegramManager.getEnabledProxy()
            btnProxySettings?.text =
                if (enabledProxy != null) {
                    "🌐 Proxy: [${enabledProxy.type.name}] ${enabledProxy.server}:${enabledProxy.port}"
                } else {
                    "🌐 Proxy Settings: Disabled"
                }
        }
        updateProxyLabel()
        btnProxySettings?.setOnClickListener {
            com.teleflip.app.ui.ProxySettingsDialog(this, telegramManager, telegramManager.keypadTimeoutMs) {
                updateProxyLabel()
            }.show()
        }

        fun updateMcpLabel() {
            val config = McpStorage.getConfig(this)
            val normalized = McpConfig.normalizeServerUrl(config.serverUrl)
            btnMcpSettings?.text =
                when {
                    normalized == null -> "🎤 Speech Server: Not set up"
                    !config.enabled -> "🎤 Speech Server: Disabled"
                    else -> "🎤 Speech Server: ${URI(normalized).host ?: normalized}"
                }
        }
        updateMcpLabel()
        btnMcpSettings?.setOnClickListener {
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs) {
                updateMcpLabel()
            }.show()
        }

        // On-device voice model (parity B10 slice 2): label carries
        // the download state; selecting downloads/cancels/manages it.
        btnVoiceModel?.text = voiceModelSettings.settingsLabel()
        btnVoiceModel?.setOnClickListener {
            voiceModelSettings.onSettingsClick { label -> btnVoiceModel.text = label }
        }

        btnStorageLocation?.setOnClickListener { storageSettingsDialogs.showStorageLocationDialog { updateStorageLabels() } }

        // Theme picker (1.1.0 scope, Joe-reported 1.0.7 bug (f)):
        // cycle button like the other Settings controls — D-pad +
        // soft-key only, no radio list. Stores the next palette and
        // recreates so setTheme() picks it up; onCreate re-opens
        // Settings (EXTRA_REOPEN_SETTINGS) so Joe stays put.
        fun updateThemeLabel() {
            btnTheme?.text = "🎨 Theme: ${ThemePalettes.labelFor(ThemeApplier.currentPaletteId(this))}"
        }
        updateThemeLabel()
        btnTheme?.setOnClickListener {
            val next = ThemePalettes.next(ThemeApplier.currentPaletteId(this))
            ThemeApplier.storePalette(this, next.id)
            intent.putExtra(EXTRA_REOPEN_SETTINGS, true)
            recreate()
        }

        // Font size (parity B6): cycle button like Theme — stores
        // the next size and recreates so attachBaseContext re-wraps
        // at the new scale; Settings re-opens after the recreate.
        fun updateFontSizeLabel() {
            btnFontSize?.text =
                "🔤 Font Size: ${FontSizePolicy.labelFor(FontSizeApplier.currentOptionId(this))}"
        }
        updateFontSizeLabel()
        btnFontSize?.setOnClickListener {
            val next = FontSizePolicy.next(FontSizeApplier.currentOptionId(this))
            FontSizeApplier.storeOption(this, next.id)
            intent.putExtra(EXTRA_REOPEN_SETTINGS, true)
            recreate()
        }

        // Keypad reference (standards gap A11Y-02): the README keypad
        // map, reachable from the phone — read-only dialog, D-pad
        // scrolls the text, RSK/Back closes.
        btnKeypad?.setOnClickListener { KeypadReferenceDialog(this).show() }

        btnAutoDownload?.setOnClickListener { storageSettingsDialogs.showAutoDownloadDialog { updateStorageLabels() } }
        // Download manager (parity B8): label carries the live count
        // at render time; the list itself re-reads progress on open.
        btnDownloads?.text =
            DownloadManagerPolicy.settingsLabel(
                telegramManager.downloadProgress.value.values.count { it.isActive },
            )
        btnDownloads?.setOnClickListener { downloadManagerDialogs.showDownloadManager() }
        btnKeepMedia?.setOnClickListener { storageSettingsDialogs.showKeepMediaDialog { updateStorageLabels() } }
        btnChatCacheSize?.setOnClickListener { storageSettingsDialogs.showChatCacheSizeDialog { updateStorageLabels() } }
        btnSaveToGallery?.setOnClickListener {
            val newState = !com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(this)
            com.teleflip.app.storage.StorageManager.setSaveToDownloadsEnabled(this, newState)
            updateStorageLabels()
            if (newState) {
                storageSettingsDialogs.requestPublicDownloadsPermission()
                showToast("Automatic save to downloads enabled")
            } else {
                showToast("Automatic save to downloads disabled")
            }
        }
        btnClearCache?.setOnClickListener {
            telegramManager.clearMediaCache { _, freed ->
                val mb = freed / BYTES_PER_MB
                showToast("Cleared media cache ($mb MB freed)")
            }
        }

        // Session backup / restore (parity A1): copies the signed-in
        // session to the public TeleFlipBackup folder (SD card when
        // selected) so an erase/reinstall can restore it; the confirm
        // dialogs carry the sensitivity warning.
        btnBackupSession?.setOnClickListener { sessionBackupDialogs.showBackupConfirm() }
        btnRestoreSession?.setOnClickListener { sessionBackupDialogs.showRestoreConfirm() }

        // 1.0.7 self-update: manual check from Settings. The label shows
        // the installed version so Joe can see what he is running.
        btnCheckUpdates?.text = "🔄 Check for Updates (v${BuildConfig.VERSION_NAME})"
        btnCheckUpdates?.setOnClickListener { selfUpdateReportFlow.runManualUpdateCheck() }

        btnAskQuestion?.setOnClickListener { showAskQuestionDialog() }
        btnTelegramFaq?.setOnClickListener { com.teleflip.app.ui.TelegramFaqDialog(this).show() }

        // Bug reports (queue item 6): manual send from Settings — the
        // manual mail-composer fallback. Reports now flush
        // automatically (launch / after capture / on reconnect); this
        // entry stays for when Joe wants to send one by mail instead.
        // The label carries the queued count so Joe can see what is
        // waiting without opening anything.
        fun updateBugReportsLabel() {
            val count = AdbReporter.pendingReportCount()
            btnSendBugReports?.text =
                if (count > 0) {
                    "📧 Send Bug Reports ($count queued)"
                } else {
                    "📧 Send Bug Reports"
                }
        }
        updateBugReportsLabel()
        btnSendBugReports?.setOnClickListener {
            if (AdbReporter.pendingReportCount() <= 0) {
                showToast("No bug reports queued.")
            } else {
                selfUpdateReportFlow.sendOldestQueuedReport { updateBugReportsLabel() }
            }
        }

        fun updateBgPushLabel(enabled: Boolean) {
            btnBgPush?.text =
                if (enabled) {
                    "🔔 Closed-Flip Background Push: ON"
                } else {
                    "🔕 Closed-Flip Background Push: OFF"
                }
        }
        updateBgPushLabel(telegramManager.backgroundPushEnabled)
        btnBgPush?.setOnClickListener {
            val newState = !telegramManager.backgroundPushEnabled
            telegramManager.backgroundPushEnabled = newState
            updateBgPushLabel(newState)
            TeleFlipNotificationService.startOrStop(this, newState)
            showToast(if (newState) "Closed-flip background notifications enabled" else "Background notifications disabled")
        }

        fun updateSyncContactsLabel(enabled: Boolean) {
            btnSyncContacts?.text = if (enabled) "👥 Sync Contacts: ON" else "👥 Sync Contacts: OFF"
        }
        updateSyncContactsLabel(telegramManager.syncContactsEnabled)
        btnSyncContacts?.setOnClickListener {
            val newState = !telegramManager.syncContactsEnabled
            telegramManager.syncContactsEnabled = newState
            updateSyncContactsLabel(newState)
            if (newState) {
                val hasPerm =
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_CONTACTS,
                    ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    // Joe toggled sync on himself: always import, even
                    // if the phonebook fingerprint is unchanged.
                    telegramManager.syncContacts(force = true)
                    showToast("Contact sync enabled")
                } else {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        REQ_PHONE_PERM,
                    )
                }
            } else {
                showToast("Contact sync disabled")
            }
        }

        val tvSettingsInputMode = view.findViewById<TextView>(R.id.tv_settings_input_mode)
        settingsInputEngines.clear()
        listOfNotNull(etId, etHash).forEach { field ->
            val modeIndicator = tvSettingsInputMode ?: if (field === etId) livId?.modeView else livHash?.modeView
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = modeIndicator,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                    onSymbolRequested = {
                        com.teleflip.app.ui.SymbolsDialog(this) { sym ->
                            settingsInputEngines[field.id]?.insertSymbol(sym)
                        }.show()
                    },
                )
            if (field === etId) {
                engine.setMode(InputMode.NUMERIC)
            } else if (field === etHash) {
                engine.setMode(InputMode.LOWER)
            }
            settingsInputEngines[field.id] = engine
        }

        etId?.setText(telegramManager.apiId.toString())
        etHash?.setText(telegramManager.apiHash)

        val timeoutValues = listOf(300L, 500L, 900L)
        val timeoutLabels = listOf("300 ms (Fast)", "500 ms (Normal)", "900 ms (Slow)")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, timeoutLabels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spTimeout.adapter = adapter

        val currentTimeout = telegramManager.keypadTimeoutMs
        val initialIndex =
            when (currentTimeout) {
                300L -> 0
                900L -> 2
                else -> 1
            }
        spTimeout.setSelection(initialIndex)

        val doSave = {
            commitActiveInputEngines()
            val selIndex = spTimeout.selectedItemPosition
            if (selIndex in timeoutValues.indices) {
                telegramManager.keypadTimeoutMs = timeoutValues[selIndex]
                settingsInputEngines.values.forEach { it.timeoutMs = timeoutValues[selIndex] }
            }
            val idStr = etId?.text?.toString()?.trim().orEmpty()
            val hashStr = etHash?.text?.toString()?.trim().orEmpty()
            if (idStr.isNotEmpty() && hashStr.isNotEmpty()) {
                telegramManager.apiId = idStr.toIntOrNull() ?: telegramManager.apiId
                telegramManager.apiHash = hashStr
                showToast("Saved! Reconnecting...")
                telegramManager.retryConnection()
                showChatListScreen()
            } else {
                showToast("Saved!")
            }
        }

        val onBack: () -> Unit = {
            if (telegramManager.authState.value is AuthState.Ready) {
                showChatListScreen()
            } else {
                showLoginScreen(telegramManager.authState.value)
            }
        }

        btnSave.setOnClickListener { doSave() }
        btnLogout.setOnClickListener {
            performLogout()
            showLoginScreen(AuthState.WaitPhoneNumber())
        }
        btnBack.setOnClickListener { onBack() }

        fun updateSettingsSoftkeysForView(focusedView: View?) {
            val isCredentialInput = focusedView == null || focusedView == etId || focusedView == etHash
            val centerLabel =
                if (isCredentialInput) {
                    "Save"
                } else {
                    SETTINGS_CENTER_LABELS[focusedView?.id] ?: "Select"
                }
            val onCenterAction: () -> Unit =
                if (isCredentialInput) {
                    { doSave() }
                } else {
                    { focusedView?.performClick() }
                }
            softkeyManager.update(
                left = "Save",
                center = centerLabel,
                right = "Back",
                onLeft = { doSave() },
                onCenter = onCenterAction,
                onRight = onBack,
            )
            updateActiveCallOverlay()
        }

        val focusableControls =
            listOfNotNull(
                layoutProfileCard,
                etId,
                etHash,
                spTimeout,
                btnBgPush,
                btnSyncContacts,
                btnEditProfile,
                btnProfilePhoto,
                btnChangePhone,
                btnAccounts,
                btnChatFolders,
                btnStarSubscriptions,
                btnTelegramPrivacy,
                btnTwoStep,
                btnActiveSessions,
                btnBlockedUsers,
                btnPasscodeLock,
                btnProxySettings,
                btnMcpSettings,
                btnVoiceModel,
                btnStorageLocation,
                btnTheme,
                btnFontSize,
                btnKeypad,
                btnAutoDownload,
                btnDownloads,
                btnKeepMedia,
                btnChatCacheSize,
                btnSaveToGallery,
                btnClearCache,
                btnBackupSession,
                btnRestoreSession,
                btnCheckUpdates,
                btnAskQuestion,
                btnTelegramFaq,
                btnSendBugReports,
                btnSave,
                btnLogout,
                btnBack,
            )

        settingsFocusControls = focusableControls
        settingsSoftkeyUpdater = ::updateSettingsSoftkeysForView

        updateActiveCallOverlay()
        rebuildProfileFocusChain(focusableControls)

        focusableControls.forEach { control ->
            val previousListener = control.onFocusChangeListener
            control.setOnFocusChangeListener { v, hasFocus ->
                previousListener?.onFocusChange(v, hasFocus)
                if (hasFocus) {
                    updateSettingsSoftkeysForView(v)
                }
            }
        }

        updateSettingsSoftkeysForView(etId ?: btnEditProfile)

        if (livId?.requestFocus() != true) {
            btnEditProfile?.requestFocus() ?: view.requestFocus()
        }
        updateActiveCallOverlay()
    }

    // CODE-01 slice 42: ask-question dialog lives in
    // ui/AskQuestionDialog; this delegating stub keeps the call site.
    private fun showAskQuestionDialog() = askQuestionDialog.showAskQuestionDialog()

    // CODE-01 slice 23: in-call screen core lives in
    // ui/InCallScreen; these delegating stubs stay because
    // InCallFocusAndNavigationTest reaches them by reflection.
    private fun showInCallScreen(call: ActiveCall) = inCallScreen.showInCallScreen(call)

    private fun updateInCallUI(call: ActiveCall) = inCallScreen.updateInCallUI(call)

    private var settingsSoftkeyUpdater: ((View?) -> Unit)? = null
    private var settingsFocusControls: List<View> = emptyList()
    private var profileSoftkeyUpdater: ((View?) -> Unit)? = null
    private var profileFocusControls: List<View> = emptyList()

    private fun setupActiveCallOverlay(): Unit = overlaySoftkeySync.setupActiveCallOverlay()

    private fun isHostScreenForOverlay(): Boolean = overlaySoftkeySync.isHostScreenForOverlay()

    private fun isCallOverlayEligible(call: ActiveCall?): Boolean = overlaySoftkeySync.isCallOverlayEligible(call)

    private fun isActiveCallOverlayVisible(): Boolean = overlaySoftkeySync.isActiveCallOverlayVisible()

    private fun isActiveCallOverlayFocused(): Boolean = overlaySoftkeySync.isActiveCallOverlayFocused()

    private fun focusActiveCallOverlayIfVisible(): Boolean = overlaySoftkeySync.focusActiveCallOverlayIfVisible()

    private fun applyActiveCallOverlaySoftkeys(call: ActiveCall): Unit = overlaySoftkeySync.applyActiveCallOverlaySoftkeys(call)

    private fun applyChatListSoftkeys(): Unit = overlaySoftkeySync.applyChatListSoftkeys()

    private fun syncConversationSoftkeys(chat: ChatModel): Unit = overlaySoftkeySync.syncConversationSoftkeys(chat)

    private fun syncCurrentScreenSoftkeys(): Unit = overlaySoftkeySync.syncCurrentScreenSoftkeys()

    private fun focusCurrentScreenTopTarget(): Unit = overlaySoftkeySync.focusCurrentScreenTopTarget()

    private fun focusConversationTopTarget(): Unit = overlaySoftkeySync.focusConversationTopTarget()

    private fun updateActiveCallOverlay(): Unit = overlaySoftkeySync.updateActiveCallOverlay()

    private fun restoreCurrentScreenSoftkeys(): Unit = overlaySoftkeySync.restoreCurrentScreenSoftkeys()

    // =========================================================================
    // SCREEN 5: PROFILE & CHAT INFO (FLIP PHONE OPTIMIZED)
    // =========================================================================
    private fun showProfileScreen(chat: ChatModel) {
        navigateTo(Screen.PROFILE) {
            renderProfileScreen(chat)
        }
    }

    private fun rebuildProfileFocusChain(allViews: List<View>) {
        val visibleViews = allViews.filter { it.visibility == View.VISIBLE }
        val overlayVisible = isActiveCallOverlayVisible()
        for (i in visibleViews.indices) {
            val curr = visibleViews[i]
            val prev = visibleViews.getOrNull(i - 1)
            val next = visibleViews.getOrNull(i + 1)
            curr.nextFocusUpId =
                when {
                    prev != null -> prev.id
                    overlayVisible -> R.id.layout_active_call_overlay
                    else -> curr.id
                }
            curr.nextFocusDownId = next?.id ?: curr.id
        }
    }

    private data class ProfileSoftkeyAction(
        val left: String,
        val center: String,
        val onLeft: () -> Unit,
        val onCenter: () -> Unit = onLeft,
    )

    private fun renderProfileScreen(chat: ChatModel) {
        commitActiveInputEngines()
        currentScreen = Screen.PROFILE
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_profile, mainContainer, true)

        val ivAvatar = view.findViewById<ImageView>(R.id.iv_profile_avatar)
        val tvAvatar = view.findViewById<TextView>(R.id.tv_profile_avatar)
        val tvTitle = view.findViewById<TextView>(R.id.tv_profile_title)
        val tvStatus = view.findViewById<TextView>(R.id.tv_profile_status)
        val tvPremium = view.findViewById<TextView>(R.id.tv_profile_premium)

        val rowPhone = view.findViewById<View>(R.id.layout_profile_phone_row)
        val tvPhone = view.findViewById<TextView>(R.id.tv_profile_phone)
        val rowUsername = view.findViewById<View>(R.id.layout_profile_username_row)
        val tvUsername = view.findViewById<TextView>(R.id.tv_profile_username)
        val rowBio = view.findViewById<View>(R.id.layout_profile_bio_row)
        val tvBio = view.findViewById<TextView>(R.id.tv_profile_bio)
        val tvBioLabel = view.findViewById<TextView>(R.id.tv_profile_bio_label)

        val btnTgCall = view.findViewById<Button>(R.id.btn_profile_tg_call)
        val btnCellCall = view.findViewById<Button>(R.id.btn_profile_cell_call)
        val btnSecretChat = view.findViewById<Button>(R.id.btn_profile_secret_chat)
        val btnSelfDestruct = view.findViewById<Button>(R.id.btn_profile_self_destruct)
        val btnMembers = view.findViewById<Button>(R.id.btn_profile_members)
        val btnForumTopics = view.findViewById<Button>(R.id.btn_profile_forum_topics)
        val btnSendMsg = view.findViewById<Button>(R.id.btn_profile_send_msg)
        val btnToggleMute = view.findViewById<Button>(R.id.btn_profile_toggle_mute)
        val btnBlock = view.findViewById<Button>(R.id.btn_profile_block_user)
        val btnMediaPhotosVideos = view.findViewById<Button>(R.id.btn_profile_media_photos_videos)
        val btnMediaFiles = view.findViewById<Button>(R.id.btn_profile_media_files)
        val btnMediaLinks = view.findViewById<Button>(R.id.btn_profile_media_links)
        val btnMediaMusic = view.findViewById<Button>(R.id.btn_profile_media_music)
        val btnMediaVoice = view.findViewById<Button>(R.id.btn_profile_media_voice)
        val btnSearch = view.findViewById<Button>(R.id.btn_profile_search)
        val btnExportHistory = view.findViewById<Button>(R.id.btn_profile_export_history)

        val sharedMediaButtons =
            listOf(
                btnMediaPhotosVideos to SearchFilterPolicy.AttachmentFilter.MEDIA,
                btnMediaFiles to SearchFilterPolicy.AttachmentFilter.FILES,
                btnMediaLinks to SearchFilterPolicy.AttachmentFilter.LINKS,
                btnMediaMusic to SearchFilterPolicy.AttachmentFilter.MUSIC,
                btnMediaVoice to SearchFilterPolicy.AttachmentFilter.VOICE,
            )
        sharedMediaButtons.forEach { (button, filter) ->
            button?.setOnClickListener { chatHistoryDialogs.showSearchInChatDialog(chat, filter) }
        }

        var currentProfile: ChatProfile? = null

        val dialAction =
            View.OnClickListener {
                val phone = tvPhone.text.toString().trim()
                if (phone.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    } catch (e: Exception) {
                        showToast("Could not open dialer: ${e.message}", true)
                    }
                }
            }
        rowPhone?.setOnClickListener(dialAction)
        btnCellCall?.setOnClickListener(dialAction)

        rowUsername?.setOnClickListener {
            val uname = tvUsername.text.toString().trim()
            if (uname.isNotEmpty()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                showToast("Copied $uname to clipboard")
            }
        }

        rowBio?.setOnClickListener {
            val bio = tvBio.text.toString().trim()
            if (bio.isNotEmpty()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                showToast("Copied bio to clipboard")
            }
        }

        val focusableControls =
            listOfNotNull(
                rowPhone,
                rowUsername,
                rowBio,
                btnTgCall,
                btnCellCall,
                btnSecretChat,
                btnSelfDestruct,
                btnMembers,
                btnForumTopics,
                btnSendMsg,
                btnToggleMute,
                btnBlock,
                btnMediaPhotosVideos,
                btnMediaFiles,
                btnMediaLinks,
                btnMediaMusic,
                btnMediaVoice,
                btnSearch,
                btnExportHistory,
            )

        profileFocusControls = focusableControls

        fun updateProfileFocusChaining() {
            rebuildProfileFocusChain(focusableControls)
        }

        val onBack: () -> Unit = {
            if (activeChat != null && activeChat?.id == chat.id) {
                openConversation(chat)
            } else {
                showChatListScreen()
            }
        }

        fun updateProfileSoftkeysForView(focusedView: View?) {
            val copyUsername = {
                val uname = tvUsername.text.toString().trim()
                if (uname.isNotEmpty()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                    showToast("Copied $uname to clipboard")
                }
            }
            val copyBio = {
                val bio = tvBio.text.toString().trim()
                if (bio.isNotEmpty()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                    showToast("Copied bio to clipboard")
                }
            }

            val config =
                when (focusedView?.id) {
                    R.id.layout_profile_phone_row -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(rowPhone) })
                    R.id.btn_profile_cell_call -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(btnCellCall) })
                    R.id.layout_profile_username_row -> ProfileSoftkeyAction("Copy", "Copy", copyUsername)
                    R.id.layout_profile_bio_row -> ProfileSoftkeyAction("Copy", "Copy", copyBio)
                    R.id.btn_profile_tg_call -> {
                        val callAction: () -> Unit = {
                            val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                            inCallScreen.initiateAudioCall(userId)
                        }
                        ProfileSoftkeyAction("Call", "Call", callAction)
                    }
                    R.id.btn_profile_secret_chat -> ProfileSoftkeyAction("Start", "Start", { btnSecretChat.performClick() })
                    R.id.btn_profile_self_destruct -> ProfileSoftkeyAction("Timer", "Timer", { btnSelfDestruct.performClick() })
                    R.id.btn_profile_members -> ProfileSoftkeyAction("Members", "Members", { btnMembers.performClick() })
                    R.id.btn_profile_forum_topics -> ProfileSoftkeyAction("Topics", "Topics", { btnForumTopics.performClick() })
                    R.id.btn_profile_send_msg -> ProfileSoftkeyAction("Open", "Open", { btnSendMsg.performClick() })
                    R.id.btn_profile_toggle_mute -> {
                        val isMuted = currentProfile?.isMuted ?: chat.isMuted
                        val label = if (isMuted) "Unmute" else "Mute"
                        ProfileSoftkeyAction(label, label, { btnToggleMute.performClick() })
                    }
                    R.id.btn_profile_block_user -> ProfileSoftkeyAction("Block", "Block", { btnBlock.performClick() })
                    R.id.btn_profile_media_photos_videos,
                    R.id.btn_profile_media_files,
                    R.id.btn_profile_media_links,
                    R.id.btn_profile_media_music,
                    R.id.btn_profile_media_voice,
                    -> ProfileSoftkeyAction("Open", "Open", { focusedView.performClick() })
                    R.id.btn_profile_search -> ProfileSoftkeyAction("Search", "Search", { btnSearch.performClick() })
                    R.id.btn_profile_export_history -> ProfileSoftkeyAction("Export", "Export", { btnExportHistory.performClick() })
                    else -> {
                        val defaultLabel = if (chat.chatType == ChatType.DIRECT) "Call" else "Select"
                        val defaultLeftAction: () -> Unit = {
                            if (chat.chatType == ChatType.DIRECT) {
                                val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                                inCallScreen.initiateAudioCall(userId)
                            } else {
                                currentFocus?.performClick()
                            }
                        }
                        ProfileSoftkeyAction(defaultLabel, "Select", defaultLeftAction, { currentFocus?.performClick() })
                    }
                }

            softkeyManager.update(
                left = config.left,
                center = config.center,
                right = "Back",
                onLeft = config.onLeft,
                onCenter = config.onCenter,
                onRight = onBack,
            )
            updateActiveCallOverlay()
        }

        btnExportHistory?.setOnClickListener {
            chatListOptionsDialogs.showChatExportFormatDialog(chat.id, chat.title)
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnSecretChat?.visibility = if (chat.isSecretChat) View.GONE else View.VISIBLE
            btnMembers?.visibility = View.GONE
            btnForumTopics?.visibility = View.GONE
            btnBlock?.visibility = View.VISIBLE
        } else {
            btnSecretChat?.visibility = View.GONE
            btnMembers?.visibility = View.VISIBLE
            btnForumTopics?.visibility = View.VISIBLE
            btnBlock?.visibility = View.GONE
            btnTgCall?.visibility = View.GONE
            btnCellCall?.visibility = View.GONE
            tvBioLabel.text = "Group / Channel Info"
        }

        btnTgCall?.setOnClickListener {
            val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
            inCallScreen.initiateAudioCall(userId)
        }

        btnSendMsg?.setOnClickListener {
            openConversation(chat)
        }

        btnSearch?.setOnClickListener {
            chatHistoryDialogs.showSearchInChatDialog(chat)
        }

        btnToggleMute?.setOnClickListener {
            chatMuteBlockedUsersDialogs.showChatMuteDialog(chat.id, chat.isMuted, chat.title) { newMuted ->
                val updatedProfile = currentProfile?.copy(isMuted = newMuted)
                currentProfile = updatedProfile
                btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                updateProfileSoftkeysForView(btnToggleMute)
            }
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnBlock?.setOnClickListener {
                val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                chatMuteBlockedUsersDialogs.confirmBlockUser(targetUserId, chat.title)
            }
        }
        btnSelfDestruct?.visibility = View.VISIBLE
        val ttlLabel = formatAutoDeleteTimer(chat.selfDestructTimerSec)
        btnSelfDestruct?.text = "⏱️ Auto-Delete Timer: $ttlLabel"

        btnSecretChat?.setOnClickListener {
            val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
            telegramManager.startSecretChat(chat.title, targetUserId) { secretChat, err ->
                if (secretChat != null) {
                    showToast("🔒 Secret Chat started with ${secretChat.title}")
                    openConversation(secretChat)
                } else {
                    showToast(err ?: "Unable to start Secret Chat", isError = true)
                }
            }
        }
        btnSelfDestruct?.setOnClickListener {
            showSelfDestructTimerMenu(chat)
        }
        btnMembers?.setOnClickListener {
            groupAdminDialogs.showGroupMembersMenu(chat)
        }
        btnForumTopics?.setOnClickListener {
            forumTopicDialogs.showForumTopicsMenu(chat)
        }

        tvTitle.text = chat.title
        tvPremium.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        ivAvatar.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvAvatar)

        focusableControls.forEach { control ->
            control.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    updateProfileSoftkeysForView(v)
                }
            }
        }

        profileSoftkeyUpdater = ::updateProfileSoftkeysForView

        updateActiveCallOverlay()
        updateProfileFocusChaining()

        val initialFocus =
            if (btnSendMsg?.visibility == View.VISIBLE) {
                btnSendMsg
            } else {
                focusableControls.firstOrNull { it.visibility == View.VISIBLE }
            }
        initialFocus?.let {
            updateProfileSoftkeysForView(it)
            it.post {
                it.requestFocus()
            }
        }

        telegramManager.loadChatProfile(chat.id) { profile ->
            currentProfile = profile
            tvTitle.text = profile.title
            tvStatus.text = profile.statusText
            tvPremium.visibility = if (profile.isPremium) View.VISIBLE else View.GONE

            if (profile.phoneNumber.isNotBlank()) {
                rowPhone.visibility = View.VISIBLE
                btnCellCall.visibility = View.VISIBLE
                tvPhone.text = profile.phoneNumber
            } else {
                rowPhone.visibility = View.GONE
                btnCellCall.visibility = View.GONE
            }

            if (profile.username.isNotBlank()) {
                rowUsername.visibility = View.VISIBLE
                tvUsername.text = profile.username
            } else {
                rowUsername.visibility = View.GONE
            }

            if (profile.bio.isNotBlank()) {
                rowBio.visibility = View.VISIBLE
                tvBio.text = profile.bio
            } else {
                rowBio.visibility = View.GONE
            }

            btnToggleMute.text = if (profile.isMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
            btnToggleMute.setOnClickListener {
                chatMuteBlockedUsersDialogs.showChatMuteDialog(profile.chatId, profile.isMuted, profile.title) { newMuted ->
                    val updatedProfile = currentProfile?.copy(isMuted = newMuted) ?: profile
                    currentProfile = updatedProfile
                    btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                    updateProfileSoftkeysForView(btnToggleMute)
                }
            }

            if (chat.chatType == ChatType.DIRECT) {
                btnBlock?.visibility = View.VISIBLE
                btnBlock?.setOnClickListener {
                    val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                    chatMuteBlockedUsersDialogs.confirmBlockUser(targetUserId, chat.title)
                }
            } else {
                btnBlock?.visibility = View.GONE
            }

            btnTgCall.setOnClickListener {
                val userId = telegramManager.getDirectChatUserId(profile.chatId) ?: profile.chatId
                inCallScreen.initiateAudioCall(userId)
            }

            btnSendMsg.setOnClickListener {
                openConversation(chat)
            }

            btnSearch.setOnClickListener {
                chatHistoryDialogs.showSearchInChatDialog(chat)
            }

            updateProfileFocusChaining()

            val focused = currentFocus
            if (focused != null && focused.visibility == View.VISIBLE && focusableControls.contains(focused)) {
                updateProfileSoftkeysForView(focused)
            } else if (currentFocus == null || currentFocus?.visibility != View.VISIBLE) {
                val fallbackFocus =
                    if (btnSendMsg?.visibility == View.VISIBLE) {
                        btnSendMsg
                    } else {
                        focusableControls.firstOrNull { it.visibility == View.VISIBLE }
                    }
                fallbackFocus?.let {
                    updateProfileSoftkeysForView(it)
                    it.requestFocus()
                }
            }
        }
    }

    // =========================================================================
    // HARDWARE KEYPAD & D-PAD EVENT ROUTING
    // =========================================================================
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_UP) return true
        if (keyCode == KeyEvent.KEYCODE_CALL && event.repeatCount > 0) return true
        if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK && telegramManager.hasOngoingCall) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val call = telegramManager.activeCall.value
                if (call != null && !call.isOutgoing && call.state == CallState.PENDING) {
                    inCallScreen.acceptAudioCall(call.callId)
                } else {
                    telegramManager.endCurrentCall()
                }
            }
            return true
        }

        // Top Left hardware softkey always triggers softkey action
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            if (softkeyManager.handleKeyEvent(keyCode, event)) return true
        }

        // Top Right hardware softkey handling (isolated from KEYCODE_BACK)
        if (SoftkeyUtils.isSoftRightKey(keyCode)) {
            if (softkeyManager.handleKeyEvent(keyCode, event)) return true
        }

        // Passcode Unlock Screen Key Routing
        if (currentScreen == Screen.PASSCODE_LOCK &&
            event.action == KeyEvent.ACTION_DOWN &&
            handlePasscodeLockKeyDown(keyCode, event)
        ) {
            return true
        }

        // Dedicated Call button: Start call in direct chat or accept if incoming call
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_DOWN) {
            val call = telegramManager.activeCall.value
            if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
                if (!call.isOutgoing && call.state == CallState.PENDING) {
                    inCallScreen.acceptAudioCall(call.callId)
                    return true
                } else if (currentScreen != Screen.IN_CALL) {
                    inCallScreen.returnToCall()
                    return true
                }
                return true
            }
            if (currentScreen == Screen.PROFILE) {
                activeChat?.let { chat ->
                    if (chat.chatType == ChatType.DIRECT) {
                        val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                        inCallScreen.initiateAudioCall(userId)
                        return true
                    }
                }
            } else if (currentScreen == Screen.CONVERSATION) {
                activeChat?.let { chat ->
                    if (voiceRecorder.isRecording()) {
                        stopRecordingFlow(chat)
                    } else if (pendingVoiceRecording != null) {
                        sendPendingVoiceRecording(chat)
                    } else if (chat.chatType == ChatType.DIRECT) {
                        initiateCallFlow(chat)
                    } else {
                        startVoiceRecordingFlow(chat)
                    }
                }
                return true
            } else if (currentScreen == Screen.CHAT_LIST) {
                showCallsScreen(onlyMissed = false)
                return true
            } else if (currentScreen == Screen.CALLS) {
                callsScreen.redialFocusedCall()
                return true
            } else if (currentScreen == Screen.LOGIN && softkeyManager.handleKeyEvent(keyCode, event)) {
                return true
            }
        }

        // Dedicated End Call button
        if (keyCode == KeyEvent.KEYCODE_ENDCALL && event.action == KeyEvent.ACTION_DOWN) {
            if (telegramManager.hasOngoingCall) {
                telegramManager.endCurrentCall()
                return true
            }
        }

        // D-Pad Center / Enter Key
        if (SoftkeyUtils.isCenterKey(keyCode) && event.action == KeyEvent.ACTION_DOWN) {
            // A held Center key repeats DOWN events, and each repeat would
            // re-run the softkey action — for a play/pause toggle that means
            // one long press looks like two taps (play, then stop). Only the
            // first DOWN of a press acts; repeats are swallowed. Same guard
            // the Call key already has at the top of this function.
            if (event.repeatCount > 0) return true
            if (voiceRecorder.isRecording()) {
                activeChat?.let { stopRecordingFlow(it) }
                return true
            }
            if (pendingVoiceRecording != null) {
                activeChat?.let { togglePendingVoicePlayback(it) }
                return true
            }
            val focused = currentFocus ?: window.decorView.findFocus()
            if (focused != null && isCenterClickableView(focused)) {
                focused.performClick()
                return true
            }
            if (softkeyManager.handleKeyEvent(keyCode, event)) {
                return true
            }
        }

        if (handleCallOverlayDpad(keyCode, event)) {
            return true
        }

        if (currentScreen == Screen.CALLS && event.action == KeyEvent.ACTION_DOWN && callsScreen.handleKeyDown(keyCode)) {
            return true
        }

        // In Conversation: D-Pad navigation across banners, message list, and compose controls
        if (currentScreen == Screen.CONVERSATION && event.action == KeyEvent.ACTION_DOWN && handleConversationDpadKey(keyCode)) {
            return true
        }

        // In Conversation: Route voice seek (4/6) and compose keypad keys unless voice capture/review is active
        if (currentScreen == Screen.CONVERSATION && handleConversationKeypadEvent(keyCode, event)) {
            return true
        }

        // In Login: Route keypad keys to login input engine
        if (currentScreen == Screen.LOGIN) {
            val isInputKey =
                (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                    keyCode == KeyEvent.KEYCODE_STAR ||
                    keyCode == KeyEvent.KEYCODE_POUND ||
                    keyCode == KeyEvent.KEYCODE_DEL ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (isInputKey && etRegisterFirstName?.isShown == true) {
                val handled =
                    if (etRegisterLastName?.hasFocus() == true) {
                        registerLastNameEngine?.handleKeyEvent(keyCode, event) == true
                    } else {
                        if (etRegisterFirstName?.hasFocus() != true) {
                            etRegisterFirstName?.requestFocus()
                        }
                        registerFirstNameEngine?.handleKeyEvent(keyCode, event) == true
                    }
                if (handled) {
                    return true
                }
            } else if (isInputKey && etLoginInput?.isShown == true) {
                if (etLoginInput?.hasFocus() != true) {
                    etLoginInput?.requestFocus()
                }
                if (loginInputEngine?.handleKeyEvent(keyCode, event) == true) {
                    return true
                }
            }
        }

        // In Settings: Route keypad keys to settings input engine matching focused field
        if (currentScreen == Screen.SETTINGS) {
            val focusedView =
                currentFocus
                    ?: settingsInputEngines.keys
                        .mapNotNull { findViewById<View>(it) }
                        .firstOrNull { it.hasFocus() }
            val focusedId = focusedView?.id
            if (focusedId != null) {
                val engine = settingsInputEngines[focusedId]
                if (engine != null && engine.handleKeyEvent(keyCode, event)) {
                    return true
                }
            }
        }

        // In Chat List: Keypad 0 opens Settings, numbers 1-9 directly open chat 1-9!
        if (currentScreen == Screen.CHAT_LIST && event.action == KeyEvent.ACTION_DOWN) {
            if (keyCode == KeyEvent.KEYCODE_0) {
                showSettingsScreen()
                return true
            }
            if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
                val index = keyCode - KeyEvent.KEYCODE_1
                val target = chatListAdapter?.getItemAt(index)
                if (target != null) {
                    openConversation(target)
                    return true
                }
            }

            if (isTabViewFocused()) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    cycleTabs(-1)
                    focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    cycleTabs(1)
                    focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val itemCount = chatListAdapter?.itemCount ?: 0
                    if (itemCount > 0) {
                        focusChatAt(0)
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && focusActiveCallOverlayIfVisible()) {
                    return true
                }
            } else {
                // Left/Right D-pad keys cycle filter tabs when list is focused
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    cycleTabs(-1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    cycleTabs(1)
                    return true
                }
                val vh = currentFocus?.let { rvChats?.findContainingViewHolder(it) }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val total = chatListAdapter?.itemCount ?: 0
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos in 0 until (total - 1)) {
                            if (pos + 1 >= total - 4 && total >= 10) {
                                loadMoreChatsForActiveTab()
                            }
                            focusChatAt(pos + 1)
                            return true
                        } else if (pos >= total - 1) {
                            loadMoreChatsForActiveTab()
                            vh.itemView.requestFocus()
                            return true
                        }
                    } else if (total > 0) {
                        focusChatAt(0)
                        return true
                    }
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos > 0) {
                            focusChatAt(pos - 1)
                            return true
                        } else if (pos == 0) {
                            focusSelectedTabView()
                            return true
                        }
                    } else if (focusActiveCallOverlayIfVisible()) {
                        return true
                    }
                }
            }
        }

        if (handleTopControlUpToCallOverlay(keyCode, event)) {
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    private fun isVoiceCaptureOrReviewActive(): Boolean = voiceRecorder.isRecording() || pendingVoiceRecording != null || dictationFlow.isDictating()

    private fun isConversationKeypadKey(keyCode: Int): Boolean =
        (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND

    private fun handleConversationKeypadEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val isKeypadKey = isConversationKeypadKey(keyCode)
        if (isVoiceCaptureOrReviewActive()) {
            return isKeypadKey
        }

        // In Conversation: `4`/`6` seek the focused voice/audio row ±5s
        // while it is playing or paused (phase110 step 1). Runs before the
        // compose engine below, which owns the digits as T9 input while
        // typing; when no seek runs, the keys fall through unchanged.
        val isVoiceSeekKey = keyCode == KeyEvent.KEYCODE_4 || keyCode == KeyEvent.KEYCODE_6
        if (event.action == KeyEvent.ACTION_DOWN && isVoiceSeekKey) {
            val delta = if (keyCode == KeyEvent.KEYCODE_4) -5000 else 5000
            if (voicePlaybackFlow.seekFocusedVoiceMessage(delta)) return true
        }

        val isFocusedComposeEditKey =
            etComposeInput?.hasFocus() == true &&
                (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
        if (!isKeypadKey && !isFocusedComposeEditKey) return false
        if (etComposeInput?.isShown != true) return false

        if (etComposeInput?.hasFocus() != true) {
            etComposeInput?.requestFocus()
        }
        return composeInputEngine?.handleKeyEvent(keyCode, event) == true
    }

    private fun isReplyOrEditModeActive(): Boolean = activeReplyMessage != null || activeEditMessage != null

    private fun conversationRightSoftkeyLabel(): String =
        when {
            inlineBotDrawerController.isVisible() -> "Close"
            isReplyOrEditModeActive() -> "Cancel"
            else -> "Back"
        }

    private fun handleConversationRightSoftkey() {
        onBackPressedDispatcher.onBackPressed()
    }

    private fun updateComposeSoftkeys(chat: ChatModel) {
        if (voiceRecorder.isRecording()) return
        softkeyManager.update(
            left = "Attach",
            center = "Send",
            right = conversationRightSoftkeyLabel(),
            onLeft = { showAttachMenu(chat) },
            onCenter = { dispatchOutboundMessageWithOptions(chat) },
            onRight = { handleConversationRightSoftkey() },
        )
    }

    private fun updateSoftkeysForInlineControl(
        msg: MessageModel,
        controlId: Int,
    ) {
        if (voiceRecorder.isRecording()) return
        val (centerLabel, onCenter) =
            when (controlId) {
                R.id.tv_reply_quote ->
                    "Jump" to {
                        jumpToQuotedMessage(msg.replyToMessageId)
                        Unit
                    }
                R.id.btn_transcribe ->
                    "Transcribe" to {
                        handleTranscribeVoiceMessage(msg)
                    }
                R.id.tv_reactions ->
                    "React" to {
                        showReactionPickerDialog(msg)
                    }
                else -> return
            }
        softkeyManager.update(
            left = "Options",
            center = centerLabel,
            right = conversationRightSoftkeyLabel(),
            onLeft = { showMessageOptionsMenu(msg) },
            onCenter = onCenter,
            onRight = { handleConversationRightSoftkey() },
        )
    }

    private fun isCenterClickableView(view: View): Boolean =
        when {
            view is Button || view is Spinner -> true
            isConversationBannerView(view) -> true
            isMessageInlineControlView(view) -> true
            else -> chatListTabFilter.isTabView(view)
        }

    private fun isConversationBannerView(view: View): Boolean = view.id == R.id.layout_pinned_banner || view.id == R.id.layout_reply_edit_bar

    private fun isMessageInlineControlView(view: View): Boolean =
        when (view.id) {
            R.id.tv_reply_quote,
            R.id.btn_transcribe,
            R.id.tv_reactions,
            -> true
            else -> false
        }

    private fun isConversationControlFocused(view: View? = currentFocus): Boolean =
        when (view?.id) {
            R.id.layout_pinned_banner,
            R.id.btn_jump_to_bottom,
            R.id.layout_reply_edit_bar,
            R.id.btn_cancel_reply_edit,
            R.id.btn_send,
            -> true
            else -> inlineBotDrawerController.isViewInsideDrawer(view)
        }

    private fun bindConversationControlFocusListeners(chat: ChatModel) {
        layoutPinnedBanner?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !voiceRecorder.isRecording()) {
                focusedMessageId = null
                softkeyManager.update(
                    left = "",
                    center = "Jump",
                    right = conversationRightSoftkeyLabel(),
                    onCenter = {
                        layoutPinnedBanner?.performClick()
                        Unit
                    },
                    onRight = { handleConversationRightSoftkey() },
                )
            }
        }
        btnJumpToBottom?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !voiceRecorder.isRecording()) {
                focusedMessageId = null
                softkeyManager.update(
                    left = "",
                    center = "Bottom",
                    right = conversationRightSoftkeyLabel(),
                    onCenter = {
                        btnJumpToBottom?.performClick()
                        Unit
                    },
                    onRight = { handleConversationRightSoftkey() },
                )
            }
        }
        layoutReplyEditBar?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !voiceRecorder.isRecording()) {
                focusedMessageId = null
                softkeyManager.update(
                    left = "",
                    center = "Jump",
                    right = conversationRightSoftkeyLabel(),
                    onCenter = {
                        layoutReplyEditBar?.performClick()
                        Unit
                    },
                    onRight = { handleConversationRightSoftkey() },
                )
            }
        }
        btnCancelReplyEdit?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !voiceRecorder.isRecording()) {
                focusedMessageId = null
                softkeyManager.update(
                    left = "",
                    center = "Cancel",
                    right = conversationRightSoftkeyLabel(),
                    onCenter = {
                        btnCancelReplyEdit?.performClick()
                        Unit
                    },
                    onRight = { handleConversationRightSoftkey() },
                )
            }
        }
        btnSendMessage?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !voiceRecorder.isRecording()) {
                focusedMessageId = null
                softkeyManager.update(
                    left = "Attach",
                    center = "Send",
                    right = conversationRightSoftkeyLabel(),
                    onLeft = { showAttachMenu(chat) },
                    onCenter = {
                        btnSendMessage?.performClick()
                        Unit
                    },
                    onRight = { handleConversationRightSoftkey() },
                )
            }
        }
    }

    private fun restoreFocusAfterConversationControlHidden(preferTopMessage: Boolean) {
        val count = messageAdapter?.itemCount ?: 0
        if (count > 0) {
            if (preferTopMessage) {
                focusMessageAt(0, fromDirection = 1)
            } else {
                focusLastVisibleOrBottomMessage(count)
            }
        } else {
            etComposeInput?.requestFocus()
        }
    }

    private fun jumpToQuotedMessage(quotedMessageId: Long): Boolean {
        if (quotedMessageId == 0L) return false
        val pos = messageAdapter?.getPositionForMessageId(quotedMessageId) ?: -1
        return if (pos >= 0) {
            rvMessages?.smoothScrollToPosition(pos)
            focusMessageAt(pos)
            true
        } else {
            showToast("Quoted message not found")
            false
        }
    }

    private fun isViewVisible(view: View?): Boolean = view != null && view.visibility == View.VISIBLE

    private fun requestOlderMessagesFromTop() {
        activeChat?.let { c ->
            val msgs = visibleTopicMessages(c, telegramManager.messages.value[c.id] ?: emptyList())
            if (msgs.isNotEmpty()) {
                telegramManager.loadMessages(c.id, fromMessageId = msgs.first().id)
            }
        }
    }

    private fun focusLastVisibleOrBottomMessage(count: Int): Boolean {
        if (count <= 0) return false
        val lm = rvMessages?.layoutManager as? LinearLayoutManager
        val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
        val targetPos = if (lastVisible in 0 until count) lastVisible else count - 1
        focusMessageAt(targetPos, fromDirection = -1)
        return true
    }

    private fun focusConversationZoneBelowMessages(): Boolean {
        focusedMessageId = null
        return when {
            isViewVisible(btnJumpToBottom) -> {
                btnJumpToBottom?.requestFocus()
                true
            }
            isViewVisible(layoutReplyEditBar) -> {
                layoutReplyEditBar?.requestFocus()
                true
            }
            inlineBotDrawerController.focusFromAbove() -> true
            else -> {
                etComposeInput?.requestFocus()
                true
            }
        }
    }

    private fun focusConversationZoneAboveCompose(
        count: Int,
        includeReplyEditBar: Boolean,
        includeJumpToBottom: Boolean,
        includeInlineDrawer: Boolean = false,
    ): Boolean {
        return when {
            includeInlineDrawer && inlineBotDrawerController.focusFromCompose() -> {
                focusedMessageId = null
                true
            }
            includeReplyEditBar && isViewVisible(layoutReplyEditBar) -> {
                focusedMessageId = null
                layoutReplyEditBar?.requestFocus()
                true
            }
            includeJumpToBottom && isViewVisible(btnJumpToBottom) -> {
                focusedMessageId = null
                btnJumpToBottom?.requestFocus()
                true
            }
            count > 0 -> {
                focusLastVisibleOrBottomMessage(count)
            }
            isViewVisible(layoutPinnedBanner) -> {
                focusedMessageId = null
                layoutPinnedBanner?.requestFocus()
                true
            }
            focusActiveCallOverlayIfVisible() -> {
                focusedMessageId = null
                true
            }
            else -> false
        }
    }

    private fun handleConversationDpadKey(keyCode: Int): Boolean {
        val count = messageAdapter?.itemCount ?: 0
        val focused = currentFocus ?: window.decorView.findFocus()
        val vh = focused?.let { rvMessages?.findContainingViewHolder(it) }
        return when {
            focused?.id == R.id.et_message_input -> handleConversationComposeDpad(keyCode, count)
            focused?.id == R.id.btn_send -> handleConversationSendButtonDpad(keyCode, count)
            focused?.id == R.id.btn_cancel_reply_edit -> handleConversationCancelReplyDpad(keyCode, count)
            focused?.id == R.id.layout_reply_edit_bar -> handleConversationReplyBarDpad(keyCode, count)
            focused?.id == R.id.btn_jump_to_bottom -> handleConversationJumpToBottomDpad(keyCode, count)
            focused?.id == R.id.layout_pinned_banner -> handleConversationPinnedBannerDpad(keyCode, count)
            inlineBotDrawerController.handleDpadKey(keyCode, focused) -> true
            vh != null -> handleConversationMessageListDpad(keyCode, vh, count)
            else -> false
        }
    }

    private fun handleConversationPinnedBannerDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                focusActiveCallOverlayIfVisible()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (count > 0) {
                    focusMessageAt(0, fromDirection = 1)
                    true
                } else {
                    focusConversationZoneBelowMessages()
                }
            }
            else -> false
        }
    }

    private fun handleConversationJumpToBottomDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                focusConversationZoneAboveCompose(
                    count = count,
                    includeReplyEditBar = false,
                    includeJumpToBottom = false,
                )
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isViewVisible(layoutReplyEditBar)) {
                    layoutReplyEditBar?.requestFocus()
                } else {
                    etComposeInput?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationReplyBarDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                focusConversationZoneAboveCompose(
                    count = count,
                    includeReplyEditBar = false,
                    includeJumpToBottom = true,
                )
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!inlineBotDrawerController.focusFromAbove()) {
                    etComposeInput?.requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isViewVisible(btnCancelReplyEdit)) {
                    btnCancelReplyEdit?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationCancelReplyDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                layoutReplyEditBar?.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                focusConversationZoneAboveCompose(
                    count = count,
                    includeReplyEditBar = false,
                    includeJumpToBottom = true,
                )
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!inlineBotDrawerController.focusFromAbove()) {
                    etComposeInput?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun isComposeCursorOnTopLine(editText: EditText): Boolean {
        val cursor = editText.selectionStart.coerceAtLeast(0)
        return (editText.layout?.getLineForOffset(cursor) ?: 0) == 0
    }

    private fun isComposeCursorOnLastLine(editText: EditText): Boolean {
        val cursor = editText.selectionStart.coerceAtLeast(0)
        val layout = editText.layout
        val line = layout?.getLineForOffset(cursor) ?: 0
        val lastLine = ((layout?.lineCount ?: 1) - 1).coerceAtLeast(0)
        return line >= lastLine
    }

    private fun canStepRightFromComposeToSend(editText: EditText): Boolean {
        val textLen = editText.text?.length ?: 0
        val atEnd = editText.selectionStart == editText.selectionEnd && (textLen == 0 || editText.selectionEnd >= textLen)
        return composeInputEngine?.hasPendingInput != true && atEnd && isViewVisible(btnSendMessage)
    }

    private fun handleConversationComposeDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        val editText = etComposeInput ?: return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isComposeCursorOnTopLine(editText)) {
                    focusConversationZoneAboveCompose(
                        count = count,
                        includeReplyEditBar = true,
                        includeJumpToBottom = true,
                        includeInlineDrawer = true,
                    )
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> isComposeCursorOnLastLine(editText)
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (canStepRightFromComposeToSend(editText)) {
                    btnSendMessage?.requestFocus()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun handleConversationSendButtonDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                etComposeInput?.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                focusConversationZoneAboveCompose(
                    count = count,
                    includeReplyEditBar = true,
                    includeJumpToBottom = true,
                    includeInlineDrawer = true,
                )
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
    }

    private fun messageInlineFocusTargets(vh: RecyclerView.ViewHolder): List<View> =
        buildList {
            add(vh.itemView)
            listOf(R.id.tv_reply_quote, R.id.btn_transcribe, R.id.tv_reactions).forEach { id ->
                val child = vh.itemView.findViewById<View>(id)
                if (isViewVisible(child) && child?.isFocusable == true) {
                    add(child)
                }
            }
        }

    private fun handleConversationMessageHorizontalDpad(
        keyCode: Int,
        vh: RecyclerView.ViewHolder,
    ): Boolean {
        val targets = messageInlineFocusTargets(vh)
        val focused = currentFocus ?: window.decorView.findFocus()
        val currentIndex = targets.indexOf(focused)
        val target =
            if (currentIndex == -1) {
                vh.itemView
            } else {
                val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                targets[(currentIndex + delta).coerceIn(0, targets.lastIndex)]
            }
        if (!target.requestFocus()) {
            target.requestFocusFromTouch()
        }
        return true
    }

    private fun handleConversationMessageListDpad(
        keyCode: Int,
        vh: RecyclerView.ViewHolder,
        count: Int,
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return handleConversationMessageHorizontalDpad(keyCode, vh)
        }
        val rv = rvMessages ?: return false
        val pos = vh.adapterPosition
        val portTop = rv.paddingTop
        val portBottom = rv.height - rv.paddingBottom
        val portHeight = (portBottom - portTop).coerceAtLeast(1)

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (vh.itemView.top < portTop) {
                val delta = maxOf(vh.itemView.top - portTop, -(portHeight * 2 / 3))
                rv.scrollBy(0, delta)
                return true
            }
            if (pos > 0) {
                if (pos - 1 <= 3) {
                    requestOlderMessagesFromTop()
                }
                focusMessageAt(pos - 1, fromDirection = -1)
                return true
            }
            requestOlderMessagesFromTop()
            when {
                isViewVisible(layoutPinnedBanner) -> {
                    focusedMessageId = null
                    layoutPinnedBanner?.requestFocus()
                }
                focusActiveCallOverlayIfVisible() -> {
                    focusedMessageId = null
                }
                else -> vh.itemView.requestFocus()
            }
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (vh.itemView.bottom > portBottom) {
                val delta = minOf(vh.itemView.bottom - portBottom, portHeight * 2 / 3)
                rv.scrollBy(0, delta)
                return true
            }
            if (pos in 0 until (count - 1)) {
                focusMessageAt(pos + 1, fromDirection = 1)
                return true
            }
            return focusConversationZoneBelowMessages()
        }

        return false
    }

    private fun handleCallOverlayDpad(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!isActiveCallOverlayFocused() || event.action != KeyEvent.ACTION_DOWN) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                focusCurrentScreenTopTarget()
                syncCurrentScreenSoftkeys()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> true
            else -> false
        }
    }

    private fun handleTopControlUpToCallOverlay(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || keyCode != KeyEvent.KEYCODE_DPAD_UP) return false
        val focused = currentFocus ?: window?.decorView?.findFocus() ?: return false
        val shouldFocusOverlay =
            when (currentScreen) {
                Screen.PROFILE -> focused == profileFocusControls.firstOrNull { it.visibility == View.VISIBLE }
                Screen.SETTINGS -> {
                    val nextUp = focused.focusSearch(View.FOCUS_UP)
                    focused == settingsFocusControls.firstOrNull { it.visibility == View.VISIBLE } ||
                        nextUp == null ||
                        nextUp.id == R.id.layout_active_call_overlay
                }
                else -> false
            }
        return shouldFocusOverlay && focusActiveCallOverlayIfVisible()
    }

    private fun focusSelectedTabView() {
        chatListTabFilter.findSelectedTabView()?.requestFocus()
    }

    private fun focusChatAt(position: Int) {
        val rv = rvChats ?: return
        val total = chatListAdapter?.itemCount ?: 0
        if (position !in 0 until total) return
        focusedChatId = chatListAdapter?.getItemAt(position)?.id
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val portTop = rv.paddingTop
            val portBottom = rv.height - rv.paddingBottom
            if (existingVh.itemView.top < portTop) {
                rv.scrollBy(0, existingVh.itemView.top - portTop)
            } else if (existingVh.itemView.bottom > portBottom) {
                rv.scrollBy(0, existingVh.itemView.bottom - portBottom)
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun focusMessageAt(
        position: Int,
        fromDirection: Int = 0,
    ) {
        val rv = rvMessages ?: return
        val count = messageAdapter?.itemCount ?: 0
        if (position !in 0 until count) return
        focusedMessageId = messageAdapter?.getItemAt(position)?.id
        val portTop = rv.paddingTop
        val portBottom = rv.height - rv.paddingBottom
        val portHeight = (portBottom - portTop).coerceAtLeast(1)
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val viewTop = existingVh.itemView.top
            val viewBottom = existingVh.itemView.bottom
            val viewHeight = viewBottom - viewTop
            if (viewHeight > portHeight) {
                if (fromDirection < 0) {
                    if (viewBottom > portBottom || viewTop > portTop) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                } else {
                    if (viewTop < portTop || viewBottom < portBottom) {
                        rv.scrollBy(0, viewTop - portTop)
                    }
                }
            } else {
                if (viewTop < portTop) {
                    rv.scrollBy(0, viewTop - portTop)
                } else if (viewBottom > portBottom) {
                    rv.scrollBy(0, viewBottom - portBottom)
                }
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    val viewTop = vh.itemView.top
                    val viewBottom = vh.itemView.bottom
                    val viewHeight = viewBottom - viewTop
                    if (viewHeight > portHeight) {
                        if (fromDirection < 0) {
                            rv.scrollBy(0, viewBottom - portBottom)
                        } else {
                            rv.scrollBy(0, viewTop - portTop)
                        }
                    } else if (viewTop < portTop) {
                        rv.scrollBy(0, viewTop - portTop)
                    } else if (viewBottom > portBottom) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun cycleTabs(direction: Int) {
        val folders = visibleFolders(telegramManager.chatFolders.value)
        val currentIndex =
            TabCycle.indexFor(
                currentChatTypeFilter,
                isArchivedTabSelected,
                isFoldersTabSelected,
                activeFolderId,
                folders,
            )
        val selection =
            TabCycle.selectionForIndex(
                TabCycle.nextIndex(currentIndex, direction, folders),
                folders,
            )
        activeFolderId = selection.folderId
        activeFolderFilter = selection.folderTitle
        selection.folderId?.let { telegramManager.loadFolderChats(it) }
        applyChatFilterAndDebounce(
            selection.filter,
            archivedMode = selection.archivedMode,
            foldersMode = selection.foldersMode,
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_AUDIO_PERM) {
            val action = inCallScreen.takePendingCallPermission()
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                showToast("Microphone permission is required for calls", isError = true)
            }
        }
        if (requestCode == REQ_AUDIO_PERM && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            activeChat?.let { startVoiceRecordingFlow(it) }
        }
        if (requestCode == REQ_VIDEO_NOTE_PERM) {
            if (VideoNoteRecorder.hasPermissions(this)) {
                activeChat?.let { startVideoNoteFlow(it) }
            } else {
                showToast("Camera and microphone permission are needed for video notes", isError = true)
            }
        }
        if (requestCode == REQ_LOC_PERM && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            activeChat?.let { locationFlow.sendLocationFlow(it) }
        }
        if (requestCode == REQ_STORAGE_PERM) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                showToast("Downloads will save to the public Downloads folder")
            } else {
                showToast("Storage permission denied — downloads stay in the app folder", isError = true)
            }
        }
        if (requestCode == REQ_NOTIFICATION_PERM && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            showToast("Notifications are off — allow them in Settings to get message alerts", isError = true)
        }
        if (requestCode == REQ_PHONE_PERM && grantResults.isNotEmpty()) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
                telegramManager.authState.value is AuthState.Ready &&
                telegramManager.syncContactsEnabled
            ) {
                telegramManager.syncContacts(force = true)
            }
            if (currentScreen == Screen.LOGIN) {
                showLoginScreen(telegramManager.authState.value)
            }
        }
    }
}
