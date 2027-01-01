package com.teleflip.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DraftGuardPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.ImageCachePolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.QuickActionPolicy
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.StickerItem
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.PhoneNumberFormat
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.AccessibilityActions
import com.teleflip.app.ui.AccessibilityActionsHost
import com.teleflip.app.ui.AccountSwitchDialogs
import com.teleflip.app.ui.ActiveAudioPlaybackState
import com.teleflip.app.ui.ActivityCreateActions
import com.teleflip.app.ui.ActivityCreateConstants
import com.teleflip.app.ui.ActivityCreateDialogs
import com.teleflip.app.ui.ActivityCreateFlow
import com.teleflip.app.ui.ActivityCreateState
import com.teleflip.app.ui.ActivityCreateViews
import com.teleflip.app.ui.AskQuestionDialog
import com.teleflip.app.ui.AttachChatHost
import com.teleflip.app.ui.AttachComposeHost
import com.teleflip.app.ui.AttachHistoryHost
import com.teleflip.app.ui.AttachMenuDialogs
import com.teleflip.app.ui.AttachMenuMenus
import com.teleflip.app.ui.AudioCaptureMode
import com.teleflip.app.ui.AudioMiniPlayerActions
import com.teleflip.app.ui.AudioMiniPlayerDpadActions
import com.teleflip.app.ui.BrowserImageMcpLaunchers
import com.teleflip.app.ui.CallsBinding
import com.teleflip.app.ui.CallsScreen
import com.teleflip.app.ui.CallsScreenHost
import com.teleflip.app.ui.ChatActionBannerActions
import com.teleflip.app.ui.ChatActionBannerFlow
import com.teleflip.app.ui.ChatActionBannerViews
import com.teleflip.app.ui.ChatDeleteRefreshActions
import com.teleflip.app.ui.ChatDeleteRefreshFlow
import com.teleflip.app.ui.ChatDeleteRefreshState
import com.teleflip.app.ui.ChatEventLogDialogs
import com.teleflip.app.ui.ChatFolderAppearanceDialogs
import com.teleflip.app.ui.ChatFolderAppearanceHost
import com.teleflip.app.ui.ChatFolderTabs
import com.teleflip.app.ui.ChatFolderTabsHost
import com.teleflip.app.ui.ChatHistoryDialogs
import com.teleflip.app.ui.ChatHistoryHost
import com.teleflip.app.ui.ChatListAdapter
import com.teleflip.app.ui.ChatListBinding
import com.teleflip.app.ui.ChatListChatHost
import com.teleflip.app.ui.ChatListFolderActions
import com.teleflip.app.ui.ChatListFolderFlow
import com.teleflip.app.ui.ChatListFolderSiblings
import com.teleflip.app.ui.ChatListFolderState
import com.teleflip.app.ui.ChatListFolderViews
import com.teleflip.app.ui.ChatListMenuHolders
import com.teleflip.app.ui.ChatListNavHost
import com.teleflip.app.ui.ChatListOptionsDialogs
import com.teleflip.app.ui.ChatListOptionsHosts
import com.teleflip.app.ui.ChatListRenderFlow
import com.teleflip.app.ui.ChatListRenderHost
import com.teleflip.app.ui.ChatListRenderState
import com.teleflip.app.ui.ChatListRenderTabs
import com.teleflip.app.ui.ChatListRenderViews
import com.teleflip.app.ui.ChatListSelectionFlow
import com.teleflip.app.ui.ChatListTabFilter
import com.teleflip.app.ui.ChatMuteBlockedUsersDialogs
import com.teleflip.app.ui.ChatPickerConfig
import com.teleflip.app.ui.ChatTranslationCoordinator
import com.teleflip.app.ui.ContactsProfileDialogs
import com.teleflip.app.ui.ContactsProfileHost
import com.teleflip.app.ui.ConversationBannerCoordinator
import com.teleflip.app.ui.ConversationBannerHost
import com.teleflip.app.ui.ConversationBannerViews
import com.teleflip.app.ui.ConversationBinding
import com.teleflip.app.ui.ConversationDpadActions
import com.teleflip.app.ui.ConversationDpadFlow
import com.teleflip.app.ui.ConversationDpadViews
import com.teleflip.app.ui.ConversationFocusActions
import com.teleflip.app.ui.ConversationFocusFlow
import com.teleflip.app.ui.ConversationFocusState
import com.teleflip.app.ui.ConversationFocusViews
import com.teleflip.app.ui.ConversationJumpBackStack
import com.teleflip.app.ui.ConversationKeypadActions
import com.teleflip.app.ui.ConversationKeypadSoftkeyFlow
import com.teleflip.app.ui.ConversationKeypadState
import com.teleflip.app.ui.ConversationMenus
import com.teleflip.app.ui.ConversationMenusHost
import com.teleflip.app.ui.ConversationMenusViews
import com.teleflip.app.ui.ConversationPresenceReadFlow
import com.teleflip.app.ui.ConversationRenderActions
import com.teleflip.app.ui.ConversationRenderComposeState
import com.teleflip.app.ui.ConversationRenderFlow
import com.teleflip.app.ui.ConversationRenderSiblingsA
import com.teleflip.app.ui.ConversationRenderSiblingsB
import com.teleflip.app.ui.ConversationRenderState
import com.teleflip.app.ui.ConversationRenderViewsA
import com.teleflip.app.ui.ConversationRenderViewsB
import com.teleflip.app.ui.ConversationRenderViewsC
import com.teleflip.app.ui.ConversationTopBannerViews
import com.teleflip.app.ui.CustomEmojiDraftTracker
import com.teleflip.app.ui.DevicePhoneHelpers
import com.teleflip.app.ui.DialogFocusFlow
import com.teleflip.app.ui.DialogHost
import com.teleflip.app.ui.DictationFlow
import com.teleflip.app.ui.DictationHost
import com.teleflip.app.ui.DictationViews
import com.teleflip.app.ui.DirectMessagesTopicDialogs
import com.teleflip.app.ui.DirectMessagesTopicHost
import com.teleflip.app.ui.DownloadManagerDialogs
import com.teleflip.app.ui.FocusNavigationActions
import com.teleflip.app.ui.FocusNavigationFlow
import com.teleflip.app.ui.FocusNavigationState
import com.teleflip.app.ui.FocusNavigationViews
import com.teleflip.app.ui.FocusedMessageSoftkeyHost
import com.teleflip.app.ui.FocusedMessageSoftkeyMenus
import com.teleflip.app.ui.FocusedMessageSoftkeyViews
import com.teleflip.app.ui.FocusedMessageSoftkeys
import com.teleflip.app.ui.FontSizeApplier
import com.teleflip.app.ui.ForumTopicDialogs
import com.teleflip.app.ui.ForumTopicHost
import com.teleflip.app.ui.ForwardSaveDialogs
import com.teleflip.app.ui.ForwardSaveHost
import com.teleflip.app.ui.GroupAdminDialogs
import com.teleflip.app.ui.GroupAdminHost
import com.teleflip.app.ui.GroupVoiceChatHost
import com.teleflip.app.ui.GroupVoiceChatScreen
import com.teleflip.app.ui.InCallHosts
import com.teleflip.app.ui.InCallNavHost
import com.teleflip.app.ui.InCallScreen
import com.teleflip.app.ui.InCallStateHost
import com.teleflip.app.ui.InChatSearchBannerViews
import com.teleflip.app.ui.InChatSearchSessionController
import com.teleflip.app.ui.InChatSearchSessionHost
import com.teleflip.app.ui.InlineBotDrawerController
import com.teleflip.app.ui.InlineBotDrawerHost
import com.teleflip.app.ui.IntentTargetActions
import com.teleflip.app.ui.IntentTargetFlow
import com.teleflip.app.ui.IntentTargetState
import com.teleflip.app.ui.InviteJoinDialogs
import com.teleflip.app.ui.KeyDispatchActions
import com.teleflip.app.ui.KeyDispatchFlow
import com.teleflip.app.ui.KeyDispatchFlows
import com.teleflip.app.ui.KeyDispatchState
import com.teleflip.app.ui.KeyDispatchViews
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.LifecycleActions
import com.teleflip.app.ui.LifecycleFlow
import com.teleflip.app.ui.LifecycleFocusActions
import com.teleflip.app.ui.LifecycleShutdown
import com.teleflip.app.ui.LifecycleState
import com.teleflip.app.ui.LifecycleTeardown
import com.teleflip.app.ui.LifecycleViews
import com.teleflip.app.ui.LocationFlow
import com.teleflip.app.ui.LoginBinding
import com.teleflip.app.ui.LoginCountryPhoneFlow
import com.teleflip.app.ui.LoginCountryPhoneViews
import com.teleflip.app.ui.LoginFocusHost
import com.teleflip.app.ui.LoginFocusSoftkeys
import com.teleflip.app.ui.LoginRenderActionsA
import com.teleflip.app.ui.LoginRenderActionsB
import com.teleflip.app.ui.LoginRenderFlow
import com.teleflip.app.ui.LoginRenderStateA
import com.teleflip.app.ui.LoginRenderStateB
import com.teleflip.app.ui.LoginRenderStateC
import com.teleflip.app.ui.LoginStatusFlow
import com.teleflip.app.ui.McpMessageAssistDialogs
import com.teleflip.app.ui.MediaMessageActions
import com.teleflip.app.ui.MediaViewerDialog
import com.teleflip.app.ui.MentionDraftTracker
import com.teleflip.app.ui.MentionPickerDialog
import com.teleflip.app.ui.MentionTrigger
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.MessageAdapter
import com.teleflip.app.ui.MessageAssistHost
import com.teleflip.app.ui.MessageComposeHost
import com.teleflip.app.ui.MessageMediaHost
import com.teleflip.app.ui.MessageOptionsDialogs
import com.teleflip.app.ui.MessageOptionsHosts
import com.teleflip.app.ui.MessageShareLauncher
import com.teleflip.app.ui.OpenConversationActions
import com.teleflip.app.ui.OpenConversationFlow
import com.teleflip.app.ui.OpenConversationState
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.OverlayFocusHost
import com.teleflip.app.ui.OverlaySoftkeyHost
import com.teleflip.app.ui.OverlaySoftkeySiblings
import com.teleflip.app.ui.OverlaySoftkeyState
import com.teleflip.app.ui.OverlaySoftkeySync
import com.teleflip.app.ui.OverlaySoftkeyViews
import com.teleflip.app.ui.PaidMediaDialogs
import com.teleflip.app.ui.PaidMessageSendCoordinator
import com.teleflip.app.ui.PasscodeLockBinding
import com.teleflip.app.ui.PasscodeLockDialogs
import com.teleflip.app.ui.PasscodeLockHost
import com.teleflip.app.ui.PasscodeUnlockActions
import com.teleflip.app.ui.PasscodeUnlockFlow
import com.teleflip.app.ui.PasscodeUnlockPendingState
import com.teleflip.app.ui.PasscodeUnlockState
import com.teleflip.app.ui.PendingActionUndoController
import com.teleflip.app.ui.PendingUndoAction
import com.teleflip.app.ui.PermissionResultActions
import com.teleflip.app.ui.PermissionResultCodes
import com.teleflip.app.ui.PermissionResultFlow
import com.teleflip.app.ui.PermissionResultState
import com.teleflip.app.ui.PickerResultHandlers
import com.teleflip.app.ui.PickerResultHost
import com.teleflip.app.ui.PinnedBannerFlow
import com.teleflip.app.ui.PinnedBannerHost
import com.teleflip.app.ui.PinnedBannerViews
import com.teleflip.app.ui.ProfileBinding
import com.teleflip.app.ui.ProfileScreenActions
import com.teleflip.app.ui.ProfileScreenDialogs
import com.teleflip.app.ui.ProfileScreenFlow
import com.teleflip.app.ui.ProfileScreenState
import com.teleflip.app.ui.ProfileScreenViews
import com.teleflip.app.ui.ReadAloudDialogs
import com.teleflip.app.ui.ReadAloudHost
import com.teleflip.app.ui.RegistrationFlow
import com.teleflip.app.ui.RegistrationViews
import com.teleflip.app.ui.ReplyEditComposeFlow
import com.teleflip.app.ui.ReplyEditComposeHost
import com.teleflip.app.ui.ReplyEditComposeViews
import com.teleflip.app.ui.ReportStatsDialogs
import com.teleflip.app.ui.SavedMessagesDialogs
import com.teleflip.app.ui.SavedMessagesHost
import com.teleflip.app.ui.ScreenBindingHost
import com.teleflip.app.ui.SelfUpdateReportFlow
import com.teleflip.app.ui.SendOptionsDialogs
import com.teleflip.app.ui.SendOptionsHost
import com.teleflip.app.ui.SessionBackupDialogs
import com.teleflip.app.ui.SettingsBinding
import com.teleflip.app.ui.SettingsCategory
import com.teleflip.app.ui.SettingsRenderActionsA
import com.teleflip.app.ui.SettingsRenderActionsB
import com.teleflip.app.ui.SettingsRenderDialogsA
import com.teleflip.app.ui.SettingsRenderDialogsB
import com.teleflip.app.ui.SettingsRenderFlow
import com.teleflip.app.ui.SettingsRenderStateA
import com.teleflip.app.ui.SettingsRenderStateB
import com.teleflip.app.ui.ShareDeepLinkDialogs
import com.teleflip.app.ui.ShareDeepLinkHost
import com.teleflip.app.ui.SharedMediaDialogs
import com.teleflip.app.ui.SlowModeResendFlow
import com.teleflip.app.ui.SmallDialogsActions
import com.teleflip.app.ui.SmallDialogsFlow
import com.teleflip.app.ui.SmallDialogsState
import com.teleflip.app.ui.SoftkeyManager
import com.teleflip.app.ui.StarsTopUpRecoveryCoordinator
import com.teleflip.app.ui.StorageSettingsDialogs
import com.teleflip.app.ui.StoriesDialogs
import com.teleflip.app.ui.StoriesHost
import com.teleflip.app.ui.TelegramFeatureMenus
import com.teleflip.app.ui.TelegramStateActionsA
import com.teleflip.app.ui.TelegramStateActionsB
import com.teleflip.app.ui.TelegramStateActionsC
import com.teleflip.app.ui.TelegramStateFlow
import com.teleflip.app.ui.TelegramStateSiblings
import com.teleflip.app.ui.TelegramStateStateA
import com.teleflip.app.ui.TelegramStateStateB
import com.teleflip.app.ui.TelegramStateStateC
import com.teleflip.app.ui.TelegramStateStateD
import com.teleflip.app.ui.ThemeApplier
import com.teleflip.app.ui.TopBannerSlot
import com.teleflip.app.ui.TranslationBannerFlow
import com.teleflip.app.ui.TranslationBannerHost
import com.teleflip.app.ui.TranslationBannerViews
import com.teleflip.app.ui.UndoFlow
import com.teleflip.app.ui.UndoHost
import com.teleflip.app.ui.UndoViews
import com.teleflip.app.ui.UnreadJumpBarFlow
import com.teleflip.app.ui.UnreadJumpBarHost
import com.teleflip.app.ui.UnreadJumpBarViews
import com.teleflip.app.ui.VoiceModelSettings
import com.teleflip.app.ui.VoicePlaybackFlow
import com.teleflip.app.ui.VoicePlaybackHost
import com.teleflip.app.ui.VoicePlaybackViews
import com.teleflip.app.ui.VoiceRecordingFlow
import com.teleflip.app.ui.VoiceRecordingHost
import com.teleflip.app.ui.VoiceRecordingViews
import com.teleflip.app.ui.WaitCodeFlow
import com.teleflip.app.ui.WaitCodeViews
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Screen {
    LOGIN,
    CHAT_LIST,
    CALLS,
    CONVERSATION,
    SETTINGS,
    PROFILE,
    IN_CALL,
    GROUP_VOICE_CHAT,
    PASSCODE_LOCK,
}

class MainActivity : AppCompatActivity(), DialogHost {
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

    internal fun currentAudioCaptureMode(): AudioCaptureMode =
        AudioCaptureMode.resolve(
            isDictating = dictationFlow.isDictating(),
            isVoiceRecording = ::voiceRecorder.isInitialized && (voiceRecorder.isRecording() || voiceRecorder.isStarting()),
            hasPendingVoiceRecording = pendingVoiceRecording != null,
        )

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

