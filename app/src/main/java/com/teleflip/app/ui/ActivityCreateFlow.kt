package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicRecallPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SavedMessagesRecallPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.NotificationPermission
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the create flow reads/writes. */
class ActivityCreateState(
    val currentScreen: () -> Screen,
    val activeChat: () -> ChatModel?,
    val audioCaptureMode: () -> AudioCaptureMode,
    val activeReplyMessage: () -> MessageModel?,
    val activeEditMessage: () -> MessageModel?,
    val telegramManager: () -> TelegramManager,
    val setPendingTargetChatId: (Long) -> Unit,
    val setPendingOpenMissedCalls: (Boolean) -> Unit,
    val onReopenSettings: ((SettingsCategory?, Int?) -> Unit)? = null,
)

/** MainActivity views/managers the create flow initialises. */
class ActivityCreateViews(
    val setMainContainer: (FrameLayout) -> Unit,
    val setSoftkeyManager: (SoftkeyManager) -> Unit,
    val setupActiveCallOverlay: () -> Unit,
    val setTelegramManager: (TelegramManager) -> Unit,
    val setVoiceRecorder: (VoiceRecorder) -> Unit,
    val setVoicePlayer: (VoicePlayer) -> Unit,
    val setLocationHelper: (LocationHelper) -> Unit,
)

/** MainActivity actions the create flow calls back into. */
class ActivityCreateActions(
    val cancelVoiceRecordingUI: (ChatModel) -> Unit,
    val clearReplyOrEditMode: () -> Unit,
    val popJumpBackPosition: () -> Boolean = { false },
    val showChatListScreen: () -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val showLoginScreen: (AuthState) -> Unit,
    val showSettingsScreen: () -> Unit,
    val observeTelegramState: () -> Unit,
    val handleInitialNotificationTargets: () -> Boolean,
)

/** Sibling flows the create flow touches. */
class ActivityCreateDialogs(
    val selfUpdateReportFlow: () -> SelfUpdateReportFlow,
    val inlineBotDrawerController: () -> InlineBotDrawerController,
    val starsTopUpRecovery: () -> StarsTopUpRecoveryCoordinator,
    val forumTopicDialogs: () -> ForumTopicDialogs,
    val inCallScreen: () -> InCallScreen,
    val shareDeepLinkDialogs: () -> ShareDeepLinkDialogs,
    val savedMessagesDialogs: () -> SavedMessagesDialogs? = { null },
    val chatListSelectionFlow: () -> ChatListSelectionFlow? = { null },
)

/** MainActivity request-code / intent-extra constants. */
class ActivityCreateConstants(
    val phonePermRequestCode: Int,
    val notificationPermRequestCode: Int,
    val extraReopenSettings: String,
    val extraReopenSettingsCategory: String = SettingsRenderFlow.EXTRA_REOPEN_SETTINGS_CATEGORY,
    val extraReopenSettingsFocusId: String = SettingsRenderFlow.EXTRA_REOPEN_SETTINGS_FOCUS_ID,
)

/**
 * Activity create sequence verbatim (content view, permission
 * asks, softkey bar, Back callback, manager init, intent
 * handling). Extracted from `MainActivity` (CODE-01 slice 63);
 * theme application and `super.onCreate` stay there, in that
 * order, and live state/views/sibling flows arrive as providers
 * so constructing this holder forces nothing early — in
 * particular nothing that captures `telegramManager` before
 * the create sequence assigns it.
 */