    private val inChatSearchSessionController: InChatSearchSessionController by lazy {
        InChatSearchSessionController(
            views =
                InChatSearchBannerViews(
                    layoutBanner = { screenBindingHost.current<ConversationBinding>()?.layoutInChatSearchBanner },
                    tvQuery = { screenBindingHost.current<ConversationBinding>()?.tvInChatSearchQuery },
                    tvCounter = { screenBindingHost.current<ConversationBinding>()?.tvInChatSearchCounter },
                    btnPrev = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchPrev },
                    btnNext = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchNext },
                    btnList = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchList },
                    btnClose = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchClose },
                ),
            host =
                InChatSearchSessionHost(
                    activeChatId = { activeChat?.id },
                    isConversationVisible = { currentScreen == Screen.CONVERSATION },
                    currentFocus = { currentFocus ?: window?.decorView?.findFocus() },
                    searchChatMessagesFiltered = { params, onResult ->
                        telegramManager.searchChatMessagesFiltered(params) { outcome ->
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    onResult(outcome)
                                }
                            }
                        }
                    },
                    focusLoadedMessage = { messageId ->
                        val pos = messageAdapter?.getPositionForMessageId(messageId) ?: -1
                        if (pos == -1) {
                            false
                        } else {
                            rvMessages?.scrollToPosition(pos)
                            focusMessageAt(pos)
                            true
                        }
                    },
                    jumpToUnloadedMessage = { chatId, messageId ->
                        chatHistoryDialogs.jumpConversationToMessage(chatId, messageId)
                    },
                    reopenSearchDialog = { session ->
                        val chat = activeChat?.takeIf { it.id == session.chatId }
                        if (chat != null) {
                            chatHistoryDialogs.showSearchInChatDialog(chat, initialSession = session)
                        }
                    },
                    restoreFocusToMessages = {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = false)
                    },
                    announce = { text ->
                        @Suppress("DEPRECATION")
                        (screenBindingHost.current<ConversationBinding>()?.layoutInChatSearchBanner ?: rvMessages)
                            ?.announceForAccessibility(text)
                    },
                    showToast = { text, isError -> showToast(text, isError) },
                    onSessionStateChanged = {
                        if (currentScreen == Screen.CONVERSATION && ::softkeyManager.isInitialized) {
                            softkeyManager.updateRightLabel(conversationRightSoftkeyLabel())
                        }
                    },
                ),
        )
    }

    private val conversationBannerCoordinator: ConversationBannerCoordinator by lazy {
        ConversationBannerCoordinator(
            views =
                ConversationBannerViews(
                    layoutTopBannerSlot = { screenBindingHost.current<ConversationBinding>()?.layoutTopBannerSlot },
                    tvTopBannerCounter = { screenBindingHost.current<ConversationBinding>()?.tvTopBannerCounter },
                    layoutChatActionBanner = { layoutChatActionBanner },
                    btnActionBannerDismiss = { btnActionBannerDismiss },
                    layoutSavedFilterBanner = { layoutSavedFilterBanner },
                    layoutTranslationBanner = { layoutTranslationBanner },
                    layoutPinnedBanner = { layoutPinnedBanner },
                    layoutVoiceChatBanner = { layoutVoiceChatBanner },
                    layoutJumpControls = { screenBindingHost.current<ConversationBinding>()?.layoutJumpControls },
                    layoutUnreadJumpBar = { layoutUnreadJumpBar },
                    btnJumpBack = { btnJumpBack },
                    btnJumpUnreadMention = { btnJumpUnreadMention },
                    btnJumpUnreadReaction = { btnJumpUnreadReaction },
                    btnJumpToBottom = { btnJumpToBottom },
                    layoutBottomContextSlot = { screenBindingHost.current<ConversationBinding>()?.layoutBottomContextSlot },
                    layoutReplyEditBar = { layoutReplyEditBar },
                    tvReplyEditPreview = { tvReplyEditPreview },
                    layoutSlowModeBanner = { layoutSlowModeBanner },
                    tvSlowModeBannerText = { tvSlowModeBannerText },
                    layoutPaidMessageBanner = { layoutPaidMessageBanner },
                    tvPaidMessageBannerText = { tvPaidMessageBannerText },
                ),
            host =
                ConversationBannerHost(
                    isCompactWidth240Dp = { resources.configuration.screenWidthDp in 1..240 },
                    isCompactLandscape320x240 = {
                        val config = resources.configuration
                        config.screenHeightDp in 1..240 && config.screenWidthDp > config.screenHeightDp
                    },
                    currentFocus = { currentFocus ?: window?.decorView?.findFocus() },
                    focusChatActionPrimary = { chatActionBannerFlow.focusBannerPrimary() },
                    clearFocusedMessageId = { focusedMessageId = null },
                    restoreFocusAfterTopBannerHidden = {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = true)
                    },
                    restoreFocusAfterJumpPillHidden = {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = false)
                    },
                    onInvokeJumpBack = { popJumpBackPosition() },
                    onInvokeJumpUnreadMention = { activeChat?.let { unreadJumpBarFlow.jumpToNextUnreadMention(it) } },
                    onInvokeJumpUnreadReaction = { activeChat?.let { unreadJumpBarFlow.jumpToNextUnreadReaction(it) } },
                    onInvokeJumpToBottom = { btnJumpToBottom?.performClick() },
                ),
        )
    }

    private val paidMessageSendCoordinatorLazy =
        lazy {
            PaidMessageSendCoordinator(
                activity = this,
                telegramManager = { telegramManager },
                starsTopUpRecovery = { starsTopUpRecovery },
                notify = { text, error -> showToast(text, error) },
                layoutPaidMessageBanner = { layoutPaidMessageBanner },
                tvPaidMessageBannerText = { tvPaidMessageBannerText },
                btnSendMessage = { btnSendMessage },
                activeChat = { activeChat },
                isEditing = { activeEditMessage != null },
                onPaidMessageStarCountChanged = { starCount ->
                    conversationBannerCoordinator.setPaidMessageStarCount(starCount)
                },
            )
        }
    private val paidMessageSendCoordinator: PaidMessageSendCoordinator by paidMessageSendCoordinatorLazy

    private val featureMenus: TelegramFeatureMenus by lazy {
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
            { session -> browserImageMcpLaunchers.openMiniApp(session) },
            starsTopUpRecovery,
        ).apply {
            currentChatProvider = { activeChat }
            customEmojiInserterProvider = {
                if (currentScreen == Screen.CONVERSATION && etComposeInput != null) {
                    { item -> insertCustomEmojiIntoCompose(item) }
                } else {
                    null
                }
            }
            forwardSaveDialogsProvider = { forwardSaveDialogs }
            shareMessagesHandler = { msgs, onLaunched ->
                messageShareLauncher.shareMessages(msgs, onLaunched)
            }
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
            getBinding = { screenBindingHost.current<ConversationBinding>()?.inlineBotDrawer },
            setBinding = { screenBindingHost.current<ConversationBinding>()?.inlineBotDrawer = it },
            openInlineWebApp = { chatId, botUserId, label, url ->
                featureMenus.miniApps.openInlineResults(chatId, botUserId, label, url)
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
        }, REQ_STORAGE_PERM, grantSdDownloads = ::launchSdDownloadsPicker)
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
    private val chatListSelectionFlow by lazy {
        ChatListSelectionFlow(
            chatListAdapter = { chatListAdapter },
            rvChats = { rvChats },
            applyChatListSoftkeys = { applyChatListSoftkeys() },
        )
    }

    private val chatListTabFilter by lazy {
        ChatListTabFilter(
            activity = this,
            telegramManager = { telegramManager },
            isChatHidden = { chatId -> pendingUndoController.isChatHidden(chatId) },
            isFolderHidden = { folderId -> pendingUndoController.isFolderHidden(folderId) },
            getChatListAdapter = { chatListAdapter },
            getTabDebounceJob = { tabDebounceJob },
            setTabDebounceJob = { tabDebounceJob = it },
            onTabChanged = { chatListSelectionFlow.exitSelectionMode() },
        )
    }

    // CODE-01 slice 44: active-call overlay + per-screen softkey/
    // focus sync, extracted into ui/OverlaySoftkeySync (same
    // lazy-holder pattern as above). State, views, and sibling
    // holders arrive as providers so nothing is forced early.
    private val overlaySoftkeySync: OverlaySoftkeySync by lazy {
        OverlaySoftkeySync(
            activity = this,
            telegramManager = { telegramManager },
            siblings =
                OverlaySoftkeySiblings(
                    softkeyManager = { softkeyManager },
                    inCallScreen = { inCallScreen },
                    groupVoiceChatScreen = { groupVoiceChatScreen },
                    callsScreen = { callsScreen },
                    chatListSelectionFlow = { chatListSelectionFlow },
                    audioMiniPlayerActions = {
                        object : AudioMiniPlayerActions {
                            override fun activePlaybackState(): ActiveAudioPlaybackState? {
                                return if (voicePlaybackFlowLazy.isInitialized()) voicePlaybackFlow.activePlaybackState else null
                            }

                            override fun togglePlayback() {
                                if (voicePlaybackFlowLazy.isInitialized()) {
                                    voicePlaybackFlow.toggleActivePlayback()
                                }
                            }

                            override fun stopPlayback() {
                                if (voicePlaybackFlowLazy.isInitialized()) {
                                    voicePlaybackFlow.stopActivePlayback()
                                }
                            }

                            override fun goToChat(state: ActiveAudioPlaybackState) {
                                navigateToActiveAudioMessage(state)
                            }
                        }
                    },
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
                    audioCaptureMode = { currentAudioCaptureMode() },
                ),
            views =
                OverlaySoftkeyViews(
                    rvChats = { rvChats },
                    chatListAdapter = { chatListAdapter },
                    messageAdapter = { messageAdapter },
                    etComposeInput = { etComposeInput },
                    layoutPinnedBanner = { layoutPinnedBanner },
                    layoutTranslationBanner = { layoutTranslationBanner },
                    mainContainer = { mainContainer },
                    profileFocusControls = { profileFocusControls },
                    settingsFocusControls = { settingsFocusControls },
                    focusActionBannerIfVisible = { chatActionBannerFlow.focusBannerPrimary() },
                    rvMessages = { rvMessages },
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

                    override fun updateDictationSoftkeys(chat: ChatModel) {
                        dictationFlow.updateDictationSoftkeys(chat)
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

                    override fun showBatchChatActionsMenu() {
                        val visibleChats = chatListAdapter?.currentList ?: filterChatsForCurrentTab(telegramManager.chats.value)
                        val selected = chatListSelectionFlow.selectedChatsIn(visibleChats)
                        chatListOptionsDialogs.showBatchChatActionsMenu(selected)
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
            rvMessages = { rvMessages },
            messageAdapter = { messageAdapter },
            focusedMessageId = { focusedMessageId },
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
            onSlowModeRemainingChanged = { remainingSec ->
                conversationBannerCoordinator.setSlowModeRemainingSeconds(remainingSec)
            },
        )
    }

    // CODE-01 slice 47: dialog focus capture / restore, extracted
    // into ui/DialogFocusFlow (providers force nothing early; the
    // test-visible count / saved view delegate to the holder).
    override val dialogFocusFlow by lazy {
        DialogFocusFlow(
            activity = this,
            softkeyManager = { softkeyManager },
            mainContainer = { mainContainer },
            focusCurrentScreenTopTarget = { focusCurrentScreenTopTarget() },
            updateActiveCallOverlay = { updateActiveCallOverlay() },
            updateUndoBannerAndSoftkey = { undoFlow.updateUndoBannerAndSoftkey() },
        )
    }

    // CODE-01 slice 49: conversation D-pad routing, extracted into
    // ui/ConversationDpadFlow (providers force nothing early; the
    // stub keeps the dispatchKeyEvent call site unchanged).
    private val conversationDpadFlow by lazy {
        ConversationDpadFlow(
            activity = this,
            inlineBotDrawerController = { inlineBotDrawerController },
            views =
                ConversationDpadViews(
                    rvMessages = { rvMessages },
                    etComposeInput = { etComposeInput },
                    btnSendMessage = { btnSendMessage },
                    btnCancelReplyEdit = { btnCancelReplyEdit },
                    layoutReplyEditBar = { layoutReplyEditBar },
                    layoutPinnedBanner = { layoutPinnedBanner },
                    btnJumpBack = { btnJumpBack },
                    actionBannerButtons = { chatActionBannerFlow.visibleButtons() },
                    layoutTranslationBanner = { layoutTranslationBanner },
                    btnJumpUnreadMention = { btnJumpUnreadMention },
                    btnJumpUnreadReaction = { btnJumpUnreadReaction },
                    layoutSavedFilterBanner = { layoutSavedFilterBanner },
                    btnJumpToBottom = { btnJumpToBottom },
                    inChatSearchButtons = {
                        val binding = screenBindingHost.current<ConversationBinding>()
                        listOfNotNull(
                            binding?.btnInChatSearchPrev,
                            binding?.btnInChatSearchNext,
                            binding?.btnInChatSearchList,
                            binding?.btnInChatSearchClose,
                        )
                    },
                ),
            actions =
                ConversationDpadActions(
                    messageCount = { messageAdapter?.itemCount ?: 0 },
                    composeHasPendingInput = { composeInputEngine?.hasPendingInput == true },
                    focusActiveCallOverlayIfVisible = { overlaySoftkeySync.focusTopOverlayIfVisible() },
                    focusMessageAt = { position, fromDirection -> focusMessageAt(position, fromDirection) },
                    focusConversationZoneBelowMessages = { focusConversationZoneBelowMessages() },
                    focusConversationZoneAboveCompose = { count, reply, jump, drawer ->
                        focusConversationZoneAboveCompose(count, reply, jump, drawer)
                    },
                    requestOlderMessagesFromTop = { requestOlderMessagesFromTop() },
                    clearFocusedMessageId = { focusedMessageId = null },
                    focusActionBannerIfVisible = { chatActionBannerFlow.focusBannerPrimary() },
                    focusConversationZoneAboveUnreadJumpBar = { count ->
                        focusConversationZoneAboveCompose(
                            count = count,
                            includeReplyEditBar = false,
                            includeJumpToBottom = true,
                            includeInlineDrawer = false,
                            includeUnreadJumpBar = false,
                        )
                    },
                    cycleTopBanner = { delta -> conversationBannerCoordinator.cycleTopBanner(delta) },
                    expandTopBannerAndFocus = { conversationBannerCoordinator.expandTopBannerAndFocus() },
                    focusInChatSearchBannerIfVisible = { inChatSearchSessionController.focusFirstButton() },
                    visibleJumpPills = { conversationBannerCoordinator.visibleJumpPills() },
                ),
        )
    }

    // CODE-01 slice 50: conversation keypad + softkey routing,
    // extracted into ui/ConversationKeypadSoftkeyFlow (providers
    // force nothing early; the stubs keep call sites unchanged).
    private val conversationKeypadSoftkeyFlow by lazy {
        ConversationKeypadSoftkeyFlow(
            activity = this,
            state =
                ConversationKeypadState(
                    audioCaptureMode = { currentAudioCaptureMode() },
                    etComposeInput = { etComposeInput },
                    composeInputEngine = { composeInputEngine },
                    inlineDrawerVisible = { inlineBotDrawerController.isVisible() },
                    replyOrEditActive = { activeReplyMessage != null || activeEditMessage != null },
                    hasJumpBackHistory = { conversationJumpBackStack.hasEntries(activeChat?.id) },
                    isMediaCaptionEditActive = { replyEditComposeFlow.isCaptionableMedia(activeEditMessage) },
                    isJumpToBottomVisible = { btnJumpToBottom?.visibility == View.VISIBLE },
                    isInChatSearchActive = { inChatSearchSessionController.isActiveForChat(activeChat?.id) },
                ),
            actions =
                ConversationKeypadActions(
                    seekFocusedVoiceMessage = { delta -> voicePlaybackFlow.seekFocusedVoiceMessage(delta) },
                    softkeyManager = { softkeyManager },
                    showAttachMenu = { chat -> showAttachMenu(chat) },
                    dispatchOutbound = { chat -> dispatchOutboundMessageWithOptions(chat) },
                    jumpToQuotedMessage = { quotedMessageId -> jumpToQuotedMessage(quotedMessageId) },
                    handleTranscribeVoiceMessage = { msg -> handleTranscribeVoiceMessage(msg) },
                    showReactionPickerDialog = { msg -> showReactionPickerDialog(msg) },
                    showMessageOptionsMenu = { msg -> showMessageOptionsMenu(msg) },
                    showQuickReplies = { chat -> showQuickRepliesMenu(chat) },
                    jumpToBottom = { btnJumpToBottom?.performClick() == true },
                    toggleFocusedVoiceMessage = { voicePlaybackFlow.toggleFocusedVoiceMessage() },
                    stepInChatSearchPrevious = { inChatSearchSessionController.stepPrevious() },
                    stepInChatSearchNext = { inChatSearchSessionController.stepNext() },
                    clearInChatSearch = { inChatSearchSessionController.clearSession(restoreFocus = true, announce = true) },
                    quickReactFocusedMessage = { quickReactFocusedMessage() },
                    jumpToForwardedSource = { msg -> jumpToForwardedSource(msg) },
                    toggleVoiceOutputRoute = {
                        voicePlaybackFlowLazy.isInitialized() && voicePlaybackFlow.toggleFocusedOrActiveVoiceOutputRoute()
                    },
                ),
        )
    }

    private fun quickReactFocusedMessage(): Boolean {
        val focused =
            if (currentScreen == Screen.CONVERSATION && etComposeInput?.hasFocus() != true) {
                currentFocus ?: window?.decorView?.findFocus()
            } else {
                null
            }
        val vh = focused?.let { rvMessages?.findContainingViewHolder(it) }
        val msg = vh?.let { messageAdapter?.getItemAt(it.adapterPosition) }
        if (msg == null) return false
        val emoji =
            telegramManager.defaultReactionEmoji.value.ifBlank {
                com.teleflip.app.telegram.ReactionMapper.DEFAULT_REACTION_EMOJI
            }
        val wasChosen = msg.reactions.any { it.key == emoji && it.isChosen }
        telegramManager.toggleMessageReaction(msg.chatId, msg.id, emoji)
        val status =
            if (wasChosen) {
                "Quick reaction $emoji removed"
            } else {
                "Quick reaction $emoji added • Change in Settings"
            }
        showToast(status, false)
        AccessibilityAnnouncer.announce(window?.decorView, status)
        return true
    }

    // CODE-01 slice 51: conversation focus-zone helpers,
    // extracted into ui/ConversationFocusFlow (providers force
    // nothing early; the stubs keep call sites unchanged).
    private val conversationFocusFlow by lazy {
        ConversationFocusFlow(
            views =
                ConversationFocusViews(
                    layoutPinnedBanner = { layoutPinnedBanner },
                    btnJumpToBottom = { btnJumpToBottom },
                    btnJumpUnreadMention = { btnJumpUnreadMention },
                    btnJumpUnreadReaction = { btnJumpUnreadReaction },
                    layoutReplyEditBar = { layoutReplyEditBar },
                    btnCancelReplyEdit = { btnCancelReplyEdit },
                    btnSendMessage = { btnSendMessage },
                    etComposeInput = { etComposeInput },
                    rvMessages = { rvMessages },
                    messageAdapter = { messageAdapter },
                    btnJumpBack = { btnJumpBack },
                    topBanners =
                        ConversationTopBannerViews(
                            layoutTranslationBanner = { layoutTranslationBanner },
                            layoutSavedFilterBanner = { layoutSavedFilterBanner },
                            btnInChatSearchPrev = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchPrev },
                            btnInChatSearchNext = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchNext },
                            btnInChatSearchList = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchList },
                            btnInChatSearchClose = { screenBindingHost.current<ConversationBinding>()?.btnInChatSearchClose },
                        ),
                ),
            state =
                ConversationFocusState(
                    audioCaptureMode = { currentAudioCaptureMode() },
                    isTabView = { view -> chatListTabFilter.isTabView(view) },
                    isViewInsideDrawer = { view -> inlineBotDrawerController.isViewInsideDrawer(view) },
                    drawerFocusFromAbove = { inlineBotDrawerController.focusFromAbove() },
                    drawerFocusFromCompose = { inlineBotDrawerController.focusFromCompose() },
                    currentFocus = { currentFocus },
                    clearFocusedMessageId = { focusedMessageId = null },
                ),
            actions =
                ConversationFocusActions(
                    softkeyManager = { softkeyManager },
                    conversationRightSoftkeyLabel = { conversationRightSoftkeyLabel() },
                    handleConversationRightSoftkey = { handleConversationRightSoftkey() },
                    showAttachMenu = { chat -> showAttachMenu(chat) },
                    focusMessageAt = { position, fromDirection -> focusMessageAt(position, fromDirection) },
                    focusActiveCallOverlayIfVisible = { overlaySoftkeySync.focusTopOverlayIfVisible() },
                    focusActionBannerIfVisible = { chatActionBannerFlow.focusBannerPrimary() },
                    isChatTranslationActive = { chatId -> chatTranslationCoordinator.isChatTranslated(chatId) },
                    showTranslationOptionsMenu = { chat -> translationBannerFlow.showTranslationOptionsMenu(chat) },
                    clearAllUnreadMentions = { chat -> unreadJumpBarFlow.clearAllMentions(chat) },
                    clearAllUnreadReactions = { chat -> unreadJumpBarFlow.clearAllReactions(chat) },
                    clearSavedMessagesFilter = { chat -> savedMessagesDialogs.clearTagOrQueryFilter(chat) },
                    focusDisplayedTopBanner = { conversationBannerCoordinator.focusDisplayedTopBanner() },
                    expandTopBannerAndFocus = { conversationBannerCoordinator.expandTopBannerAndFocus() },
                    showPinnedMessagesDialog = { chat ->
                        pinnedBannerFlow.showPinnedMessagesDialog(
                            chat = chat,
                            messagesList = telegramManager.messages.value[chat.id].orEmpty(),
                        )
                    },
                ),
        )
    }

    // CODE-01 slice 52: call-overlay D-pad + list/tab focus
    // navigation, extracted into ui/FocusNavigationFlow
    // (providers force nothing early; stubs keep call sites).
    private val focusNavigationFlow by lazy {
        FocusNavigationFlow(
            views =
                FocusNavigationViews(
                    rvChats = { rvChats },
                    chatListAdapter = { chatListAdapter },
                    rvMessages = { rvMessages },
                    messageAdapter = { messageAdapter },
                    profileFocusControls = { profileFocusControls },
                    settingsFocusControls = { settingsFocusControls },
                    selectedTabView = { chatListTabFilter.findSelectedTabView() },
                    decorFindFocus = { window?.decorView?.findFocus() },
                    currentFocus = { currentFocus },
                ),
            state =
                FocusNavigationState(
                    currentScreen = { currentScreen },
                    setFocusedChatId = { focusedChatId = it },
                    setFocusedMessageId = { focusedMessageId = it },
                    currentChatTypeFilter = { currentChatTypeFilter },
                    isArchivedTabSelected = { isArchivedTabSelected },
                    isFoldersTabSelected = { isFoldersTabSelected },
                    activeFolderId = { activeFolderId },
                    setActiveFolder = { folderId, folderTitle ->
                        activeFolderId = folderId
                        activeFolderFilter = folderTitle
                    },
                    visibleChatFolders = { visibleFolders(telegramManager.chatFolders.value) },
                ),
            actions =
                FocusNavigationActions(
                    isActiveCallOverlayFocused = { isActiveCallOverlayFocused() },
                    focusCurrentScreenTopTarget = { focusCurrentScreenTopTarget(includeConnectionStatus = true) },
                    syncCurrentScreenSoftkeys = { syncCurrentScreenSoftkeys() },
                    focusActiveCallOverlayIfVisible = { focusActiveCallOverlayIfVisible() },
                    loadFolderChats = { folderId -> telegramManager.loadFolderChats(folderId) },
                    applyChatFilterAndDebounce = { filter, archivedMode, foldersMode, unreadMode ->
                        applyChatFilterAndDebounce(filter, archivedMode, foldersMode, unreadMode)
                    },
                    audioMiniPlayer =
                        AudioMiniPlayerDpadActions(
                            isFocused = { overlaySoftkeySync.isAudioMiniPlayerFocused() },
                            focusIfVisible = { overlaySoftkeySync.focusAudioMiniPlayerIfVisible() },
                            seekActiveAudio = { deltaMs ->
                                voicePlaybackFlowLazy.isInitialized() && voicePlaybackFlow.seekActivePlayback(deltaMs)
                            },
                            cycleActiveAudioSpeed = {
                                voicePlaybackFlowLazy.isInitialized() && voicePlaybackFlow.cycleActivePlaybackSpeed() != null
                            },
                            toggleActiveAudioRoute = {
                                voicePlaybackFlowLazy.isInitialized() && voicePlaybackFlow.toggleActiveVoiceOutputRoute()
                            },
                            isSingleKeyShortcutsEnabled = {
                                com.teleflip.app.input.KeypadShortcutPolicy.isEnabled(this@MainActivity)
                            },
                        ),
                ),
            isUnreadTabSelected = { isUnreadTabSelected },
        )
    }

    // CODE-01 slice 53: top-level hardware key routing, extracted
    // into ui/KeyDispatchFlow (providers force nothing early; the
    // dispatchKeyEvent override delegates).
    private val keyDispatchFlow by lazy {
        KeyDispatchFlow(
            views =
                KeyDispatchViews(
                    currentFocus = { currentFocus },
                    decorFindFocus = { window?.decorView?.findFocus() },
                    etLoginInput = { etLoginInput },
                    etRegisterFirstName = { etRegisterFirstName },
                    etRegisterLastName = { etRegisterLastName },
                    rvChats = { rvChats },
                    viewById = { id -> findViewById<View>(id) },
                ),
            state =
                KeyDispatchState(
                    currentScreen = { currentScreen },
                    activeChat = { activeChat },
                    chatListAdapter = { chatListAdapter },
                    settingsInputEngines = { settingsInputEngines },
                    loginInputEngine = { loginInputEngine },
                    registerFirstNameEngine = { registerFirstNameEngine },
                    registerLastNameEngine = { registerLastNameEngine },
                    audioCaptureMode = { currentAudioCaptureMode() },
                    softkeyManager = { softkeyManager },
                ),
            flows =
                KeyDispatchFlows(
                    telegramManager = { telegramManager },
                    inCallScreen = { inCallScreen },
                    groupVoiceChatScreen = { groupVoiceChatScreen },
                    focusNavigationFlow = { focusNavigationFlow },
                    conversationDpadFlow = { conversationDpadFlow },
                    conversationKeypadSoftkeyFlow = { conversationKeypadSoftkeyFlow },
                    conversationFocusFlow = { conversationFocusFlow },
                    overlaySoftkeySync = { overlaySoftkeySync },
                    chatListTabFilter = { chatListTabFilter },
                    chatListSelectionFlow = { chatListSelectionFlow },
                ),
            actions =
                KeyDispatchActions(
                    handlePasscodeLockKeyDown = { keyCode, event -> handlePasscodeLockKeyDown(keyCode, event) },
                    stopRecordingFlow = { chat -> stopRecordingFlow(chat) },
                    sendPendingVoiceRecording = { chat -> sendPendingVoiceRecording(chat) },
                    togglePendingVoicePlayback = { chat -> togglePendingVoicePlayback(chat) },
                    startDictationFlow = { chat -> dictationFlow.startDictationFlow(chat) },
                    showSettingsScreen = { showSettingsScreen() },
                    openConversation = { chat -> openConversation(chat) },
                    superDispatch = { event -> super.dispatchKeyEvent(event) },
                    openGlobalSearchDialog = { chatListOptionsDialogs.showSearchDialog() },
                ),
            callsScreen = { callsScreen },
            showCallsScreen = { onlyMissed -> showCallsScreen(onlyMissed) },
            notify = { text, error -> showToast(text, error) },
            handleSettingsKeypadShortcut = { digit ->
                screenBindingHost.current<SettingsBinding>()?.handleSettingsKeypadShortcut?.invoke(digit) == true
            },
        )
    }

    // CODE-01 slice 54: browser / image-browser / MCP-test
    // launchers, extracted into ui/BrowserImageMcpLaunchers
    // (providers force nothing early; stubs delegate).
    private val browserImageMcpLaunchers by lazy {
        BrowserImageMcpLaunchers(
            activity = this,
            openMediaViewer = { msg, playlist, position ->
                openMediaViewer(msg, playlist, position)
            },
            keypadTimeoutMs = { telegramManager.keypadTimeoutMs },
        )
    }

    // CODE-01 slice 55: delete-chat / refresh / logout, extracted
    // into ui/ChatDeleteRefreshFlow (providers force nothing
    // early; stubs delegate).
    private val chatDeleteRefreshFlow by lazy {
        ChatDeleteRefreshFlow(
            activity = this,
            state =
                ChatDeleteRefreshState(
                    currentScreen = { currentScreen },
                    activeChat = { activeChat },
                    telegramManager = { telegramManager },
                    pendingUndoController = { pendingUndoController },
                    chatListAdapter = { chatListAdapter },
                    messageAdapter = { messageAdapter },
                ),
            actions =
                ChatDeleteRefreshActions(
                    commitActiveInputEngines = { commitActiveInputEngines() },
                    showChatListScreen = { showChatListScreen() },
                    filterChatsForCurrentTab = { allChats ->
                        filterChatsForCurrentTab(allChats)
                    },
                    onChatListUpdated = { allChats ->
                        chatListTabFilter.updateUnreadTabBadge(allChats)
                        chatListTabFilter.updateEmptyStateText()
                        chatListSelectionFlow.pruneSelection(filterChatsForCurrentTab(allChats))
                    },
                    focusSelectedTabView = { focusSelectedTabView() },
                ),
        )
    }

    // CODE-01 slice 56: passcode-unlock continuations, extracted
    // into ui/PasscodeUnlockFlow (providers force nothing early;
    // stubs delegate).
    private val passcodeUnlockFlow by lazy {
        PasscodeUnlockFlow(
            activity = this,
            state =
                PasscodeUnlockState(
                    currentScreen = { currentScreen },
                    telegramManager = { telegramManager },
                    passcodeLockDialogs = { passcodeLockDialogs },
                    pending =
                        PasscodeUnlockPendingState(
                            pendingProxyItem = { pendingProxyItem },
                            setPendingProxyItem = { pendingProxyItem = it },
                            pendingTargetChatId = { pendingTargetChatId },
                            setPendingTargetChatId = { pendingTargetChatId = it },
                            pendingNavigationAction = { pendingNavigationAction },
                            setPendingNavigationAction = { pendingNavigationAction = it },
                            pendingOpenMissedCalls = { pendingOpenMissedCalls },
                            setPendingOpenMissedCalls = { pendingOpenMissedCalls = it },
                        ),
                    passcodeEntryLength = { passcodeEntry.length },
                ),
            actions =
                PasscodeUnlockActions(
                    updateLoginConnectionState = { status ->
                        updateLoginConnectionState(status)
                    },
                    maybeOpenPendingShare = { shareDeepLinkDialogs.maybeOpenPendingShare() },
                    maybeOpenPendingTelegramLink = {
                        shareDeepLinkDialogs.maybeOpenPendingTelegramLink()
                    },
                    openConversation = { chat -> openConversation(chat) },
                    showChatListScreen = { showChatListScreen() },
                    showLoginScreen = { state -> showLoginScreen(state) },
                    performLogout = { performLogout() },
                    attemptPasscodeUnlock = { attemptPasscodeUnlock() },
                    softkeyHandleKeyEvent = { keyCode, event ->
                        softkeyManager.handleKeyEvent(keyCode, event)
                    },
                ),
            passcodePinLength = PASSCODE_PIN_LENGTH,
            showCallsScreen = { onlyMissed -> showCallsScreen(onlyMissed) },
        )
    }

    // CODE-01 slice 57: focused/top chat + open-conversation
    // funnel, extracted into ui/OpenConversationFlow (providers
    // force nothing early; stubs delegate).
    private val openConversationFlow by lazy {
        OpenConversationFlow(
            activity = this,
            state =
                OpenConversationState(
                    currentFocus = { currentFocus },
                    rvChats = { rvChats },
                    chatListAdapter = { chatListAdapter },
                    telegramManager = { telegramManager },
                    forumTopicDialogs = { forumTopicDialogs },
                    savedMessagesDialogs = { savedMessagesDialogs },
                    directMessagesTopicDialogs = { directMessagesTopicDialogs },
                ),
            actions =
                OpenConversationActions(
                    navigateToConversation = { render -> navigateTo(Screen.CONVERSATION, render) },
                    renderConversation = { chat, targetMessageId ->
                        renderConversation(chat, targetMessageId)
                    },
                ),
        )
    }

    // CODE-01 slice 58: quick-replies / symbols / account-reset
    // dialogs, extracted into ui/SmallDialogsFlow (providers force
    // nothing early; stubs delegate).
    private val smallDialogsFlow by lazy {
        SmallDialogsFlow(
            activity = this,
            state =
                SmallDialogsState(
                    telegramManager = { telegramManager },
                    activeReplyMessage = { activeReplyMessage },
                    activeReplyQuote = { activeReplyQuote },
                    layoutSlowModeBanner = { layoutSlowModeBanner },
                ),
            actions =
                SmallDialogsActions(
                    commitActiveInputEngines = { commitActiveInputEngines() },
                    confirmPaidSend = { chat, onConfirm ->
                        paidMessageSendCoordinator.confirmAndSend(chat = chat, messageCount = 1, onConfirm = onConfirm)
                    },
                    clearReplyOrEditMode = { clearReplyOrEditMode() },
                    notify = { msg, isError -> showToast(msg, isError) },
                    showQuickAction = { chat, action ->
                        when (action) {
                            QuickActionPolicy.ACTION_STICKER -> showGifStickerPickerDialog(chat, initialIsGif = false)
                            QuickActionPolicy.ACTION_PHOTO -> showSendMediaPicker(chat, isPhoto = true)
                            QuickActionPolicy.ACTION_VIDEO -> sendOptionsDialogs.showSendVideoOrGifPicker(chat)
                            QuickActionPolicy.ACTION_FILE -> showSendMediaPicker(chat, isPhoto = false)
                            QuickActionPolicy.ACTION_VOICE -> startVoiceRecordingFlow(chat)
                        }
                    },
                ),
        )
    }

    // CODE-01 slice 59: permission-result handling, extracted into
    // ui/PermissionResultFlow (providers force nothing early; the
    // override keeps the super call and delegates).
    private val permissionResultFlow by lazy {
        PermissionResultFlow(
            activity = this,
            codes =
                PermissionResultCodes(
                    callAudio = REQ_CALL_AUDIO_PERM,
                    videoNote = REQ_VIDEO_NOTE_PERM,
                    audio = REQ_AUDIO_PERM,
                    location = REQ_LOC_PERM,
                    phone = REQ_PHONE_PERM,
                    storage = REQ_STORAGE_PERM,
                    notification = REQ_NOTIFICATION_PERM,
                    qrScanner = REQ_QR_CAMERA_PERM,
                ),
            state =
                PermissionResultState(
                    telegramManager = { telegramManager },
                    activeChat = { activeChat },
                    currentScreen = { currentScreen },
                ),
            actions =
                PermissionResultActions(
                    takePendingCallPermission = { inCallScreen.takePendingCallPermission() },
                    showToast = { msg, isError -> showToast(msg, isError) },
                    startVoiceRecording = { chat -> startVoiceRecordingFlow(chat) },
                    startVideoNote = { chat -> startVideoNoteFlow(chat) },
                    sendLocation = { chat -> locationFlow.sendLocationFlow(chat) },
                    showLoginScreen = { authState -> showLoginScreen(authState) },
                    onQrCameraPermissionResult = { granted -> contactsProfileDialogs.onQrCameraPermissionResult(granted) },
                    onGroupVoiceChatPermissionResult = { granted -> groupVoiceChatScreen.handlePermissionResult(granted) },
                ),
        )
    }

    // CODE-01 slice 60: notification intent targets, extracted
    // into ui/IntentTargetFlow (providers force nothing early;
    // pending-target fields stay here for tests).
    private val intentTargetFlow by lazy {
        IntentTargetFlow(
            activity = this,
            state =
                IntentTargetState(
                    telegramManager = { telegramManager },
                    pendingTargetChatId = { pendingTargetChatId },
                    setPendingTargetChatId = { pendingTargetChatId = it },
                    pendingOpenMissedCalls = { pendingOpenMissedCalls },
                    setPendingOpenMissedCalls = { pendingOpenMissedCalls = it },
                ),
            actions =
                IntentTargetActions(
                    handleShareIntents = { intent ->
                        shareDeepLinkDialogs.handleDeepLinkIntent(intent)
                        shareDeepLinkDialogs.handleShareIntent(intent)
                        intent?.data?.let { uri -> shareDeepLinkDialogs.handleTelegramDeepLink(uri) }
                    },
                    openConversation = { chat -> openConversation(chat) },
                    showCallsScreen = { onlyMissed -> showCallsScreen(onlyMissed = onlyMissed) },
                    showPasscodeUnlockScreen = { passcodeLockDialogs.showPasscodeUnlockScreen() },
                ),
        )
    }

    // CODE-01 slice 61: activity lifecycle bodies, extracted into
    // ui/LifecycleFlow (providers force nothing early; the
    // overrides keep their super calls and delegate).
    private val lifecycleFlow by lazy {
        LifecycleFlow(
            activity = this,
            state =
                LifecycleState(
                    telegramManager = { telegramManager },
                    currentScreen = { currentScreen },
                    activeChat = { activeChat },
                    pendingTargetMessageId = { pendingTargetMessageId },
                ),
            views =
                LifecycleViews(
                    rvChats = { rvChats },
                    chatListAdapter = { chatListAdapter },
                    focusedChatId = { focusedChatId },
                    rvMessages = { rvMessages },
                    messageAdapter = { messageAdapter },
                    focusedMessageId = { focusedMessageId },
                    etComposeInput = { etComposeInput },
                ),
            actions =
                LifecycleActions(
                    navigateTo = { target, action -> navigateTo(target, action) },
                    renderConversation = { chat, targetId -> renderConversation(chat, targetId) },
                    renderProfileScreen = { chat -> renderProfileScreen(chat) },
                    renderSettingsScreen = { renderSettingsScreen() },
                    renderCallsScreen = { callsScreen.renderCallsScreen(callsScreen.isOnlyMissedTab) },
                    renderLoginScreen = { renderLoginScreen(telegramManager.authState.value) },
                    renderChatListScreen = { renderChatListScreen() },
                    markVisibleConversationRead = { markVisibleConversationRead() },
                    ensureLiveLocationRefreshLoop = { locationFlow.ensureLiveLocationRefreshLoop() },
                ),
            focusActions =
                LifecycleFocusActions(
                    isActiveCallOverlayFocused = {
                        isActiveCallOverlayFocused() || overlaySoftkeySync.isAudioMiniPlayerFocused()
                    },
                    isTabViewFocused = { isTabViewFocused() },
                    focusChatAt = { pos -> focusChatAt(pos) },
                    restoreCallsFocus = { callsScreen.restoreFocusIfNeeded() },
                    isConversationControlFocused = { isConversationControlFocused() },
                    focusMessageAt = { pos -> focusMessageAt(pos) },
                ),
            teardown =
                LifecycleTeardown(
                    cancelLiveLocationRefresh = { locationFlow.cancelLiveLocationRefresh() },
                    unregisterReportFlushNetworkCallback = {
                        selfUpdateReportFlow.unregisterReportFlushNetworkCallback()
                    },
                    cancelMcpAssist = { mcpAssistDialogs.cancelAll() },
                    cancelJobs = {
                        screenBindingHost.swapScreenBinding(null)
                    },
                    cancelActiveVoiceOperations = { cancelActiveVoiceOperations() },
                    cancelVoiceRecorder = { voiceRecorder.cancelRecording() },
                    cancelDictationPcm = { dictationFlow.cancelPcmIfRecording() },
                    stopVoicePlayer = { voicePlayer.stop() },
                    shutdownDeviceTts = { readAloudDialogs.shutdownDeviceTts() },
                ),
            shutdown =
                LifecycleShutdown(
                    shutdownDeviceStt = {
                        if (dictationFlowLazy.isInitialized()) {
                            dictationFlow.shutdownDeviceStt()
                        }
                    },
                    cleanupInCallAudio = { inCallScreen.cleanupInCallAudio() },
                    commitPendingUndo = { pendingUndoController.commitPendingImmediately() },
                ),
        )
    }

    // CODE-01 slice 62: profile screen render, extracted into
    // ui/ProfileScreenFlow (providers force nothing early; the
    // render stub keeps call sites unchanged).
    private val profileScreenFlow by lazy {
        ProfileScreenFlow(
            activity = this,
            state =
                ProfileScreenState(
                    telegramManager = { telegramManager },
                    activeChat = { activeChat },
                    setCurrentScreen = { currentScreen = it },
                    swapScreenBinding = { screenBindingHost.swapScreenBinding(it) },
                    activeDialogCount = { activeDialogCount },
                ),
            views =
                ProfileScreenViews(
                    mainContainer = { mainContainer },
                    softkeyManager = { softkeyManager },
                ),
            actions =
                ProfileScreenActions(
                    commitActiveInputEngines = { commitActiveInputEngines() },
                    openConversation = { chat -> openConversation(chat) },
                    showChatListScreen = { showChatListScreen() },
                    rebuildProfileFocusChain = { views -> rebuildProfileFocusChain(views) },
                    updateActiveCallOverlay = { updateActiveCallOverlay() },
                    formatAutoDeleteTimer = { sec -> formatAutoDeleteTimer(sec) },
                    showSelfDestructTimerMenu = { chat -> showSelfDestructTimerMenu(chat) },
                    notify = { msg, isError -> showToast(msg, isError) },
                    openLink = { url -> featureMenus.openTelegramLink(url) },
                ),
            dialogs =
                ProfileScreenDialogs(
                    chatHistoryDialogs = { chatHistoryDialogs },
                    chatListOptionsDialogs = { chatListOptionsDialogs },
                    chatMuteBlockedUsersDialogs = { chatMuteBlockedUsersDialogs },
                    groupAdminDialogs = { groupAdminDialogs },
                    forumTopicDialogs = { forumTopicDialogs },
                    inCallScreen = { inCallScreen },
                    mediaMessageActions = { mediaMessageActions },
                    storiesDialogs = { storiesDialogs },
                ),
        )
    }

    // CODE-01 slice 63: activity create sequence, extracted into
    // ui/ActivityCreateFlow (providers force nothing early; theme
    // application and super.onCreate stay in onCreate below).
    private val activityCreateFlow by lazy {
        ActivityCreateFlow(
            activity = this,
            state =
                ActivityCreateState(
                    currentScreen = { currentScreen },
                    activeChat = { activeChat },
                    audioCaptureMode = { currentAudioCaptureMode() },
                    activeReplyMessage = { activeReplyMessage },
                    activeEditMessage = { activeEditMessage },
                    telegramManager = { telegramManager },
                    setPendingTargetChatId = { pendingTargetChatId = it },
                    setPendingOpenMissedCalls = { pendingOpenMissedCalls = it },
                    onReopenSettings = { category, focusId ->
                        showSettingsScreen(category, focusId)
                    },
                ),
            views =
                ActivityCreateViews(
                    setMainContainer = { mainContainer = it },
                    setSoftkeyManager = { softkeyManager = it },
                    setupActiveCallOverlay = { setupActiveCallOverlay() },
                    setTelegramManager = { telegramManager = it },
                    setVoiceRecorder = { voiceRecorder = it },
                    setVoicePlayer = { voicePlayer = it },
                    setLocationHelper = { locationHelper = it },
                ),
            actions =
                ActivityCreateActions(
                    cancelVoiceRecordingUI = { chat -> cancelVoiceRecordingUI(chat) },
                    clearReplyOrEditMode = { clearReplyOrEditMode() },
                    popJumpBackPosition = { popJumpBackPosition() },
                    showChatListScreen = { showChatListScreen() },
                    openConversation = { chat -> openConversation(chat) },
                    showLoginScreen = { authState -> showLoginScreen(authState) },
                    showSettingsScreen = { showSettingsScreen() },
                    observeTelegramState = { observeTelegramState() },
                    handleInitialNotificationTargets = { handleInitialNotificationTargets() },
                ),
            dialogs =
                ActivityCreateDialogs(
                    selfUpdateReportFlow = { selfUpdateReportFlow },
                    inlineBotDrawerController = { inlineBotDrawerController },
                    starsTopUpRecovery = { starsTopUpRecovery },
                    forumTopicDialogs = { forumTopicDialogs },
                    inCallScreen = { inCallScreen },
                    groupVoiceChatScreen = { groupVoiceChatScreen },
                    shareDeepLinkDialogs = { shareDeepLinkDialogs },
                    savedMessagesDialogs = { savedMessagesDialogs },
                    inChatSearchController = { inChatSearchSessionController },
                    chatListSelectionFlow = { chatListSelectionFlow },
                ),
            constants =
                ActivityCreateConstants(
                    phonePermRequestCode = REQ_PHONE_PERM,
                    notificationPermRequestCode = REQ_NOTIFICATION_PERM,
                    extraReopenSettings = EXTRA_REOPEN_SETTINGS,
                    extraReopenSettingsCategory = EXTRA_REOPEN_SETTINGS_CATEGORY,
                    extraReopenSettingsFocusId = EXTRA_REOPEN_SETTINGS_FOCUS_ID,
                ),
            handleSettingsBack = {
                screenBindingHost.current<SettingsBinding>()?.navigateSettingsBack?.invoke() == true
            },
            directMessagesTopicDialogs = { directMessagesTopicDialogs },
        )
    }

    // CODE-01 slice 65: conversation screen render.
    private val conversationRenderFlow by lazy {
        ConversationRenderFlow(
            activity = this,
            state =
                ConversationRenderState(
                    telegramManager = { telegramManager },
                    activeChat = { activeChat },
                    setActiveChat = { activeChat = it },
                    setPendingTargetMessageId = { pendingTargetMessageId = it },
                    currentScreen = { currentScreen },
                    setCurrentScreen = { currentScreen = it },
                    setFocusedMessageId = { focusedMessageId = it },
                    setInitialConversationScrollDone = { initialConversationScrollDone = it },
                    setLastAutoLoadedOldestMsgId = { lastAutoLoadedOldestMsgId = it },
                    setSessionUnreadAnchor = { lastReadId, unreadCount ->
                        sessionUnreadAnchorMessageId = lastReadId
                        sessionUnreadAnchorCount = unreadCount
                    },
                    setPendingUnreadAnchorFetch = { pendingUnreadAnchorFetch = it },
                ),
            composeState =
                ConversationRenderComposeState(
                    activeReplyMessage = { activeReplyMessage },
                    setActiveReplyMessage = {
                        activeReplyMessage = it
                        if (it == null) activeReplyQuote = null
                    },
                    activeEditMessage = { activeEditMessage },
                    setActiveEditMessage = { activeEditMessage = it },
                    draftSyncJob = { draftSyncJob },
                    setDraftSyncJob = { draftSyncJob = it },
                    audioCaptureMode = { currentAudioCaptureMode() },
                    setComposeInputEngine = { composeInputEngine = it },
                    activeReplyQuote = { activeReplyQuote },
                ),
            viewsA =
                ConversationRenderViewsA(
                    mainContainer = { mainContainer },
                    setTvConvSubtitle = {},
                    rvMessages = { rvMessages },
                    setRvMessages = {},
                    setLayoutVoiceRecording = {},
                    setLayoutCompose = {},
                    setTvRecordTimer = {},
                    setTvRecordStatus = {},
                    layoutReplyEditBar = { layoutReplyEditBar },
                ),
            viewsB =
                ConversationRenderViewsB(
                    setLayoutReplyEditBar = {},
                    setTvReplyEditPreview = {},
                    layoutPinnedBanner = { layoutPinnedBanner },
                    setLayoutPinnedBanner = {},
                    setTvPinnedBannerText = {},
                    setLayoutSlowModeBanner = {},
                    setTvSlowModeBannerText = {},
                    btnCancelReplyEdit = { btnCancelReplyEdit },
                    setBtnCancelReplyEdit = {},
                ),
            viewsC =
                ConversationRenderViewsC(
                    btnJumpToBottom = { btnJumpToBottom },
                    setBtnJumpToBottom = {},
                    messageAdapter = { messageAdapter },
                    setMessageAdapter = { messageAdapter = it },
                    etComposeInput = { etComposeInput },
                    setEtComposeInput = {},
                    btnSendMessage = { btnSendMessage },
                    setBtnSendMessage = {},
                    composeInputEngine = { composeInputEngine },
                ),
            actions =
                ConversationRenderActions(
                    commitActiveInputEngines = { commitActiveInputEngines() },
                    showProfileScreen = { showProfileScreen(it) },
                    focusMessageAt = { focusMessageAt(it) },
                    showToast = { showToast(it) },
                    dispatchOutboundMessageWithOptions = { dispatchOutboundMessageWithOptions(it) },
                    jumpToQuotedMessage = { jumpToQuotedMessage(it) },
                    popJumpBackPosition = { popJumpBackPosition() },
                    updateJumpBackUi = { updateJumpBackUi() },
                    onComposeCharCommitted = { maybeOpenMentionPickerForCompose(it) },
                    onComposeTextChanged = { start, before, count, s ->
                        if (!isApplyingMentionInsertion) {
                            mentionDraftTracker.onTextChanged(start, before, count, s)
                        }
                        if (!isApplyingCustomEmojiInsertion) {
                            customEmojiDraftTracker.onTextChanged(start, before, count, s)
                            customEmojiDraftTracker.applyHighlights(etComposeInput?.text)
                        }
                    },
                    onComposeAfterTextChanged = { chat ->
                        if (!isApplyingMentionInsertion && composeInputEngine?.hasPendingInput != true) {
                            maybeOpenMentionPickerForCompose(chat)
                        }
                    },
                    updatePaidMessageBanner = { chatId ->
                        paidMessageSendCoordinator.updateBannerAndSendButton(chatId)
                    },
                    updateChatActionBanner = { chat ->
                        chatActionBannerFlow.updateActionBanner(chat)
                    },
                    translationResolver = { msg -> chatTranslationCoordinator.resolveTranslation(msg) },
                    updateTranslationBanner = { chat -> translationBannerFlow.updateBanner(chat) },
                    onConversationScrolledForTranslation = { chat ->
                        translationBannerFlow.requestVisibleTranslationsIfActive(chat)
                    },
                    syncActivePlaybackToAdapter = { chatId, adapter ->
                        if (voicePlaybackFlowLazy.isInitialized()) {
                            voicePlaybackFlow.syncToMessageAdapter(chatId, adapter)
                        }
                    },
                    showEmojiPicker = { chat -> showEmojiPickerMenu(chat) },
                    jumpToForwardedSource = { msg -> jumpToForwardedSource(msg) },
                ),
            siblingsA =
                ConversationRenderSiblingsA(
                    conversationPresenceReadFlow = { conversationPresenceReadFlow },
                    chatFolderAppearanceDialogs = { chatFolderAppearanceDialogs },
                    slowModeResendFlow = { slowModeResendFlow },
                    replyEditComposeFlow = { replyEditComposeFlow },
                    focusedMessageSoftkeys = { focusedMessageSoftkeys },
                    mediaMessageActions = { mediaMessageActions },
                    accessibilityActions = { accessibilityActions },
                    conversationMenus = { conversationMenus },
                    pinnedBannerFlow = { pinnedBannerFlow },
                ),
            siblingsB =
                ConversationRenderSiblingsB(
                    inlineBotDrawerController = { inlineBotDrawerController },
                    smallDialogsFlow = { smallDialogsFlow },
                    conversationKeypadSoftkeyFlow = { conversationKeypadSoftkeyFlow },
                    conversationFocusFlow = { conversationFocusFlow },
                    attachMenuDialogs = { attachMenuDialogs },
                    overlaySoftkeySync = { overlaySoftkeySync },
                    starsTopUpRecovery = { starsTopUpRecovery },
                    softkeyManager = { softkeyManager },
                    swapScreenBinding = { screenBindingHost.swapScreenBinding(it) },
                    unreadJumpBarFlow = { unreadJumpBarFlow },
                    savedMessagesDialogs = { savedMessagesDialogs },
                    bannerCoordinator = { conversationBannerCoordinator },
                    inChatSearchController = { inChatSearchSessionController },
                    updateVoiceChatBanner = { chat -> updateVoiceChatBanner(chat) },
                ),
        )
    }

    // CODE-01 slice 66: Telegram-state collectors.
    private val telegramStateFlow by lazy {
        TelegramStateFlow(
            activity = this,
            stateA =
                TelegramStateStateA(
                    telegramManager = { telegramManager },
                    currentScreen = { currentScreen },
                    setPendingRegisterFirstName = { pendingRegisterFirstName = it },
                    setPendingRegisterLastName = { pendingRegisterLastName = it },
                    pendingTargetChatId = { pendingTargetChatId },
                    setPendingTargetChatId = { pendingTargetChatId = it },
                    pendingOpenMissedCalls = { pendingOpenMissedCalls },
                    setPendingOpenMissedCalls = { pendingOpenMissedCalls = it },
                    mainContainer = { mainContainer },
                ),
            stateB =
                TelegramStateStateB(
                    isFoldersTabSelected = { isFoldersTabSelected },
                    activeFolderId = { activeFolderId },
                    setActiveFolderId = { activeFolderId = it },
                    setActiveFolderFilter = { activeFolderFilter = it },
                    activeChat = { activeChat },
                    setActiveChat = { activeChat = it },
                    chatListAdapter = { chatListAdapter },
                    rvChats = { rvChats },
                    focusedChatId = { focusedChatId },
                ),
            stateC =
                TelegramStateStateC(
                    setFocusedChatId = { focusedChatId = it },
                    tabDebounceJob = { tabDebounceJob },
                    messageAdapter = { messageAdapter },
                    rvMessages = { rvMessages },
                    etComposeInput = { etComposeInput },
                    focusedMessageId = { focusedMessageId },
                    pendingTargetMessageId = { pendingTargetMessageId },
                    setPendingTargetMessageId = { pendingTargetMessageId = it },
                    initialConversationScrollDone = { initialConversationScrollDone },
                ),
            stateD =
                TelegramStateStateD(
                    setInitialConversationScrollDone = { initialConversationScrollDone = it },
                    lastAutoLoadedOldestMsgId = { lastAutoLoadedOldestMsgId },
                    setLastAutoLoadedOldestMsgId = { lastAutoLoadedOldestMsgId = it },
                    lastHandledCallId = { lastHandledCallId },
                    setLastHandledCallId = { lastHandledCallId = it },
                    sessionUnreadAnchorMessageId = { sessionUnreadAnchorMessageId },
                    sessionUnreadAnchorCount = { sessionUnreadAnchorCount },
                    pendingUnreadAnchorFetch = { pendingUnreadAnchorFetch },
                    setPendingUnreadAnchorFetch = { pendingUnreadAnchorFetch = it },
                    setFocusedMessageId = { focusedMessageId = it },
                    notificationPermRequestCode = REQ_NOTIFICATION_PERM,
                ),
            actionsA =
                TelegramStateActionsA(
                    showLoginScreen = { showLoginScreen(it) },
                    openConversation = { openConversation(it) },
                    showCallsScreen = { showCallsScreen(it) },
                    showChatListScreen = { showChatListScreen() },
                    showToast = { msg, isError -> showToast(msg, isError) },
                    updateLoginConnectionState = { updateLoginConnectionState(it) },
                    updateLoginProgressState = { updateLoginProgressState(it) },
                    loginStatusOwnedByAuthState = { loginStatusOwnedByAuthState() },
                    visibleFolders = { visibleFolders(it) },
                ),
            actionsB =
                TelegramStateActionsB(
                    renderChatFolderTabs = { view, folders -> renderChatFolderTabs(view, folders) },
                    applyChatFilterAndDebounce = { filter, archived, folders ->
                        applyChatFilterAndDebounce(filter, archived, folders)
                    },
                    startSlowModeTicker = { startSlowModeTicker(it) },
                    filterChatsForCurrentTab = { filterChatsForCurrentTab(it) },
                    isTabViewFocused = { isTabViewFocused() },
                    updatePinnedMessageBanner = { chat, list -> updatePinnedMessageBanner(chat, list) },
                    markVisibleConversationRead = { markVisibleConversationRead() },
                    updateInCallUI = { updateInCallUI(it) },
                    showInCallScreen = { showInCallScreen(it) },
                ),
            actionsC =
                TelegramStateActionsC(
                    updateActiveCallOverlay = { updateActiveCallOverlay() },
                    restoreCurrentScreenSoftkeys = { restoreCurrentScreenSoftkeys() },
                    stopVoiceIfExpired = { voicePlaybackFlow.stopIfExpired(it) },
                    onSavedMessagesFilterChanged = { chat -> refreshActiveSavedMessagesUI(chat) },
                    updatePaidMessageBanner = { chatId ->
                        paidMessageSendCoordinator.updateBannerAndSendButton(chatId)
                    },
                    onPaidMessageSendError = { err ->
                        paidMessageSendCoordinator.handlePaidMessageSendError(err)
                    },
                    onChatListUpdated = { allChats ->
                        chatListTabFilter.updateUnreadTabBadge(allChats)
                        chatListTabFilter.updateEmptyStateText()
                        chatListSelectionFlow.pruneSelection(filterChatsForCurrentTab(allChats))
                    },
                    focusSelectedTabView = { focusSelectedTabView() },
                    updateJumpToBottomButton = { chat ->
                        conversationRenderFlow.updateJumpToBottomButton(chat)
                    },
                    updateChatActionBanner = { chat ->
                        chatActionBannerFlow.updateActionBanner(chat)
                    },
                    updateTranslationBanner = { chat -> translationBannerFlow.updateBanner(chat) },
                    requestVisibleTranslationsIfActive = { chat, list ->
                        translationBannerFlow.requestVisibleTranslationsIfActive(chat, list)
                    },
                    updateUnreadJumpBar = { chat ->
                        unreadJumpBarFlow.updateUnreadJumpBar(chat)
                    },
                ),
            siblings =
                TelegramStateSiblings(
                    sessionBackupDialogs = { sessionBackupDialogs },
                    selfUpdateReportFlow = { selfUpdateReportFlow },
                    shareDeepLinkDialogs = { shareDeepLinkDialogs },
                    chatFolderTabs = { chatFolderTabs },
                    chatFolderAppearanceDialogs = { chatFolderAppearanceDialogs },
                    undoFlow = { undoFlow },
                    pendingUndoController = { pendingUndoController },
                    inCallScreen = { inCallScreen },
                    groupVoiceChatScreen = { groupVoiceChatScreen },
                    updateVoiceChatBanner = { chat -> updateVoiceChatBanner(chat) },
                ),
        )
    }

    // CODE-01 slice 64: chat-list folder cluster + shared toast,
    // extracted into ui/ChatListFolderFlow (providers force nothing
    // early; the stubs keep call sites unchanged).
    private val chatListFolderFlow by lazy {
        ChatListFolderFlow(
            activity = this,
            state =
                ChatListFolderState(
                    telegramManager = { telegramManager },
                    currentScreen = { currentScreen },
                    isFoldersTabSelected = { isFoldersTabSelected },
                    activeFolderId = { activeFolderId },
                    setActiveFolderId = { activeFolderId = it },
                    setActiveFolderFilter = { activeFolderFilter = it },
                    activeDialogCount = { activeDialogCount },
                    savedFocusView = { savedFocusView },
                    setSavedFocusView = { savedFocusView = it },
                ),
            views =
                ChatListFolderViews(
                    mainContainer = { mainContainer },
                ),
            actions =
                ChatListFolderActions(
                    renderChatFolderTabs = { rootView, folders -> renderChatFolderTabs(rootView, folders) },
                    applyChatFilterAndDebounce = { filter, archivedMode, foldersMode ->
                        applyChatFilterAndDebounce(filter, archivedMode, foldersMode)
                    },
                ),
            siblings =
                ChatListFolderSiblings(
                    pendingUndoController = { pendingUndoController },
                ),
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
                    setActiveReplyMessage = {
                        activeReplyMessage = it
                        if (it == null) activeReplyQuote = null
                    },
                    focusedChatId = { focusedChatId },
                    setFocusedChatId = { focusedChatId = it },
                ),
            views =
                ChatListRenderViews(
                    mainContainer = { mainContainer },
                    swapScreenBinding = { screenBindingHost.swapScreenBinding(it) },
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
                        this@MainActivity.cancelActiveVoiceOperations(
                            targetChat = null,
                            stopMessagePlayback = false,
                        )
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

                    override fun lockAppNow() {
                        this@MainActivity.lockAppNow()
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
                            unreadMode = isUnreadTabSelected,
                        )
                    }

                    override fun focusSelectedTabView(): Boolean = chatListTabFilter.findSelectedTabView()?.requestFocus() == true
                },
            selectionFlow = { chatListSelectionFlow },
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
            openMediaViewer = { msg, playlist, position, onOptions ->
                openMediaViewer(
                    msg = msg,
                    playlist = playlist,
                    playlistPosition = position,
                    onOptions = onOptions,
                )
            },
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

                    override fun activePasscodeLockBinding(): PasscodeLockBinding? = screenBindingHost.current()

                    override fun swapScreenBinding(binding: PasscodeLockBinding) {
                        screenBindingHost.swapScreenBinding(binding)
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
                        mentionDraftTracker.clear()
                        customEmojiDraftTracker.clear()
                        etComposeInput?.setText("")
                    }

                    override fun launchVideoPicker() {
                        videoPickerLauncher.launch(pickerIntent("video/*"))
                    }

                    override fun activeReplyMessageId(): Long = activeReplyMessage?.id ?: 0L

                    override fun clearReplyOrEditMode() {
                        this@MainActivity.clearReplyOrEditMode()
                    }
                },
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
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

    private val directMessagesTopicDialogs by lazy {
        DirectMessagesTopicDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : DirectMessagesTopicHost {
                    override fun openConversation(
                        chat: ChatModel,
                        forceConversation: Boolean,
                    ) {
                        this@MainActivity.openConversation(
                            chat,
                            forceConversation = forceConversation,
                        )
                    }

                    override fun showDirectMessagesSettings(channelChat: ChatModel) {
                        groupAdminDialogs.showDirectMessagesSettings(channelChat)
                    }
                },
        )
    }

    private val savedMessagesDialogs by lazy {
        SavedMessagesDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : SavedMessagesHost {
                    override fun openConversation(
                        chat: ChatModel,
                        forceConversation: Boolean,
                    ) {
                        this@MainActivity.openConversation(
                            chat,
                            forceConversation = forceConversation,
                        )
                    }

                    override fun refreshActiveSavedMessagesUI(chat: ChatModel) {
                        this@MainActivity.refreshActiveSavedMessagesUI(chat)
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
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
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
                },
            chatHost =
                @Suppress("TooManyFunctions")
                object : AttachChatHost {
                    override fun showBotCommands(chat: ChatModel) = showBotCommandsMenu(chat)

                    override fun showQuickReplies(chat: ChatModel) = showQuickRepliesMenu(chat)

                    override fun showMentionPicker(chat: ChatModel) = openMentionPicker(chat, initialQuery = "", trigger = null)

                    override fun showGroupMembers(chat: ChatModel) = groupAdminDialogs.showGroupMembersMenu(chat)

                    override fun showGroupInfoEdit(chat: ChatModel) = groupAdminDialogs.showGroupInfoEditMenu(chat)

                    override fun showRecentActions(chat: ChatModel) = chatEventLogDialogs.showRecentActionsMenu(chat)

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
                    savedMessagesDialogs = { savedMessagesDialogs },
                    directMessagesTopicDialogs = { directMessagesTopicDialogs },
                    openConversation = { targetChat -> openConversation(targetChat) },
                    overflowJumpActions = { conversationBannerCoordinator.overflowJumpActions() },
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

                    override fun startInChatSearchSession(
                        session: com.teleflip.app.model.InChatSearchSession,
                        navigateToCurrent: Boolean,
                    ) {
                        inChatSearchSessionController.startSession(session, navigateToCurrent = navigateToCurrent)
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
                        commitActiveInputEngines()
                        featureMenus.boosts.openForChat(chat)
                    }

                    override fun showRecentActions(chat: ChatModel) {
                        chatEventLogDialogs.showRecentActionsMenu(chat)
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

    private val chatEventLogDialogs by lazy {
        ChatEventLogDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            commitInputEngines = { commitActiveInputEngines() },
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

                    override fun requestQrCameraPermission() {
                        ActivityCompat.requestPermissions(
                            this@MainActivity,
                            com.teleflip.app.media.QrCodeScanner.requiredPermissions,
                            REQ_QR_CAMERA_PERM,
                        )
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
            openReceivedGifts = { featureMenus.starGifts.openReceivedGifts() },
            openSendStarGift = { featureMenus.starGifts.openSendGiftFlow() },
        )
    }

    // CODE-01 slice 12: forward + save-to-device menus, extracted
    // into ui/ForwardSaveDialogs (same lazy-holder pattern).
    private val forwardSaveDialogs: ForwardSaveDialogs by lazy {
        ForwardSaveDialogs(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            host =
                object : ForwardSaveHost {
                    override fun showChatPickerDialog(config: ChatPickerConfig) {
                        shareDeepLinkDialogs.showChatPickerDialog(config)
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
                        onOptions: (() -> Unit)?,
                    ): MediaViewerDialog =
                        this@MainActivity.openMediaViewer(
                            msg = msg,
                            onStepAdjacent = onStepAdjacent,
                            onOptions = onOptions,
                        )

                    override fun showChatPickerDialog(config: ChatPickerConfig) {
                        shareDeepLinkDialogs.showChatPickerDialog(config)
                    }

                    override fun openUrl(url: String) {
                        featureMenus.openTelegramLink(url)
                    }

                    override fun openLocation(
                        latitude: Double,
                        longitude: Double,
                    ) {
                        LocationHelper.openLocation(this@MainActivity, latitude, longitude)
                    }
                },
        )
    }

    // CODE-01 slice 14: chat folder + wallpaper/theme menus,
    // extracted into ui/ChatFolderAppearanceDialogs (same
    // lazy-holder pattern).
    private val chatFolderAppearanceDialogsLazy =
        lazy {
            ChatFolderAppearanceDialogs(
                activity = this,
                telegramManager = telegramManager,
                notify = { text, error -> showToast(text, error) },
                commitInputEngines = { commitActiveInputEngines() },
                host =
                    object : ChatFolderAppearanceHost {
                        override fun folderOpenerView(): View? = savedFocusView ?: currentFocus

                        override fun selectAllFolderChats() {
                            if (activeFolderId != null || activeFolderFilter != null) {
                                chatListSelectionFlow.exitSelectionMode()
                            }
                            activeFolderId = null
                            activeFolderFilter = null
                            applyChatFilterAndDebounce(null, foldersMode = true)
                        }

                        override fun selectFolder(
                            folderId: Int,
                            folderTitle: String,
                        ) {
                            if (activeFolderId != folderId) {
                                chatListSelectionFlow.exitSelectionMode()
                            }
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
    private val chatFolderAppearanceDialogs: ChatFolderAppearanceDialogs by chatFolderAppearanceDialogsLazy

    private val messageShareLauncher: MessageShareLauncher by lazy {
        MessageShareLauncher(
            activity = this,
            notify = { text, error -> showToast(text, error) },
            withDownloadedMedia = { msg, onReady, onFailure ->
                mediaMessageActions.withDownloadedMediaOrFail(msg, onFailure, onReady)
            },
        )
    }

    // CODE-01 slice 15: per-message actions menu, extracted into
    // ui/MessageOptionsDialogs (same lazy-holder pattern).
    private val messageOptionsDialogs: MessageOptionsDialogs by lazy {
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

                            override fun startQuotedReply(
                                msg: MessageModel,
                                quote: QuoteChunk,
                            ) = startReplyToMessage(msg, quote)

                            override fun jumpToQuotedMessage(quotedMessageId: Long) {
                                this@MainActivity.jumpToQuotedMessage(quotedMessageId)
                            }

                            override fun isCaptionableMedia(msg: MessageModel): Boolean = this@MainActivity.isCaptionableMedia(msg)

                            override fun startEditing(msg: MessageModel) = startEditingMessage(msg)

                            override fun startReplacingMedia(msg: MessageModel) = pickerResultHandlers.startReplacingMedia(msg)

                            override fun currentChat(): ChatModel? = activeChat

                            override fun openConversation(
                                chat: ChatModel,
                                targetMessageId: Long?,
                            ) {
                                this@MainActivity.openConversation(chat, targetMessageId = targetMessageId)
                            }
                        },
                    assist =
                        object : MessageAssistHost {
                            override fun readAloud(msg: MessageModel) = readAloudDialogs.readMessageAloud(msg)

                            override fun translate(msg: MessageModel) = mcpAssistDialogs.translateMessage(msg)

                            override fun summarize(msg: MessageModel) = mcpAssistDialogs.summarizeMessage(msg)

                            override suspend fun hasLocalPhotoFileAsync(msg: MessageModel): Boolean = mcpAssistDialogs.hasLocalPhotoFileAsync(msg)

                            override fun describeImage(msg: MessageModel) = mcpAssistDialogs.describeMessageImage(msg)
                        },
                    media =
                        object : MessageMediaHost {
                            override fun openMediaViewer(msg: MessageModel) {
                                mediaMessageActions.openChatMedia(msg)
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
                                if (voicePlaybackFlowLazy.isInitialized()) {
                                    voicePlaybackFlow.syncSpeed(speed)
                                }
                                activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                            }

                            override fun toggleVoiceOutputRoute(msg: MessageModel) {
                                voicePlaybackFlow.toggleOutputRouteForMessage(msg)
                            }

                            override fun isMediaSpoilerRevealed(messageId: Long): Boolean {
                                return messageAdapter?.isMediaSpoilerRevealed(messageId) == true
                            }

                            override fun revealMediaSpoiler(msg: MessageModel) {
                                messageAdapter?.revealMediaSpoiler(msg.id)
                                activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                            }

                            override fun openSharedStory(msg: MessageModel) {
                                storiesDialogs.openSharedStory(msg.storySenderChatId, msg.storyId, msg.senderName)
                            }
                        },
                    showChecklistMenu = { msg -> showChecklistMenu(msg) },
                ),
            openDocument = { msg -> mediaMessageActions.openDocument(msg) },
            savedMessagesDialogs = { savedMessagesDialogs },
            shareMessage = { msg -> messageShareLauncher.shareMessage(msg) },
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

                            override fun showAccounts() = accountSwitchDialogs.showAccountsDialog()

                            override fun showSettings() = showSettingsScreen()

                            override fun openBrowser() = this@MainActivity.openBrowser()

                            override fun showImageBrowser() = this@MainActivity.showImageBrowser()

                            override fun lockAppNow() = this@MainActivity.lockAppNow()
                        },
                    chat =
                        object : ChatListChatHost {
                            override fun archiveOrUnarchive(chat: ChatModel) {
                                undoFlow.archiveOrUnarchiveChatWithUndo(chat)
                            }

                            override fun showDeleteChat(chat: ChatModel) = showDeleteChatDialog(chat)

                            override fun activeChatListTarget(): ChatListTarget = chatListTabFilter.activeChatListTarget()

                            override fun isAllFoldersAggregateTab(): Boolean = chatListTabFilter.isAllFoldersAggregateTab()

                            override fun unreadChatsInActiveTab(): List<ChatModel> =
                                filterChatsForCurrentTab(telegramManager.chats.value)
                                    .filter { com.teleflip.app.ui.UnreadJumpPolicy.isUnread(it) }

                            override fun activeTabName(): String = chatListTabFilter.activeTabDisplayName()

                            override fun enterSelectionMode(initialChat: ChatModel?) {
                                chatListSelectionFlow.enterSelectionMode(initialChat)
                            }

                            override fun exitSelectionMode() {
                                chatListSelectionFlow.exitSelectionMode()
                            }

                            override fun archiveOrUnarchiveChats(chats: List<ChatModel>) {
                                undoFlow.archiveOrUnarchiveChatsWithUndo(chats)
                            }
                        },
                    showCalls = { onlyMissed -> showCallsScreen(onlyMissed) },
                    showChatDetails = { chat -> showProfileScreen(chat) },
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
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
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
    private val voicePlaybackFlowLazy: Lazy<VoicePlaybackFlow> =
        lazy {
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

                        override fun focusMessageAt(position: Int) = this@MainActivity.focusMessageAt(position)

                        override fun showToast(
                            msg: String,
                            isError: Boolean,
                        ) = this@MainActivity.showToast(msg, isError)

                        override fun openMessageContent(
                            chatId: Long,
                            messageId: Long,
                        ) = telegramManager.openMessageContent(chatId, messageId)

                        override fun messagesForChat(chatId: Long): List<MessageModel> =
                            if (::telegramManager.isInitialized) {
                                telegramManager.messages.value[chatId].orEmpty()
                            } else {
                                emptyList()
                            }

                        override fun onAudioPlaybackStateChanged(state: ActiveAudioPlaybackState?) {
                            overlaySoftkeySync.updateAudioMiniPlayerOverlay()
                        }
                    },
                views =
                    VoicePlaybackViews(
                        rvMessages = { rvMessages },
                        etComposeInput = { etComposeInput },
                        messageAdapter = { messageAdapter },
                    ),
            )
        }
    private val voicePlaybackFlow: VoicePlaybackFlow
        get() = voicePlaybackFlowLazy.value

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
            sendVoiceNote = { chatId, path, durationSeconds, waveform, replyToMessageId, isViewOnce, disableNotification, schedulingState ->
                val targetChat = activeChat?.takeIf { it.id == chatId }
                if (targetChat != null) {
                    paidMessageSendCoordinator.confirmAndSend(chat = targetChat, messageCount = 1) { paidStarCount ->
                        telegramManager.sendVoiceNote(
                            chatId,
                            path,
                            durationSeconds,
                            waveform = waveform,
                            disableNotification = disableNotification,
                            schedulingState = schedulingState,
                            replyToMessageId = replyToMessageId,
                            isViewOnce = isViewOnce,
                            paidMessageStarCount = paidStarCount,
                        )
                    }
                } else {
                    telegramManager.sendVoiceNote(
                        chatId,
                        path,
                        durationSeconds,
                        waveform = waveform,
                        disableNotification = disableNotification,
                        schedulingState = schedulingState,
                        replyToMessageId = replyToMessageId,
                        isViewOnce = isViewOnce,
                    )
                }
            },
            views =
                VoiceRecordingViews(
                    layoutCompose = { layoutCompose },
                    layoutVoiceRecording = { layoutVoiceRecording },
                    tvRecordTimer = { tvRecordTimer },
                    tvRecordStatus = { tvRecordStatus },
                    rvMessages = { rvMessages },
                    tvRecordIcon = { tvRecordIcon },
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

                    override fun activeReplyMessageId(): Long = activeReplyMessage?.id ?: 0L

                    override fun clearReplyOrEditMode() {
                        this@MainActivity.clearReplyOrEditMode()
                    }
                },
            sendOptionsDialogs = { sendOptionsDialogs },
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
            updateLoginFocusChain = { updateLoginFocusChain() },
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
                    getResendCountdownJob = { resendCountdownJob },
                    setResendCountdownJob = { resendCountdownJob = it },
                ),
            updateLoginFocusChain = { updateLoginFocusChain() },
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

    // CODE-01 slice 67: login screen render.
    private val loginRenderFlow by lazy {
        LoginRenderFlow(
            activity = this,
            stateA =
                LoginRenderStateA(
                    telegramManager = { telegramManager },
                    setCurrentScreen = { currentScreen = it },
                    mainContainer = { mainContainer },
                    softkeyManager = { softkeyManager },
                    etLoginInput = { etLoginInput },
                    setEtLoginInput = {},
                    etRegisterFirstName = { etRegisterFirstName },
                    setEtRegisterFirstName = {},
                    etRegisterLastName = { etRegisterLastName },
                ),
            stateB =
                LoginRenderStateB(
                    setEtRegisterLastName = {},
                    loginInputEngine = { loginInputEngine },
                    setLoginInputEngine = { loginInputEngine = it },
                    registerFirstNameEngine = { registerFirstNameEngine },
                    setRegisterFirstNameEngine = { registerFirstNameEngine = it },
                    registerLastNameEngine = { registerLastNameEngine },
                    setRegisterLastNameEngine = { registerLastNameEngine = it },
                    setPendingRegisterFirstName = { pendingRegisterFirstName = it },
                    setPendingRegisterLastName = { pendingRegisterLastName = it },
                ),
            stateC =
                LoginRenderStateC(
                    qrGenerationJob = { qrGenerationJob },
                    setQrGenerationJob = { qrGenerationJob = it },
                    resendCountdownJob = { resendCountdownJob },
                    loginCountryCatalog = { loginCountryCatalog },
                    selectedLoginCountry = { selectedLoginCountry },
                    swapScreenBinding = { screenBindingHost.swapScreenBinding(it) },
                ),
            actionsA =
                LoginRenderActionsA(
                    commitActiveInputEngines = { commitActiveInputEngines() },
                    showSymbolsDialog = { showSymbolsDialog(it) },
                    setupLoginCountryPicker = { btnCountry, btnUseSim, btnSubmit, tvStatus, state ->
                        setupLoginCountryPicker(btnCountry, btnUseSim, btnSubmit, tvStatus, state)
                    },
                    renderWaitCodeState = { state, livLoginInput, tvStatus, btnSubmit, btnResendCode, btnEditPhone ->
                        renderWaitCodeState(state, livLoginInput, tvStatus, btnSubmit, btnResendCode, btnEditPhone)
                    },
                    configureRegistrationLoginViews = { view, state ->
                        configureRegistrationLoginViews(view, state)
                    },
                    handleRegistrationSubmit = { livFirst, livLast, tvStatus, btnSubmit, progressLogin ->
                        handleRegistrationSubmit(livFirst, livLast, tvStatus, btnSubmit, progressLogin)
                    },
                    showToast = { msg, isError -> showToast(msg, isError) },
                    showAccountResetConfirmationDialog = { showAccountResetConfirmationDialog() },
                    updateLoginConnectionState = { updateLoginConnectionState(it) },
                ),
            actionsB =
                LoginRenderActionsB(
                    updateLoginProgressState = { updateLoginProgressState(it) },
                    showSettingsScreen = { showSettingsScreen(SettingsCategory.DEVELOPER_API) },
                    showAccountsDialog = { accountSwitchDialogs.showAccountsDialog() },
                    loginCenterSoftkeyForView = { focusedView, state, doSubmit ->
                        loginCenterSoftkeyForView(focusedView, state, doSubmit)
                    },
                    collectLoginFocusControls = { collectLoginFocusControls() },
                    isLoginControlVisible = { isLoginControlVisible(it) },
                    updateLoginFocusChain = { updateLoginFocusChain() },
                    requestSimPhonePrefill = {
                        loginCountryPhoneFlow.requestSimPhonePrefill(REQ_PHONE_PERM) { msg, isError ->
                            showToast(msg, isError)
                        }
                    },
                ),
        )
    }

    // CODE-01 slice 68: settings screen render.
    private val settingsRenderFlowLazy =
        lazy {
            SettingsRenderFlow(
                activity = this,
                stateA =
                    SettingsRenderStateA(
                        telegramManager = { telegramManager },
                        setCurrentScreen = { currentScreen = it },
                        mainContainer = { mainContainer },
                        softkeyManager = { softkeyManager },
                        swapScreenBinding = { screenBindingHost.swapScreenBinding(it) },
                        settingsCenterLabels = { SETTINGS_CENTER_LABELS },
                        extraReopenSettings = EXTRA_REOPEN_SETTINGS,
                    ),
                stateB =
                    SettingsRenderStateB(
                        bytesPerMb = BYTES_PER_MB,
                        reqPhonePerm = REQ_PHONE_PERM,
                    ),
                dialogsA =
                    SettingsRenderDialogsA(
                        featureMenus = { featureMenus },
                        contactsProfileDialogs = { contactsProfileDialogs },
                        accountSwitchDialogs = { accountSwitchDialogs },
                        chatMuteBlockedUsersDialogs = { chatMuteBlockedUsersDialogs },
                        passcodeLockDialogs = { passcodeLockDialogs },
                        voiceModelSettings = { voiceModelSettings },
                        storageSettingsDialogs = { storageSettingsDialogs },
                        downloadManagerDialogs = { downloadManagerDialogs },
                        sessionBackupDialogs = { sessionBackupDialogs },
                    ),
                dialogsB =
                    SettingsRenderDialogsB(
                        selfUpdateReportFlow = { selfUpdateReportFlow },
                    ),
                actionsA =
                    SettingsRenderActionsA(
                        commitActiveInputEngines = { commitActiveInputEngines() },
                        showChatFoldersManagerDialog = { onChanged ->
                            showChatFoldersManagerDialog(onChanged = onChanged)
                        },
                        showActiveSessionsMenu = { showActiveSessionsMenu() },
                        showToast = { msg, isError -> showToast(msg, isError) },
                        showAskQuestionDialog = { showAskQuestionDialog() },
                        showChatListScreen = { showChatListScreen() },
                        showLoginScreen = { showLoginScreen(it) },
                        showLogoutConfirmation = { onAfterLogout, onCancel ->
                            showLogoutConfirmationDialog(onAfterLogout = onAfterLogout, onCancel = onCancel)
                        },
                        updateActiveCallOverlay = { updateActiveCallOverlay() },
                    ),
                actionsB =
                    SettingsRenderActionsB(
                        rebuildProfileFocusChain = { rebuildProfileFocusChain(it) },
                        showMcpTestDialog = { showMcpTestDialog() },
                        ensureMcpControlHostRegistered = { ensureMcpControlHostRegistered() },
                    ),
            )
        }
    private val settingsRenderFlow: SettingsRenderFlow by settingsRenderFlowLazy

    private val chatActionBannerFlow by lazy {
        ChatActionBannerFlow(
            activity = this,
            telegramManager = { telegramManager },
            views =
                ChatActionBannerViews(
                    layoutActionBanner = { layoutChatActionBanner },
                    tvActionBannerText = { tvActionBannerText },
                    btnPrimary = { btnActionBannerPrimary },
                    btnSecondary = { btnActionBannerSecondary },
                    btnDismiss = { btnActionBannerDismiss },
                ),
            actions =
                ChatActionBannerActions(
                    audioCaptureMode = { currentAudioCaptureMode() },
                    softkeyManager = { softkeyManager },
                    conversationRightSoftkeyLabel = { conversationRightSoftkeyLabel() },
                    handleConversationRightSoftkey = { handleConversationRightSoftkey() },
                    clearFocusedMessageId = { focusedMessageId = null },
                    restoreFocusAfterBannerHidden = {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = true)
                    },
                    commitInputEngines = { commitActiveInputEngines() },
                    notify = { msg, isError -> showToast(msg, isError) },
                    showReportChatMenu = { chat ->
                        reportStatsDialogs.showReportChatMenu(chat, longArrayOf())
                    },
                    confirmBlockUser = { userId, name ->
                        chatMuteBlockedUsersDialogs.confirmBlockUser(userId, name)
                    },
                    showAddMemberToGroupMenu = { chat ->
                        inviteJoinDialogs.showAddMemberToGroupMenu(chat)
                    },
                ),
            onTopBannerStateChanged = { active ->
                conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.CHAT_ACTION, active)
            },
        )
    }

    private val chatTranslationCoordinatorLazy =
        lazy {
            ChatTranslationCoordinator(
                translateMessage = { chatId, messageId, language, done ->
                    telegramManager.features.translate(chatId, messageId, language, done)
                },
                getTargetLanguage = { telegramManager.translationTargetLanguage },
                setTargetLanguage = { lang -> telegramManager.translationTargetLanguage = lang },
                postToMain = { action -> runOnUiThread(action) },
                onMessageTranslated = { chatId, messageId ->
                    if (currentScreen == Screen.CONVERSATION && activeChat?.id == chatId) {
                        messageAdapter?.notifyTranslationChanged(messageId)
                    }
                },
                onChatTranslationStateChanged = { chatId ->
                    if (currentScreen == Screen.CONVERSATION && activeChat?.id == chatId) {
                        messageAdapter?.notifyAllTranslationsChanged()
                        activeChat?.let { translationBannerFlow.updateBanner(it) }
                    }
                },
                onShowToast = { msg, isError -> showToast(msg, isError) },
            )
        }
    private val chatTranslationCoordinator: ChatTranslationCoordinator by chatTranslationCoordinatorLazy

    private val translationBannerFlow: TranslationBannerFlow by lazy {
        TranslationBannerFlow(
            activity = this,
            coordinator = chatTranslationCoordinator,
            views =
                TranslationBannerViews(
                    layoutTranslationBanner = { layoutTranslationBanner },
                    tvTranslationBannerText = { tvTranslationBannerText },
                    tvTranslationBannerLang = { tvTranslationBannerLang },
                    layoutPinnedBanner = { layoutPinnedBanner },
                    rvMessages = { rvMessages },
                    messageAdapter = { messageAdapter },
                ),
            host =
                object : TranslationBannerHost {
                    override fun restoreFocusAfterBannerHidden() {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = true)
                    }

                    override fun refreshFocusedBannerSoftkeys(chat: ChatModel) {
                        conversationFocusFlow.updateTranslationBannerSoftkeys(chat)
                    }

                    override fun showToast(
                        message: String,
                        isError: Boolean,
                    ) {
                        this@MainActivity.showToast(message, isError)
                    }

                    override fun keypadTimeoutMs(): Long = telegramManager.keypadTimeoutMs
                },
            onTopBannerStateChanged = { active ->
                conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.TRANSLATION, active)
            },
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

                    override fun recordJumpBackPosition(
                        chatId: Long,
                        targetMessageId: Long,
                    ) {
                        recordJumpBackAnchor(chatId, targetMessageId)
                    }

                    override fun showToast(
                        message: String,
                        isError: Boolean,
                    ) {
                        this@MainActivity.showToast(message, isError)
                    }

                    override fun onChatPinsUpdated(chat: ChatModel) {
                        if (activeChat?.id == chat.id) {
                            activeChat = chat
                        }
                    }
                },
            onTopBannerStateChanged = { active ->
                conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.PINNED, active)
            },
        )
    }

    private val unreadJumpBarFlow by lazy {
        UnreadJumpBarFlow(
            telegramManager = telegramManager,
            views =
                UnreadJumpBarViews(
                    layoutUnreadJumpBar = { layoutUnreadJumpBar },
                    btnJumpUnreadMention = { btnJumpUnreadMention },
                    btnJumpUnreadReaction = { btnJumpUnreadReaction },
                    messageAdapter = { messageAdapter },
                ),
            host =
                object : UnreadJumpBarHost {
                    override fun isActiveConversation(chatId: Long): Boolean = currentScreen == Screen.CONVERSATION && activeChat?.id == chatId

                    override fun focusConversationMessage(messageId: Long) {
                        this@MainActivity.focusConversationMessage(messageId)
                    }

                    override fun restoreFocusAfterPillHidden() {
                        restoreFocusAfterConversationControlHidden(preferTopMessage = false)
                    }

                    override fun showToast(
                        message: String,
                        isError: Boolean,
                    ) {
                        this@MainActivity.showToast(message, isError)
                    }
                },
            onUnreadJumpCountsChanged = { mentionCount, reactionCount ->
                conversationBannerCoordinator.setUnreadJumpCounts(mentionCount, reactionCount)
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
                    showChecklistMenu = { msg -> showChecklistMenu(msg) },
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
                        mediaMessageActions.openChatMedia(msg)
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

                    override fun openSharedStory(msg: MessageModel) {
                        storiesDialogs.openSharedStory(msg.storySenderChatId, msg.storyId, msg.senderName)
                    }
                },
            audioCaptureMode = { currentAudioCaptureMode() },
        )
    }

    // CODE-01 slice 40: media message actions, extracted
    // into ui/MediaMessageActions.
    private val mediaMessageActions: MediaMessageActions by lazy {
        MediaMessageActions(
            activity = this,
            telegramManager = telegramManager,
            notify = { msg, isError -> showToast(msg, isError) },
            commitInputEngines = { commitActiveInputEngines() },
            saveMessageToDevice = { msg -> forwardSaveDialogs.saveMessageToDevice(msg) },
            requestVideoNotePermissions = {
                ActivityCompat.requestPermissions(this, VideoNoteRecorder.requiredPermissions, REQ_VIDEO_NOTE_PERM)
            },
            activeReplyMessageId = { activeReplyMessage?.id ?: 0L },
            clearReplyOrEditMode = { clearReplyOrEditMode() },
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
            isMediaSpoilerRevealed = { id -> messageAdapter?.isMediaSpoilerRevealed(id) == true },
            showChatMediaOptions = { msg, dismissViewer ->
                messageOptionsDialogs.showMediaViewerActionsMenu(msg, dismissViewer)
            },
            showChatMediaOptionsWithButtonMode = { msg, dismissViewer, isButtonMode, onToggleButtonMode ->
                messageOptionsDialogs.showMediaViewerActionsMenu(msg, dismissViewer, isButtonMode, onToggleButtonMode)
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

                    override var activeReplyQuote: QuoteChunk?
                        get() = this@MainActivity.activeReplyQuote
                        set(value) {
                            this@MainActivity.activeReplyQuote = value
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

                    override fun showLargePasteOptions(
                        charCount: Int,
                        onSendAsTxt: () -> Unit,
                        onKeepEditing: () -> Unit,
                    ) {
                        // Cancel-safe: "Keep editing" is first and
                        // focused; Back/RSK also keeps the paste.
                        OptionsMenuDialog(
                            this@MainActivity,
                            getString(R.string.large_paste_title, charCount),
                            listOf(
                                MenuOption(1, getString(R.string.large_paste_keep_editing)) {
                                    onKeepEditing()
                                },
                                MenuOption(2, getString(R.string.large_paste_send_as_txt)) {
                                    onSendAsTxt()
                                },
                            ),
                            onCancel = onKeepEditing,
                        ).show()
                    }
                },
            mentionDraftTracker = mentionDraftTracker,
            customEmojiDraftTracker = customEmojiDraftTracker,
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
            onReplyEditContextChanged = { baseText, isEditing ->
                conversationBannerCoordinator.setReplyEditState(baseText, isEditing)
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
                        if (activeFolderId != folderId) {
                            chatListSelectionFlow.exitSelectionMode()
                        }
                        activeFolderId = folderId
                        activeFolderFilter = folderTitle
                        telegramManager.loadFolderChats(folderId)
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }

                    override fun selectTab(
                        filter: ChatType?,
                        archivedMode: Boolean,
                        unreadMode: Boolean,
                    ) {
                        activeFolderId = null
                        activeFolderFilter = null
                        applyChatFilterAndDebounce(filter, archivedMode = archivedMode, unreadMode = unreadMode)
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

                    override fun deleteMessageWithUndo(msg: MessageModel) {
                        undoFlow.deleteMessageWithUndo(msg)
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

                    override fun activeChatListTarget(): ChatListTarget = chatListTabFilter.activeChatListTarget()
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
                    onInsertComposerEmoji = { emoji, customEmoji ->
                        if (customEmoji != null) {
                            insertCustomEmojiIntoCompose(customEmoji)
                        } else {
                            insertUnicodeEmojiIntoCompose(emoji)
                        }
                    },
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

                    override fun activeReplyMessageId(): Long = activeReplyMessage?.id ?: 0L

                    override fun clearReplyOrEditMode() {
                        this@MainActivity.clearReplyOrEditMode()
                    }
                },
            sendOptionsDialogs = { sendOptionsDialogs },
            starsTopUpRecovery = { starsTopUpRecovery },
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
            groupVoiceChatScreen = { groupVoiceChatScreen },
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
    private val dictationFlowLazy =
        lazy {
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
    private val dictationFlow: DictationFlow by dictationFlowLazy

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
                        albumPickerLauncher.launch(
                            pickerIntent(
                                type = "*/*",
                                allowMultiple = true,
                                mimeTypes = arrayOf("image/*", "video/*"),
                            ),
                        )
                    }

                    override fun launchReplaceMediaPicker(mimeType: String) {
                        replaceMediaPickerLauncher.launch(pickerIntent(mimeType))
                    }

                    override fun takePickerUriPermission(uri: Uri): Boolean = this@MainActivity.takePickerUriPermission(uri)

                    override fun clearReplyOrEditMode() {
                        this@MainActivity.clearReplyOrEditMode()
                    }
                },
            sendOptionsDialogs = { sendOptionsDialogs },
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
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

                            override fun clearScreenBinding() {
                                screenBindingHost.swapScreenBinding(null)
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

    private val groupVoiceChatScreen by lazy {
        GroupVoiceChatScreen(
            activity = this,
            telegramManager = telegramManager,
            notify = { text, error -> showToast(text, error) },
            softkeyManager = { softkeyManager },
            permissionRequestCode = REQ_CALL_AUDIO_PERM,
            host =
                object : GroupVoiceChatHost {
                    override fun navigateToGroupVoiceChat(render: () -> Unit) {
                        navigateTo(Screen.GROUP_VOICE_CHAT, render)
                    }

                    override fun cancelVoiceOperations(targetChat: ChatModel?) {
                        cancelActiveVoiceOperations(targetChat)
                    }

                    override fun clearScreenBinding() {
                        screenBindingHost.swapScreenBinding(null)
                    }

                    override fun mainContainer(): FrameLayout = this@MainActivity.mainContainer

                    override fun markGroupVoiceChatScreen() {
                        currentScreen = Screen.GROUP_VOICE_CHAT
                    }

                    override fun isGroupVoiceChatScreen(): Boolean = currentScreen == Screen.GROUP_VOICE_CHAT

                    override fun activeChat(): ChatModel? = this@MainActivity.activeChat

                    override fun openConversation(chat: ChatModel) {
                        this@MainActivity.openConversation(chat)
                    }

                    override fun showChatList() {
                        showChatListScreen()
                    }
                },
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
                        navigateTo(Screen.CALLS) {
                            render()
                            updateActiveCallOverlay()
                        }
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

                    override fun activeCallsBinding(): CallsBinding? = screenBindingHost.current()

                    override fun swapScreenBinding(binding: CallsBinding) {
                        screenBindingHost.swapScreenBinding(binding)
                    }
                },
            activeDialogCount = { activeDialogCount },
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
            paidMessageSendCoordinator = { paidMessageSendCoordinator },
        )
    }

    private val sdDownloadsPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val uri = data?.data
            if (result.resultCode == android.app.Activity.RESULT_OK && uri != null) {
                lifecycleScope.launch {
                    val saved =
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.teleflip.app.storage.SdPublicDownloads.persistGrant(this@MainActivity, uri, data?.flags ?: 0)
                        }
                    showToast(
                        if (saved) "SD Downloads folder granted" else "Select the Download folder on your MicroSD card. No files moved.",
                        !saved,
                    )
                }
            }
        }

    private fun launchSdDownloadsPicker() {
        showToast("Choose MicroSD card, then Download folder, and allow access", false)
        runCatching { sdDownloadsPicker.launch(com.teleflip.app.storage.SdPublicDownloads.pickerIntent()) }
            .onFailure { showToast("Cannot open SD folder picker. Check system Files app.", true) }
    }

    private val photoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResultWithOptions(
                result = result,
                ext = "jpg",
                title = "Send Photo",
                normalLabel = "📷 Send Photo",
                allowSpoiler = true,
                allowCaptionAbove = true,
                allowUncompressed = true,
                itemKind = "photo",
            ) { id, path, caption, replyId, selection ->
                val dispatchPhoto: (Long) -> Unit = { paidStarCount ->
                    if (selection.sendWithoutCompression) {
                        telegramManager.sendDocument(
                            id,
                            path,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            replyToMessageId = replyId,
                            paidMessageStarCount = paidStarCount,
                            disableContentTypeDetection = true,
                        )
                    } else {
                        telegramManager.sendPhoto(
                            id,
                            path,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            hasSpoiler = selection.hasSpoiler,
                            replyToMessageId = replyId,
                            paidMessageStarCount = paidStarCount,
                            showCaptionAboveMedia = selection.showCaptionAboveMedia,
                        )
                    }
                }
                val targetChat = activeChat?.takeIf { it.id == id }
                if (targetChat != null) {
                    paidMessageSendCoordinator.confirmAndSend(chat = targetChat, messageCount = 1, onConfirm = dispatchPhoto)
                } else {
                    dispatchPhoto(0L)
                }
            }
        }

    private val videoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResultWithOptions(
                result = result,
                ext = "mp4",
                title = "Send Video",
                normalLabel = "📹 Send Video",
                allowSpoiler = true,
                allowCaptionAbove = true,
                allowUncompressed = true,
                itemKind = "video",
            ) { id, path, caption, replyId, selection ->
                val dispatchVideo: (Long) -> Unit = { paidStarCount ->
                    if (selection.sendWithoutCompression) {
                        telegramManager.sendDocument(
                            id,
                            path,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            replyToMessageId = replyId,
                            paidMessageStarCount = paidStarCount,
                            disableContentTypeDetection = true,
                        )
                    } else {
                        telegramManager.sendVideo(
                            id,
                            path,
                            0,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            hasSpoiler = selection.hasSpoiler,
                            replyToMessageId = replyId,
                            paidMessageStarCount = paidStarCount,
                            showCaptionAboveMedia = selection.showCaptionAboveMedia,
                        )
                    }
                }
                val targetChat = activeChat?.takeIf { it.id == id }
                if (targetChat != null) {
                    paidMessageSendCoordinator.confirmAndSend(chat = targetChat, messageCount = 1, onConfirm = dispatchVideo)
                } else {
                    dispatchVideo(0L)
                }
            }
        }

    private val documentPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResultWithOptions(
                result = result,
                ext = "bin",
                title = "Send Document",
                normalLabel = "📄 Send Document",
                allowSpoiler = false,
                itemKind = "file",
            ) { id, path, caption, replyId, selection ->
                val targetChat = activeChat?.takeIf { it.id == id }
                if (targetChat != null) {
                    paidMessageSendCoordinator.confirmAndSend(chat = targetChat, messageCount = 1) { paidStarCount ->
                        telegramManager.sendDocument(
                            id,
                            path,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            replyToMessageId = replyId,
                            paidMessageStarCount = paidStarCount,
                        )
                    }
                } else {
                    telegramManager.sendDocument(
                        id,
                        path,
                        caption,
                        disableNotification = selection.disableNotification,
                        schedulingState = selection.schedulingState,
                        replyToMessageId = replyId,
                    )
                }
            }
        }

    private val stickerPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handlePickerResult(result, "webp", "") { id, path, _, replyId ->
                val targetChat = activeChat?.takeIf { it.id == id }
                if (targetChat != null) {
                    paidMessageSendCoordinator.confirmAndSend(chat = targetChat, messageCount = 1) { paidStarCount ->
                        telegramManager.sendLocalSticker(id, path, replyId, paidMessageStarCount = paidStarCount)
                    }
                } else {
                    telegramManager.sendLocalSticker(id, path, replyId)
                }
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

    private val replaceMediaPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            pickerResultHandlers.handleReplaceMediaPickerResult(result)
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
        mimeTypes: Array<String>? = null,
    ): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            this.type = type
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            if (!mimeTypes.isNullOrEmpty()) {
                putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            }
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
        set(value) {
            field = value
            if (::softkeyManager.isInitialized && ::telegramManager.isInitialized) {
                undoFlow.updateUndoBannerAndSoftkey()
            }
        }
    internal var activeChat: ChatModel? = null

    internal var pendingTargetChatId: Long = 0L
    internal var pendingOpenMissedCalls: Boolean = false
    internal var pendingProxyItem: ProxyItem? = null

    private var pendingTargetMessageId: Long? = null
    private var callDurationSec: Int = 0
    private var pendingNavigationAction: (() -> Unit)? = null
    private var lastHandledCallId: Int? = null

    internal val screenBindingHost: ScreenBindingHost =
        ScreenBindingHost(
            mainContainer = { if (::mainContainer.isInitialized) mainContainer else null },
            onBeforeUnbind = { outgoing ->
                if (outgoing is ConversationBinding) {
                    if (voicePlaybackFlowLazy.isInitialized()) {
                        voicePlaybackFlow.cancelPendingPlayback()
                    }
                    if (activeEditMessage == null && ::telegramManager.isInitialized) {
                        // A pending debounced draft sync must not fire
                        // after this exit save and overwrite it.
                        outgoing.draftSyncJob?.cancel()
                        outgoing.draftSyncJob = null
                        val currentDraft =
                            outgoing.etComposeInput
                                ?.text
                                ?.toString()
                                ?.trim()
                                .orEmpty()
                        val replyMsg = activeReplyMessage?.takeIf { it.chatId == outgoing.chatId }
                        val replyQuote = if (replyMsg != null) activeReplyQuote else null
                        // Back must never erase a draft nobody edited
                        // (Joe, Dec 31, 2026): an empty compose box at
                        // exit with an untouched restored draft keeps
                        // the saved draft instead of clearing it.
                        if (!DraftGuardPolicy.shouldPreserveDraftOnExit(
                                restoredDraft = outgoing.restoredDraftText,
                                currentText = currentDraft,
                                editedSinceRestore = outgoing.composeEditedSinceRestore,
                            )
                        ) {
                            telegramManager.saveChatDraft(
                                chatId = outgoing.chatId,
                                draftText = currentDraft,
                                replyToMessageId = replyMsg?.id ?: 0L,
                                quoteText = replyQuote?.text,
                                quotePosition = replyQuote?.position ?: 0,
                            )
                        }
                    }
                }
            },
            onClearSoftkeys = {
                if (::softkeyManager.isInitialized) {
                    softkeyManager.update()
                }
            },
        )

    internal fun lockAppNow() {
        if (!PasscodeManager.isEnabled(this)) return
        commitActiveInputEngines()
        PasscodeManager.lock()
        passcodeLockDialogs.showPasscodeUnlockScreen()
    }

    private fun navigateTo(
        targetScreen: Screen,
        action: () -> Unit,
    ) {
        cleanupLeavingScreen(targetScreen)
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

    private fun cleanupLeavingScreen(targetScreen: Screen) {
        if (currentScreen == Screen.IN_CALL && targetScreen != Screen.IN_CALL) {
            inCallScreen.cleanupInCallAudio()
        }
        val leavingInactiveGroupCall =
            currentScreen == Screen.GROUP_VOICE_CHAT && targetScreen != Screen.GROUP_VOICE_CHAT &&
                (!::telegramManager.isInitialized || !telegramManager.hasOngoingGroupCall)
        if (leavingInactiveGroupCall) {
            groupVoiceChatScreen.cleanup()
        }
        if (currentScreen == Screen.CHAT_LIST && targetScreen != Screen.CHAT_LIST) {
            chatListSelectionFlow.exitSelectionMode()
        }
        val leavingConversation =
            currentScreen == Screen.CONVERSATION && targetScreen != Screen.CONVERSATION && targetScreen != Screen.PASSCODE_LOCK
        if (leavingConversation) {
            conversationJumpBackStack.clearChat(activeChat?.id)
            inChatSearchSessionController.clearSession(restoreFocus = false, announce = false)
        }
    }

    // Chat List State (tab/filter fields live in chatListTabFilter,
    // CODE-01 slice 43; delegating properties keep call sites)
    private var currentChatTypeFilter: ChatType?
        get() = chatListTabFilter.currentChatTypeFilter
        set(value) {
            chatListTabFilter.currentChatTypeFilter = value
        }
    private var isUnreadTabSelected: Boolean
        get() = chatListTabFilter.isUnreadTabSelected
        set(value) {
            chatListTabFilter.isUnreadTabSelected = value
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
        get() = screenBindingHost.current<ChatListBinding>()?.chatListAdapter
        set(value) {
            screenBindingHost.current<ChatListBinding>()?.chatListAdapter = value
        }
    private val rvChats: RecyclerView?
        get() = screenBindingHost.current<ChatListBinding>()?.rvChats
    private var tabDebounceJob: kotlinx.coroutines.Job?
        get() = screenBindingHost.current<ChatListBinding>()?.tabDebounceJob
        set(value) {
            screenBindingHost.current<ChatListBinding>()?.tabDebounceJob = value
        }
    private var focusedChatId: Long? = null

    // Conversation State (views/adapter/engine/job live in ConversationBinding)
    private var messageAdapter: MessageAdapter?
        get() = screenBindingHost.current<ConversationBinding>()?.messageAdapter
        set(value) {
            screenBindingHost.current<ConversationBinding>()?.messageAdapter = value
        }
    private val rvMessages: RecyclerView?
        get() = screenBindingHost.current<ConversationBinding>()?.rvMessages
    private val etComposeInput: EditText?
        get() = screenBindingHost.current<ConversationBinding>()?.etComposeInput
    private var composeInputEngine: KeypadInputEngine?
        get() = screenBindingHost.current<ConversationBinding>()?.composeInputEngine
        set(value) {
            screenBindingHost.current<ConversationBinding>()?.composeInputEngine = value
        }
    private val mentionDraftTracker = MentionDraftTracker()
    private val customEmojiDraftTracker = CustomEmojiDraftTracker()
    private var isApplyingMentionInsertion = false
    private var isApplyingCustomEmojiInsertion = false
    private var activeMentionPickerDialog: MentionPickerDialog? = null
    private var draftSyncJob: Job?
        get() = screenBindingHost.current<ConversationBinding>()?.draftSyncJob
        set(value) {
            screenBindingHost.current<ConversationBinding>()?.draftSyncJob = value
        }
    private val tvConvSubtitle: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvConvSubtitle
    private var activeReplyMessage: MessageModel? = null
    private var activeReplyQuote: QuoteChunk? = null
    private var activeEditMessage: MessageModel? = null
    private val layoutReplyEditBar: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutReplyEditBar
    private val btnCancelReplyEdit: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnCancelReplyEdit
    private val btnJumpBack: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnJumpBack
    private val btnJumpToBottom: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnJumpToBottom
    private val conversationJumpBackStack = ConversationJumpBackStack()
    private val layoutUnreadJumpBar: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutUnreadJumpBar
    private val btnJumpUnreadMention: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnJumpUnreadMention
    private val btnJumpUnreadReaction: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnJumpUnreadReaction
    private val btnSendMessage: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnSendMessage
    private var focusedMessageId: Long? = null
    private var initialConversationScrollDone: Boolean = false
    private var sessionUnreadAnchorMessageId: Long = 0L
    private var sessionUnreadAnchorCount: Int = 0
    private var pendingUnreadAnchorFetch: Boolean = false
    private var lastAutoLoadedOldestMsgId: Long = 0L
    private val tvReplyEditPreview: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvReplyEditPreview
    private val layoutChatActionBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutChatActionBanner
    private val tvActionBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvActionBannerText
    private val btnActionBannerPrimary: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnActionBannerPrimary
    private val btnActionBannerSecondary: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnActionBannerSecondary
    private val btnActionBannerDismiss: Button?
        get() = screenBindingHost.current<ConversationBinding>()?.btnActionBannerDismiss
    private val layoutTranslationBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutTranslationBanner
    private val tvTranslationBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvTranslationBannerText
    private val tvTranslationBannerLang: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvTranslationBannerLang
    private val layoutPinnedBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutPinnedBanner
    private val tvPinnedBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvPinnedBannerText
    private val layoutVoiceChatBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutVoiceChatBanner
    private val tvVoiceChatBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvVoiceChatBannerText
    private val tvVoiceChatBannerAction: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvVoiceChatBannerAction

    private fun updateVoiceChatBanner(chat: ChatModel) {
        val latestChat = telegramManager.chats.value.find { it.id == chat.id } ?: chat
        val groupCallId = latestChat.videoChatGroupCallId
        val banner = layoutVoiceChatBanner
        if (groupCallId == 0 || banner == null) {
            conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.VOICE_CHAT, active = false)
            return
        }
        val summary = telegramManager.groupCallSummaries.value[groupCallId]
        if (summary == null) {
            telegramManager.groupCalls.fetchGroupCall(groupCallId)
        }
        val bannerText =
            when {
                summary != null && summary.scheduledStartDate > 0 && !summary.isActive ->
                    getString(R.string.voice_chat_banner_scheduled)
                summary != null && summary.participantCount == 1 ->
                    getString(R.string.voice_chat_banner_live_one_participant)
                summary != null && summary.participantCount > 1 ->
                    getString(R.string.voice_chat_banner_live_participants, summary.participantCount)
                else -> getString(R.string.voice_chat_banner_live_default)
            }
        tvVoiceChatBannerText?.text = bannerText
        tvVoiceChatBannerAction?.setText(R.string.voice_chat_banner_join)
        banner.setOnClickListener {
            groupVoiceChatScreen.joinGroupVoiceChat(latestChat, groupCallId)
        }
        banner.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                focusedMessageId = null
                softkeyManager.update(
                    left = getString(R.string.softkey_options),
                    center = getString(R.string.voice_chat_banner_join),
                    right = conversationRightSoftkeyLabel(),
                    onLeft = { attachMenuDialogs.showAttachMenu(latestChat) },
                    onCenter = { groupVoiceChatScreen.joinGroupVoiceChat(latestChat, groupCallId) },
                    onRight = { onBackPressedDispatcher.onBackPressed() },
                )
            }
        }
        conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.VOICE_CHAT, active = true)
    }

    private val layoutSavedFilterBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutSavedFilterBanner
    private val tvSavedFilterBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvSavedFilterBannerText
    private val layoutSlowModeBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutSlowModeBanner
    private val tvSlowModeBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvSlowModeBannerText
    private val layoutPaidMessageBanner: View?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutPaidMessageBanner
    private val tvPaidMessageBannerText: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvPaidMessageBannerText

    // Voice Recording Views (live in ConversationBinding)
    private val layoutVoiceRecording: LinearLayout?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutVoiceRecording
    private val layoutCompose: LinearLayout?
        get() = screenBindingHost.current<ConversationBinding>()?.layoutCompose
    private val tvRecordIcon: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvRecordIcon
    private val tvRecordTimer: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvRecordTimer
    private val tvRecordStatus: TextView?
        get() = screenBindingHost.current<ConversationBinding>()?.tvRecordStatus

    // Login Views/Engines/Jobs (live in LoginBinding)
    private val etLoginInput: EditText?
        get() = screenBindingHost.current<LoginBinding>()?.etLoginInput
    private var loginInputEngine: KeypadInputEngine?
        get() = screenBindingHost.current<LoginBinding>()?.loginInputEngine
        set(value) {
            screenBindingHost.current<LoginBinding>()?.loginInputEngine = value
        }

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
    private val etRegisterFirstName: EditText?
        get() = screenBindingHost.current<LoginBinding>()?.etRegisterFirstName
    private val etRegisterLastName: EditText?
        get() = screenBindingHost.current<LoginBinding>()?.etRegisterLastName
    private var registerFirstNameEngine: KeypadInputEngine?
        get() = screenBindingHost.current<LoginBinding>()?.registerFirstNameEngine
        set(value) {
            screenBindingHost.current<LoginBinding>()?.registerFirstNameEngine = value
        }
    private var registerLastNameEngine: KeypadInputEngine?
        get() = screenBindingHost.current<LoginBinding>()?.registerLastNameEngine
        set(value) {
            screenBindingHost.current<LoginBinding>()?.registerLastNameEngine = value
        }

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
    private var qrGenerationJob: Job?
        get() = screenBindingHost.current<LoginBinding>()?.qrGenerationJob
        set(value) {
            screenBindingHost.current<LoginBinding>()?.qrGenerationJob = value
        }
    private var resendCountdownJob: Job?
        get() = screenBindingHost.current<LoginBinding>()?.resendCountdownJob
        set(value) {
            screenBindingHost.current<LoginBinding>()?.resendCountdownJob = value
        }

    @VisibleForTesting
    internal var loginClockMs: () -> Long = { System.currentTimeMillis() }

    // Settings Input Engines (live in SettingsBinding)
    private val settingsInputEngines: Map<Int, KeypadInputEngine>
        get() = screenBindingHost.current<SettingsBinding>()?.settingsInputEngines ?: emptyMap()

    // Passcode Lock State — the entry stays here (not in
    // ui/PasscodeLockDialogs): NavigationInterceptorTest reaches it
    // by reflection, and the keypad router below reads it directly.
    internal var passcodeEntry: String = ""

    companion object {
        private const val REQ_CALL_AUDIO_PERM = 1015
        private const val REQ_VIDEO_NOTE_PERM = 1016
        private const val REQ_QR_CAMERA_PERM = 1017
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
        internal const val EXTRA_REOPEN_SETTINGS_CATEGORY: String = SettingsRenderFlow.EXTRA_REOPEN_SETTINGS_CATEGORY
        internal const val EXTRA_REOPEN_SETTINGS_FOCUS_ID: String = SettingsRenderFlow.EXTRA_REOPEN_SETTINGS_FOCUS_ID

        internal val SETTINGS_CENTER_LABELS: Map<Int, String> =
            mapOf(
                R.id.layout_settings_profile_card to "Edit",
                R.id.row_settings_cat_account to "Open",
                R.id.row_settings_cat_notifications to "Open",
                R.id.row_settings_cat_privacy to "Open",
                R.id.row_settings_cat_appearance to "Open",
                R.id.row_settings_cat_storage to "Open",
                R.id.row_settings_cat_backup to "Open",
                R.id.row_settings_cat_developer to "Open",
                R.id.btn_keypad_timeout to "Select",
                R.id.btn_undo_timeout to "Select",
                R.id.btn_toggle_bg_notifications to "Toggle",
                R.id.btn_notification_scopes to "Open",
                R.id.btn_sync_contacts to "Toggle",
                R.id.btn_delete_synced_contacts to "Delete",
                R.id.btn_profile_photo to "Edit",
                R.id.btn_my_qr_code to "Open",
                R.id.btn_change_phone to "Change",
                R.id.btn_accounts to "Open",
                R.id.btn_chat_folders to "Open",
                R.id.btn_star_subscriptions to "Open",
                R.id.btn_telegram_privacy to "Open",
                R.id.btn_archive_mute_non_contacts to "Toggle",
                R.id.btn_keep_unmuted_archived to "Toggle",
                R.id.btn_keep_folder_chats_archived to "Toggle",
                R.id.btn_default_auto_delete to "Select",
                R.id.btn_account_ttl to "Select",
                R.id.btn_two_step to "Open",
                R.id.btn_active_sessions to "Open",
                R.id.btn_connected_websites to "Open",
                R.id.btn_blocked_users to "Open",
                R.id.btn_passcode_lock to "Open",
                R.id.btn_proxy_settings to "Open",
                R.id.btn_mcp_settings to "Open",
                R.id.btn_mcp_control to "Open",
                R.id.btn_voice_model to "Open",
                R.id.btn_raise_to_listen to "Toggle",
                R.id.btn_storage_location to "Select",
                R.id.btn_theme to "Switch",
                R.id.btn_night_mode to "Switch",
                R.id.btn_font_size to "Switch",
                R.id.btn_reduce_motion to "Toggle",
                R.id.btn_translation_language to "Select",
                R.id.btn_quick_reaction to "Select",
                R.id.btn_link_routing to "Select",
                R.id.btn_single_key_shortcuts to "Toggle",
                R.id.btn_keypad to "Open",
                R.id.btn_auto_download to "Select",
                R.id.btn_downloads to "Open",
                R.id.btn_keep_media to "Select",
                R.id.btn_media_cache_limit to "Select",
                R.id.btn_chat_cache_size to "Select",
                R.id.btn_save_to_gallery to "Toggle",
                R.id.btn_storage_usage to "Open",
                R.id.btn_clear_cache to "Clear",
                R.id.btn_backup_session to "Back Up",
                R.id.btn_restore_session to "Restore",
                R.id.btn_check_updates to "Check",
                R.id.btn_ask_question to "Open",
                R.id.btn_telegram_faq to "Open",
                R.id.btn_send_bug_reports to "Send",
                R.id.btn_diagnostics to "Open",
                R.id.btn_save_config to "Save",
                R.id.btn_logout to "Log Out",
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
        activityCreateFlow.onCreate()
        // MCP controls (Joe, Dec 18 2026): defer host registration until
        // MCP controls are active so normal launches allocate zero MCP
        // threads or caches; re-register across Activity recreation when
        // already enabled.
        if (com.teleflip.app.mcp.control.McpControlState.isActive && com.teleflip.app.mcp.control.McpControl.enabled) {
            ensureMcpControlHostRegistered()
        }
    }

    private fun handleInitialNotificationTargets(): Boolean = intentTargetFlow.handleInitialNotificationTargets()

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentTargetFlow.handleNewIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        lifecycleFlow.onStart()
    }

    override fun onResume() {
        super.onResume()
        lifecycleFlow.onResume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        lifecycleFlow.onWindowFocusChanged(hasFocus)
    }

    override fun onStop() {
        super.onStop()
        lifecycleFlow.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (ImageCachePolicy.shouldClearOnTrim(level)) {
            if (dictationFlowLazy.isInitialized()) {
                dictationFlow.shutdownDeviceStt()
            }
            if (chatFolderAppearanceDialogsLazy.isInitialized()) {
                chatFolderAppearanceDialogs.clearWallpaperState()
            }
            if (paidMessageSendCoordinatorLazy.isInitialized()) {
                paidMessageSendCoordinator.clear()
            }
            if (chatTranslationCoordinatorLazy.isInitialized()) {
                chatTranslationCoordinator.trimMemory(level)
            }
        }
    }

    override fun onDestroy() {
        if (mcpControlHostRegistered || com.teleflip.app.mcp.control.McpControlState.isActive) {
            if (mcpControlHostRegistered) {
                com.teleflip.app.mcp.control.McpControl.unregisterHost(mcpControlHost)
                mcpControlHostRegistered = false
            }
            if (isFinishing && com.teleflip.app.mcp.control.McpControl.enabled) {
                com.teleflip.app.mcp.control.McpControl.disable()
            }
        }
        if (paidMessageSendCoordinatorLazy.isInitialized()) {
            paidMessageSendCoordinator.clear()
        }
        super.onDestroy()
        lifecycleFlow.onDestroy()
    }

    private var mcpControlHostRegistered = false

    private val mcpControlHost: com.teleflip.app.mcp.control.McpControl.Host by lazy {
        object : com.teleflip.app.mcp.control.McpControl.Host {
            override fun screenName(): String = currentScreen.name

            override fun navigate(action: String): Boolean =
                when (action) {
                    "open_chats", "back" -> {
                        showChatListScreen()
                        true
                    }
                    "open_settings" -> {
                        showSettingsScreen()
                        true
                    }
                    "open_calls" -> {
                        showCallsScreen()
                        true
                    }
                    else -> false
                }
        }
    }

    private fun ensureMcpControlHostRegistered() {
        com.teleflip.app.mcp.control.McpControl.registerHost(mcpControlHost)
        mcpControlHostRegistered = true
    }

    // CODE-01 slice 66: the Telegram-state collectors live in
    // ui/TelegramStateFlow; this delegating stub keeps the
    // call site unchanged.
    private fun observeTelegramState() {
        telegramStateFlow.observeTelegramState()
    }

    private fun commitActiveInputEngines() {
        screenBindingHost.commitActiveInputEngines()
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
        mentionDraftTracker.clear()
        customEmojiDraftTracker.clear()
        activeMentionPickerDialog?.dismiss()
        activeMentionPickerDialog = null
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
        unreadMode: Boolean = false,
    ) {
        chatListTabFilter.applyChatFilterAndDebounce(filter, archivedMode, foldersMode, unreadMode)
    }

    // CODE-01 slice 64: chat-list folder cluster + shared toast
    // live in ui/ChatListFolderFlow; stubs keep call sites unchanged.
    private fun visibleFolders(folders: List<ChatFolderModel>): List<ChatFolderModel> = chatListFolderFlow.visibleFolders(folders)

    private fun renderChatFolderTabs(
        rootView: View,
        folders: List<ChatFolderModel>,
    ) {
        chatFolderTabs.renderChatFolderTabs(rootView, folders, telegramManager.folderUnreadCounts.value)
    }

    private fun refreshVisibleFolders() {
        chatListFolderFlow.refreshVisibleFolders()
    }

    private fun scheduleFolderDeletionWithUndo(
        folderId: Int,
        folderTitle: String,
    ) {
        chatListFolderFlow.scheduleFolderDeletionWithUndo(folderId, folderTitle)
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
        chatListFolderFlow.showChatFoldersManagerDialog(startInCreateMode, initialIncludedChatId, openerView, onChanged)
    }

    private fun showToast(
        msg: String,
        isError: Boolean = false,
    ) {
        chatListFolderFlow.showToast(msg, isError)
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

    // CODE-01 slice 57: focused/top chat + open-conversation
    // funnel live in ui/OpenConversationFlow; stubs keep call
    // sites (openConversation stays test-visible).
    private fun getFocusedOrTopChat(): ChatModel? = openConversationFlow.getFocusedOrTopChat()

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
        openConversationFlow.openConversation(chat, targetMessageId, forceConversation)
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

    // CODE-01 slice 65: the conversation render lives in
    // ui/ConversationRenderFlow; this delegating stub keeps the
    // call sites and the reflection test unchanged.
    private fun renderConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    ) {
        commitActiveInputEngines()
        mentionDraftTracker.clear()
        customEmojiDraftTracker.clear()
        activeMentionPickerDialog?.dismiss()
        activeMentionPickerDialog = null
        val previousChatId = activeChat?.id
        if (previousChatId != null && previousChatId != chat.id) {
            conversationJumpBackStack.clearChat(previousChatId)
            inChatSearchSessionController.clearSession(restoreFocus = false, announce = false)
        }
        conversationRenderFlow.renderConversation(chat, targetMessageId)
    }

    private fun maybeOpenMentionPickerForCompose(chat: ChatModel) {
        if (chat.chatType != ChatType.GROUP || activeEditMessage != null) return
        if (activeMentionPickerDialog?.isShowing == true) return
        val input = etComposeInput ?: return
        if (!input.hasFocus() || composeInputEngine?.hasPendingInput == true) return
        val text = input.text ?: return
        val cursor = input.selectionEnd.coerceIn(0, text.length)
        val trigger = mentionDraftTracker.findMentionTrigger(text, cursor) ?: return
        openMentionPicker(chat, initialQuery = trigger.query, trigger = trigger)
    }

    private fun openMentionPicker(
        chat: ChatModel,
        initialQuery: String,
        trigger: MentionTrigger?,
    ) {
        if (chat.chatType != ChatType.GROUP) return
        if (activeMentionPickerDialog?.isShowing == true) return
        commitActiveInputEngines()
        val dialog =
            MentionPickerDialog(
                context = this,
                initialQuery = initialQuery,
                keypadTimeoutMs = telegramManager.keypadTimeoutMs,
                searchMembers = { query, onResult ->
                    telegramManager.searchChatMembersForMention(chat.id, query, onResult = onResult)
                },
                onMemberSelected = { member ->
                    activeMentionPickerDialog = null
                    applyMentionSelection(member, trigger)
                },
                onCancel = {
                    activeMentionPickerDialog = null
                    if (trigger != null) {
                        mentionDraftTracker.suppressTriggerAt(trigger.startIndex)
                    }
                    etComposeInput?.requestFocus()
                },
            )
        activeMentionPickerDialog = dialog
        dialog.show()
    }

    private fun applyMentionSelection(
        member: GroupMember,
        trigger: MentionTrigger?,
    ) {
        val input = etComposeInput ?: return
        val currentText = input.text?.toString().orEmpty()
        val cursor = input.selectionEnd.coerceIn(0, currentText.length)
        val insertion = mentionDraftTracker.insertMention(currentText, cursor, member, trigger)
        isApplyingMentionInsertion = true
        isApplyingCustomEmojiInsertion = true
        try {
            customEmojiDraftTracker.onTextChanged(
                start = insertion.replaceStart,
                deletedCount = insertion.replaceEnd - insertion.replaceStart,
                insertedCount = insertion.insertedText.length,
                currentText = insertion.newText,
            )
            input.setText(insertion.newText)
            customEmojiDraftTracker.applyHighlights(input.text)
            input.setSelection(insertion.newCursor.coerceIn(0, insertion.newText.length))
        } finally {
            isApplyingCustomEmojiInsertion = false
            isApplyingMentionInsertion = false
        }
        input.requestFocus()
    }

    private fun insertUnicodeEmojiIntoCompose(emoji: String) {
        if (emoji.isBlank()) return
        val input = etComposeInput ?: return
        val engine = composeInputEngine
        if (engine != null) {
            engine.insertSymbol(emoji)
        } else {
            val editable = input.text ?: return
            val cursor = input.selectionEnd.coerceIn(0, editable.length)
            editable.insert(cursor, emoji)
            input.setSelection((cursor + emoji.length).coerceIn(0, editable.length))
        }
        input.requestFocus()
    }

    private fun insertCustomEmojiIntoCompose(item: StickerItem) {
        val input = etComposeInput ?: return
        commitActiveInputEngines()
        val currentText = input.text?.toString().orEmpty()
        val cursor = input.selectionEnd.coerceIn(0, currentText.length)
        val insertion =
            customEmojiDraftTracker.insertCustomEmoji(
                currentText = currentText,
                cursor = cursor,
                fallbackEmoji = item.emoji,
                customEmojiId = item.customEmojiId,
            )
        isApplyingCustomEmojiInsertion = true
        isApplyingMentionInsertion = true
        try {
            mentionDraftTracker.onTextChanged(
                start = insertion.replaceStart,
                deletedCount = insertion.replaceEnd - insertion.replaceStart,
                insertedCount = insertion.insertedText.length,
                currentText = insertion.newText,
            )
            input.setText(insertion.newText)
            customEmojiDraftTracker.applyHighlights(input.text)
            input.setSelection(insertion.newCursor.coerceIn(0, insertion.newText.length))
        } finally {
            isApplyingMentionInsertion = false
            isApplyingCustomEmojiInsertion = false
        }
        input.requestFocus()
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
        onOptions: (() -> Unit)? = null,
    ): MediaViewerDialog = mediaMessageActions.openMediaViewer(msg, playlist, playlistPosition, onStepAdjacent, onOptions)

    private fun showPollVoteMenu(msg: MessageModel) {
        mediaMessageActions.showPollVoteMenu(msg)
    }

    private fun showChecklistMenu(msg: MessageModel) {
        mediaMessageActions.showChecklistMenu(msg)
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
    internal fun startVoiceRecordingFlow(chat: ChatModel): Unit = voiceRecordingFlow.startVoiceRecordingFlow(chat)

    internal fun toggleVoiceRecordingPause(chat: ChatModel): Unit = voiceRecordingFlow.toggleVoiceRecordingPause(chat)

    internal fun stopVoiceRecordingForReview(chat: ChatModel): Unit = voiceRecordingFlow.stopVoiceRecordingForReview(chat)

    internal fun togglePendingVoicePlayback(chat: ChatModel): Unit = voiceRecordingFlow.togglePendingVoicePlayback(chat)

    internal fun sendPendingVoiceRecording(chat: ChatModel): Unit = voiceRecordingFlow.sendPendingVoiceRecording(chat)

    internal fun discardPendingVoiceRecording(
        chat: ChatModel,
        showDiscardToast: Boolean = true,
    ): Unit = voiceRecordingFlow.discardPendingVoiceRecording(chat, showDiscardToast)

    internal fun cancelActiveVoiceOperations(
        targetChat: ChatModel? = activeChat,
        stopMessagePlayback: Boolean = true,
    ): Unit = voiceRecordingFlow.cancelActiveVoiceOperations(targetChat, stopMessagePlayback)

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

    private fun startReplyToMessage(
        msg: MessageModel,
        quote: QuoteChunk,
    ) {
        replyEditComposeFlow.startReplyToMessage(msg, quote)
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
        // Opening a chat must never send its restored draft (Joe,
        // Dec 31, 2026): the first send attempt with the draft
        // unchanged is the opening press, not a deliberate Send.
        val binding = screenBindingHost.current<ConversationBinding>()
        if (binding != null &&
            binding.chatId == chat.id &&
            DraftGuardPolicy.shouldBlockSendOnOpen(
                restoredDraft = binding.restoredDraftText,
                currentText = etComposeInput?.text?.toString().orEmpty(),
                guardArmed = binding.draftSendGuardArmed,
            )
        ) {
            binding.draftSendGuardArmed = false
            showToast("Draft restored - press Send again to send it", false)
            return
        }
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

    // CODE-01 slice 55: delete-chat / refresh / logout live in
    // ui/ChatDeleteRefreshFlow; stubs delegate.
    private fun showDeleteChatDialog(chat: ChatModel): Unit = chatDeleteRefreshFlow.showDeleteChatDialog(chat)

    private fun refreshVisibleChats(): Unit = chatDeleteRefreshFlow.refreshVisibleChats()

    private fun refreshVisibleConversationMessages(chatId: Long): Unit = chatDeleteRefreshFlow.refreshVisibleConversationMessages(chatId)

    private fun showLogoutConfirmationDialog(
        onAfterLogout: () -> Unit = {},
        onCancel: (() -> Unit)? = null,
    ): Unit = chatDeleteRefreshFlow.showLogoutConfirmationDialog(onAfterLogout, onCancel)

    private fun performLogout(): Unit = chatDeleteRefreshFlow.performLogout()

    // MainActivitySessionsTest reaches this by reflection; the menu
    // itself lives in ui/ContactsProfileDialogs (CODE-01 slice 9).
    private fun showActiveSessionsMenu() {
        contactsProfileDialogs.showActiveSessionsMenu()
    }

    private fun showConnectedWebsitesMenu() {
        contactsProfileDialogs.showConnectedWebsitesMenu()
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

    // CODE-01 slice 56: passcode-unlock continuations live in
    // ui/PasscodeUnlockFlow; stubs delegate.
    private fun handlePasscodeUnlocked(): Unit = passcodeUnlockFlow.handlePasscodeUnlocked()

    private fun showMainOrLogin(): Unit = passcodeUnlockFlow.showMainOrLogin()

    private fun handlePasscodeReset(): Unit = passcodeUnlockFlow.handlePasscodeReset()

    private fun handlePasscodeLockKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = passcodeUnlockFlow.handlePasscodeLockKeyDown(keyCode, event)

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

    internal fun showEmojiPickerMenu(chat: ChatModel): Unit = conversationMenus.showEmojiPickerMenu(chat)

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

    private fun showQuickRepliesMenu(chat: ChatModel) = smallDialogsFlow.showQuickRepliesMenu(chat)

    private fun showSymbolsDialog(onSelected: (String) -> Unit) = smallDialogsFlow.showSymbolsDialog(onSelected = onSelected)

    // =========================================================================
    // SCREEN 3: LOGIN
    // =========================================================================
    private fun showLoginScreen(state: AuthState) {
        navigateTo(Screen.LOGIN) {
            renderLoginScreen(state)
        }
    }

    // CODE-01 slice 67: the login screen render lives in
    // ui/LoginRenderFlow; this delegating stub keeps the
    // call sites unchanged.
    private fun renderLoginScreen(state: AuthState) {
        loginRenderFlow.renderLoginScreen(state)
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

    private fun showAccountResetConfirmationDialog() = smallDialogsFlow.showAccountResetConfirmationDialog()

    private fun getDevicePhoneNumber(): String? = devicePhoneHelpers.getDevicePhoneNumber()

    // =========================================================================
    // SCREEN 4: SETTINGS & CONFIGURATION
    // =========================================================================
    // CODE-01 slice 54: browser / image-browser / MCP-test
    // launchers live in ui/BrowserImageMcpLaunchers; stubs delegate.
    private fun openBrowser(
        url: String? = null,
        miniApp: Boolean = false,
    ): Unit = browserImageMcpLaunchers.openBrowser(url, miniApp)

    private fun showImageBrowser(): Unit = browserImageMcpLaunchers.showImageBrowser()

    private fun showMcpTestDialog(): Unit = browserImageMcpLaunchers.showMcpTestDialog()

    private fun showSettingsScreen() {
        showSettingsScreen(initialCategory = null, initialFocusViewId = null)
    }

    private fun showSettingsScreen(
        initialCategory: SettingsCategory?,
        initialFocusViewId: Int? = null,
    ) {
        navigateTo(Screen.SETTINGS) {
            settingsRenderFlow.renderSettingsScreen(initialCategory, initialFocusViewId)
        }
    }

    // CODE-01 slice 68: settings screen render lives in
    // ui/SettingsRenderFlow; this delegating stub keeps the
    // call sites and the reflection test unchanged.
    private fun renderSettingsScreen() {
        settingsRenderFlow.renderSettingsScreen()
    }

    // CODE-01 slice 42: ask-question dialog lives in
    // ui/AskQuestionDialog; this delegating stub keeps the call site.
    private fun showAskQuestionDialog() = askQuestionDialog.showAskQuestionDialog()

    // CODE-01 slice 23: in-call screen core lives in
    // ui/InCallScreen; these delegating stubs stay because
    // InCallFocusAndNavigationTest reaches them by reflection.
    private fun showInCallScreen(call: ActiveCall) = inCallScreen.showInCallScreen(call)

    private fun updateInCallUI(call: ActiveCall) = inCallScreen.updateInCallUI(call)

    private val settingsSoftkeyUpdater: ((View?) -> Unit)?
        get() = screenBindingHost.current<SettingsBinding>()?.settingsSoftkeyUpdater
    private val settingsFocusControls: List<View>
        get() = screenBindingHost.current<SettingsBinding>()?.settingsFocusControls ?: emptyList()
    private val profileSoftkeyUpdater: ((View?) -> Unit)?
        get() = screenBindingHost.current<ProfileBinding>()?.profileSoftkeyUpdater
    private val profileFocusControls: List<View>
        get() = screenBindingHost.current<ProfileBinding>()?.profileFocusControls ?: emptyList()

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

    private fun focusCurrentScreenTopTarget(includeConnectionStatus: Boolean = false) {
        overlaySoftkeySync.focusCurrentScreenTopTarget(includeConnectionStatus)
    }

    private fun focusConversationTopTarget(): Unit = overlaySoftkeySync.focusConversationTopTarget()

    private fun updateActiveCallOverlay(): Unit = overlaySoftkeySync.updateActiveCallOverlay()

    private fun restoreCurrentScreenSoftkeys(): Unit = overlaySoftkeySync.restoreCurrentScreenSoftkeys()

    private fun navigateToActiveAudioMessage(state: ActiveAudioPlaybackState) {
        if (currentScreen == Screen.CONVERSATION && activeChat?.id == state.chatId) {
            val pos = messageAdapter?.getPositionForMessageId(state.messageId) ?: -1
            if (pos >= 0) {
                focusMessageAt(pos)
                return
            }
            if (jumpToQuotedMessage(state.messageId)) {
                return
            }
        }
        val existing = telegramManager.chats.value.firstOrNull { it.id == state.chatId }
        val targetChat =
            existing ?: ChatModel(
                id = state.chatId,
                title = state.chatTitle,
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = state.chatTitle.take(2).uppercase().ifBlank { "TG" },
            )
        openConversation(targetChat, targetMessageId = state.messageId, forceConversation = true)
    }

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
        val audioMiniVisible = overlaySoftkeySync.isAudioMiniPlayerVisible()
        val overlayVisible = isActiveCallOverlayVisible()
        for (i in visibleViews.indices) {
            val curr = visibleViews[i]
            val prev = visibleViews.getOrNull(i - 1)
            val next = visibleViews.getOrNull(i + 1)
            curr.nextFocusUpId =
                when {
                    prev != null -> prev.id
                    audioMiniVisible -> R.id.layout_audio_mini_player
                    overlayVisible -> R.id.layout_active_call_overlay
                    else -> curr.id
                }
            curr.nextFocusDownId = next?.id ?: curr.id
        }
    }

    // CODE-01 slice 62: profile screen render lives in
    // ui/ProfileScreenFlow; stub keeps call sites (incl.
    // reflection tests) unchanged.
    private fun renderProfileScreen(chat: ChatModel) {
        profileScreenFlow.renderProfileScreen(chat)
    }

    // =========================================================================
    // HARDWARE KEYPAD & D-PAD EVENT ROUTING
    // =========================================================================
    // CODE-01 slice 53: hardware key routing lives in
    // ui/KeyDispatchFlow; this override delegates.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = keyDispatchFlow.dispatchKeyEvent(event)

    private fun handleConversationKeypadEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = conversationKeypadSoftkeyFlow.handleConversationKeypadEvent(keyCode, event)

    private fun conversationRightSoftkeyLabel(): String = conversationKeypadSoftkeyFlow.conversationRightSoftkeyLabel()

    private fun handleConversationRightSoftkey() {
        conversationKeypadSoftkeyFlow.handleConversationRightSoftkey()
    }

    private fun updateComposeSoftkeys(chat: ChatModel) {
        conversationKeypadSoftkeyFlow.updateComposeSoftkeys(chat)
    }

    private fun updateSoftkeysForInlineControl(
        msg: MessageModel,
        controlId: Int,
    ) {
        conversationKeypadSoftkeyFlow.updateSoftkeysForInlineControl(msg, controlId)
    }

    private fun isCenterClickableView(view: View): Boolean = conversationFocusFlow.isCenterClickableView(view)

    private fun isConversationControlFocused(view: View? = currentFocus): Boolean = conversationFocusFlow.isConversationControlFocused(view)

    private fun bindConversationControlFocusListeners(chat: ChatModel) {
        conversationFocusFlow.bindConversationControlFocusListeners(chat)
    }

    private fun restoreFocusAfterConversationControlHidden(preferTopMessage: Boolean) {
        conversationFocusFlow.restoreFocusAfterConversationControlHidden(preferTopMessage)
    }

    private fun currentJumpAnchorMessageId(): Long? {
        focusedMessageId?.takeIf { it > 0L }?.let { return it }
        val adapter = messageAdapter ?: return null
        val rv = rvMessages
        val focusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
        val focusedPos = focusedVh?.adapterPosition?.takeIf { it in 0 until adapter.itemCount }
        if (focusedPos != null) {
            return adapter.getItemAt(focusedPos)?.id
        }
        val lm = rv?.layoutManager as? LinearLayoutManager
        val lastVisible = lm?.findLastVisibleItemPosition() ?: RecyclerView.NO_POSITION
        if (lastVisible in 0 until adapter.itemCount) {
            return adapter.getItemAt(lastVisible)?.id
        }
        return if (adapter.itemCount > 0) adapter.getItemAt(adapter.itemCount - 1)?.id else null
    }

    private fun recordJumpBackAnchor(
        chatId: Long,
        targetMessageId: Long,
    ): Long? {
        val anchorId = currentJumpAnchorMessageId() ?: return null
        val pushed = conversationJumpBackStack.push(chatId, anchorId, targetMessageId)
        if (pushed) {
            updateJumpBackUi()
            return anchorId
        }
        return null
    }

    private fun updateJumpBackUi() {
        val hasEntries = conversationJumpBackStack.hasEntries(activeChat?.id)
        conversationBannerCoordinator.setJumpBackActive(hasEntries)
        if (currentScreen == Screen.CONVERSATION &&
            currentAudioCaptureMode() == AudioCaptureMode.NONE &&
            ::softkeyManager.isInitialized
        ) {
            softkeyManager.updateRightLabel(conversationRightSoftkeyLabel())
        }
    }

    private fun popJumpBackPosition(): Boolean {
        val chat = activeChat ?: return false
        val targetId = conversationJumpBackStack.pop(chat.id) ?: return false
        updateJumpBackUi()
        val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
        if (pos >= 0) {
            rvMessages?.smoothScrollToPosition(pos)
            focusMessageAt(pos)
            return true
        }
        pendingTargetMessageId = targetId
        telegramManager.jumpToMessage(chat.id, targetId) { found ->
            if (!found) {
                if (pendingTargetMessageId == targetId) {
                    pendingTargetMessageId = null
                }
                if (activeChat?.id == chat.id && currentScreen == Screen.CONVERSATION) {
                    showToast("Previous message not found")
                }
            }
        }
        return true
    }

    private fun jumpToForwardedSource(msg: MessageModel) {
        com.teleflip.app.ui.navigateToForwardSource(
            msg = msg,
            telegramManager = telegramManager,
            openConversation = { chat, targetMessageId ->
                openConversation(chat, targetMessageId = targetMessageId)
            },
            notify = { text, isError -> showToast(text, isError) },
        )
    }

    private fun jumpToQuotedMessage(quotedMessageId: Long): Boolean {
        if (quotedMessageId == 0L) return false
        val chat = activeChat
        val pos = messageAdapter?.getPositionForMessageId(quotedMessageId) ?: -1
        if (pos >= 0) {
            if (chat != null) {
                recordJumpBackAnchor(chat.id, quotedMessageId)
            }
            rvMessages?.smoothScrollToPosition(pos)
            focusMessageAt(pos)
            return true
        }
        if (chat == null) {
            showToast("Quoted message not found")
            return false
        }
        val pushedAnchorId = recordJumpBackAnchor(chat.id, quotedMessageId)
        pendingTargetMessageId = quotedMessageId
        var failedImmediately = false
        telegramManager.jumpToMessage(chat.id, quotedMessageId) { found ->
            if (!found) {
                failedImmediately = true
                if (pendingTargetMessageId == quotedMessageId) {
                    pendingTargetMessageId = null
                }
                if (pushedAnchorId != null) {
                    conversationJumpBackStack.rollback(chat.id, pushedAnchorId)
                }
                if (activeChat?.id == chat.id && currentScreen == Screen.CONVERSATION) {
                    updateJumpBackUi()
                    showToast("Quoted message not found")
                }
            }
        }
        return !failedImmediately
    }

    private fun isViewVisible(view: View?): Boolean = conversationFocusFlow.isViewVisible(view)

    private fun refreshActiveSavedMessagesUI(chat: ChatModel) {
        if (currentScreen != Screen.CONVERSATION || activeChat?.id != chat.id) return
        tvConvSubtitle?.text = conversationPresenceReadFlow.conversationHeaderSubtitle(chat)
        val bannerText = SavedMessagesPolicy.filterBannerText(telegramManager.activeSavedMessagesFilter.value)
        if (bannerText != null) {
            tvSavedFilterBannerText?.text = bannerText
        }
        conversationBannerCoordinator.setTopBannerActive(TopBannerSlot.SAVED_FILTER, bannerText != null)
    }

    private fun requestOlderMessagesFromTop() {
        activeChat?.let { c ->
            val msgs = visibleTopicMessages(c, telegramManager.messages.value[c.id] ?: emptyList())
            if (msgs.isNotEmpty()) {
                val isSavedScoped =
                    (c.isSavedMessages || telegramManager.isSavedMessagesChat(c.id)) &&
                        telegramManager.activeSavedMessagesFilter.value.isActive
                if (isSavedScoped) {
                    telegramManager.loadOlderSavedMessagesScoped(msgs.first().id)
                } else {
                    telegramManager.loadMessages(c.id, fromMessageId = msgs.first().id)
                }
            }
        }
    }

    private fun focusConversationZoneBelowMessages(): Boolean = conversationFocusFlow.focusConversationZoneBelowMessages()

    private fun focusConversationZoneAboveCompose(
        count: Int,
        includeReplyEditBar: Boolean,
        includeJumpToBottom: Boolean,
        includeInlineDrawer: Boolean = false,
        includeUnreadJumpBar: Boolean = includeJumpToBottom,
    ): Boolean =
        conversationFocusFlow.focusConversationZoneAboveCompose(
            count,
            includeReplyEditBar,
            includeJumpToBottom,
            includeInlineDrawer,
            includeUnreadJumpBar,
        )

    private fun handleConversationDpadKey(keyCode: Int): Boolean = conversationDpadFlow.handleConversationDpadKey(keyCode)

    private fun handleCallOverlayDpad(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = focusNavigationFlow.handleCallOverlayDpad(keyCode, event)

    private fun handleTopControlUpToCallOverlay(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = focusNavigationFlow.handleTopControlUpToCallOverlay(keyCode, event)

    private fun focusSelectedTabView() {
        focusNavigationFlow.focusSelectedTabView()
    }

    private fun focusChatAt(position: Int) {
        focusNavigationFlow.focusChatAt(position)
    }

    private fun focusMessageAt(
        position: Int,
        fromDirection: Int = 0,
    ) {
        focusNavigationFlow.focusMessageAt(position, fromDirection)
    }

    private fun cycleTabs(direction: Int) {
        focusNavigationFlow.cycleTabs(direction)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissionResultFlow.onRequestPermissionsResult(requestCode, grantResults, permissions)
    }
}