class ActivityCreateFlow(
    private val activity: AppCompatActivity,
    private val state: ActivityCreateState,
    private val views: ActivityCreateViews,
    private val actions: ActivityCreateActions,
    private val dialogs: ActivityCreateDialogs,
    private val constants: ActivityCreateConstants,
    private val handleSettingsBack: () -> Boolean = { false },
) {
    fun onCreate() {
        setupContentPermissionsAndViews()
        registerBackCallback()
        initManagersAndHandleIntents()
    }

    private fun setupContentPermissionsAndViews() {
        activity.setContentView(R.layout.activity_main)
        EdgeToEdge.apply(activity)

        // Crash-report port (P-01): the handler already installed
        // in TeleFlipApp.onCreate; this second init re-attaches
        // the log file / queue and does not re-wrap the handler.
        dialogs.selfUpdateReportFlow().initCrashReporter()
        dialogs.selfUpdateReportFlow().registerReportFlushNetworkCallback()

        val phonePerms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_CONTACTS)
        }
        if (phonePerms.isNotEmpty()) {
            ActivityCompat.requestPermissions(activity, phonePerms.toTypedArray(), constants.phonePermRequestCode)
        }
        // MAN-01: POST_NOTIFICATIONS is a runtime permission from API 33;
        // without asking, message alerts stay silently off on newer phones.
        // Below API 33 it is auto-granted, so the gate skips the request.
        if (NotificationPermission.shouldRequest(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            )
        ) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), constants.notificationPermRequestCode)
        }

        views.setMainContainer(activity.findViewById(R.id.main_container))

        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val tvLsk = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRsk = activity.findViewById<TextView>(R.id.tv_softkey_right)
        views.setSoftkeyManager(SoftkeyManager(softkeyBar, tvLsk, tvCenter, tvRsk))
        views.setupActiveCallOverlay()
    }

    private fun registerBackCallback() {
        activity.onBackPressedDispatcher.addCallback(
            activity,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (state.audioCaptureMode() != AudioCaptureMode.NONE) {
                        state.activeChat()?.let { actions.cancelVoiceRecordingUI(it) }
                        return
                    }
                    if (state.currentScreen() == Screen.CONVERSATION && dialogs.inlineBotDrawerController().isVisible()) {
                        dialogs.inlineBotDrawerController().dismiss(preserveText = true)
                        return
                    }
                    if (state.currentScreen() == Screen.CONVERSATION && (state.activeReplyMessage() != null || state.activeEditMessage() != null)) {
                        actions.clearReplyOrEditMode()
                        return
                    }
                    if (state.currentScreen() == Screen.CONVERSATION && actions.popJumpBackPosition()) {
                        return
                    }
                    when (state.currentScreen()) {
                        Screen.PASSCODE_LOCK -> activity.finish()
                        Screen.CONVERSATION -> {
                            val chat = state.activeChat()
                            if (dialogs.starsTopUpRecovery().returnFromTopUpIfActive(chat)) {
                                return
                            }
                            // Back from a forum topic returns to the
                            // topic list (slice 4); the chat list goes
                            // underneath first so dismissing the list
                            // cannot trap Back in the conversation.
                            val savedDialogs = dialogs.savedMessagesDialogs()
                            val isSaved =
                                chat != null &&
                                    (chat.isSavedMessages || state.telegramManager().isSavedMessagesChat(chat.id))
                            if (chat != null && isSaved && savedDialogs != null) {
                                when (
                                    SavedMessagesRecallPolicy.backAction(
                                        isSavedMessages = true,
                                        hasActiveTagOrQueryFilter = state.telegramManager().activeSavedMessagesFilter.value.isTagOrQueryActive,
                                    )
                                ) {
                                    SavedMessagesRecallPolicy.BackAction.CLEAR_FILTER -> {
                                        savedDialogs.clearTagOrQueryFilter(chat)
                                    }
                                    SavedMessagesRecallPolicy.BackAction.RETURN_TO_HUB -> {
                                        actions.showChatListScreen()
                                        savedDialogs.showSavedMessagesHub(chat)
                                    }
                                    SavedMessagesRecallPolicy.BackAction.EXIT_TO_CHAT_LIST -> {
                                        actions.showChatListScreen()
                                    }
                                }
                            } else if (chat != null &&
                                ForumTopicRecallPolicy.backTarget(chat.isForum) ==
                                ForumTopicRecallPolicy.BackTarget.TOPIC_LIST
                            ) {
                                actions.showChatListScreen()
                                dialogs.forumTopicDialogs().showForumTopicsMenu(chat)
                            } else {
                                actions.showChatListScreen()
                            }
                        }
                        Screen.PROFILE -> {
                            if (state.activeChat() != null) {
                                actions.openConversation(state.activeChat()!!)
                            } else {
                                actions.showChatListScreen()
                            }
                        }
                        Screen.IN_CALL -> {
                            dialogs.inCallScreen().minimizeCall()
                        }
                        Screen.SETTINGS -> {
                            if (handleSettingsBack()) {
                                return
                            }
                            if (state.telegramManager().authState.value is AuthState.Ready) {
                                actions.showChatListScreen()
                            } else {
                                actions.showLoginScreen(state.telegramManager().authState.value)
                            }
                        }
                        Screen.LOGIN -> {
                            when (state.telegramManager().authState.value) {
                                is AuthState.WaitCode,
                                is AuthState.WaitEmailAddress,
                                is AuthState.WaitEmailCode,
                                -> {
                                    if (!state.telegramManager().isAuthQueryInProgress) {
                                        state.telegramManager().showPhoneNumberLogin()
                                    }
                                }
                                is AuthState.WaitPasswordRecoveryCode -> {
                                    if (!state.telegramManager().isAuthQueryInProgress) {
                                        state.telegramManager().showPasswordLogin()
                                    }
                                }
                                else -> activity.finish()
                            }
                        }
                        Screen.CALLS -> actions.showChatListScreen()
                        Screen.CHAT_LIST -> if (dialogs.chatListSelectionFlow()?.exitSelectionMode() != true) activity.finish()
                    }
                }
            },
        )
    }

    private fun initManagersAndHandleIntents() {
        views.setTelegramManager(TelegramManager.getInstance(activity))
        views.setVoiceRecorder(VoiceRecorder(activity))
        views.setVoicePlayer(VoicePlayer(activity))
        views.setLocationHelper(LocationHelper(activity))

        NotificationHelper.ensureChannels(activity)
        if (state.telegramManager().backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(activity, true)
        }

        actions.observeTelegramState()

        state.telegramManager().start()

        dialogs.shareDeepLinkDialogs().handleDeepLinkIntent(activity.intent)
        dialogs.shareDeepLinkDialogs().handleShareIntent(activity.intent)

        state.setPendingTargetChatId(activity.intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L)
        state.setPendingOpenMissedCalls(activity.intent?.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false) ?: false)

        activity.intent?.data?.let { uri -> dialogs.shareDeepLinkDialogs().handleTelegramDeepLink(uri) }

        val hadPendingChatTarget = actions.handleInitialNotificationTargets()

        // Theme change (1.1.0 scope, bug (f)): recreate() drops the
        // activity back to its default screen, so re-open Settings
        // when the cycle button asked for it — unless a notification
        // deep-link target was pending, which wins and opens its chat.
        // When locked, showSettingsScreen() defers via
        // pendingNavigationAction and Settings returns after unlock.
        if (activity.intent?.getBooleanExtra(constants.extraReopenSettings, false) == true) {
            activity.intent.removeExtra(constants.extraReopenSettings)
            val categoryName = activity.intent.getStringExtra(constants.extraReopenSettingsCategory)
            val focusViewId = activity.intent.getIntExtra(constants.extraReopenSettingsFocusId, View.NO_ID)
            activity.intent.removeExtra(constants.extraReopenSettingsCategory)
            activity.intent.removeExtra(constants.extraReopenSettingsFocusId)
            if (!hadPendingChatTarget) {
                val category = SettingsCategory.fromNameOrNull(categoryName)
                val targetFocusId = focusViewId.takeIf { it != View.NO_ID }
                state.onReopenSettings?.invoke(category, targetFocusId) ?: actions.showSettingsScreen()
            }
        }
    }
}
