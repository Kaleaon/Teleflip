package com.teleflip.app.ui

import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/** Live screen state [OverlaySoftkeySync] reads back from
 * `MainActivity`; every value changes per render or focus move,
 * so they arrive as providers rather than captured values. */
class OverlaySoftkeyState(
    val currentScreen: () -> Screen,
    val activeDialogCount: () -> Int,
    val activeChat: () -> ChatModel?,
    val settingsSoftkeyUpdater: () -> ((View?) -> Unit)?,
    val profileSoftkeyUpdater: () -> ((View?) -> Unit)?,
    val focusedMessageId: () -> Long?,
    val setFocusedMessageId: (Long?) -> Unit,
    val pendingVoiceRecording: () -> VoiceRecording?,
    val audioCaptureMode: () -> AudioCaptureMode,
)

/** Live view getters for [OverlaySoftkeySync]; the views are
 * re-bound on every screen render, so they are read through
 * lambdas rather than captured once. */
@Suppress("LongParameterList")
class OverlaySoftkeyViews(
    val rvChats: () -> RecyclerView?,
    val chatListAdapter: () -> ChatListAdapter?,
    val messageAdapter: () -> MessageAdapter?,
    val etComposeInput: () -> EditText?,
    val layoutPinnedBanner: () -> View?,
    val layoutTranslationBanner: () -> View? = { null },
    val mainContainer: () -> FrameLayout,
    val profileFocusControls: () -> List<View>,
    val settingsFocusControls: () -> List<View>,
    val focusActionBannerIfVisible: () -> Boolean = { false },
    val rvMessages: () -> RecyclerView? = { null },
)

/** Sibling holders [OverlaySoftkeySync] delegates to; providers
 * so constructing this holder does not force their lazy
 * initialization. */
class OverlaySoftkeySiblings(
    val softkeyManager: () -> SoftkeyManager,
    val inCallScreen: () -> InCallScreen,
    val callsScreen: (() -> CallsScreen)? = null,
    val chatListSelectionFlow: () -> ChatListSelectionFlow? = { null },
    val audioMiniPlayerActions: (() -> AudioMiniPlayerActions)? = null,
    val groupVoiceChatScreen: (() -> GroupVoiceChatScreen)? = null,
)

/** Host seams [OverlaySoftkeySync] needs back into
 * `MainActivity` for the actions that stay there. */
interface OverlaySoftkeyHost {
    fun showChatListOptionsMenu()

    fun openConversation(chat: ChatModel)

    fun updateVoiceReviewSoftkeys(
        chat: ChatModel,
        isPlaying: Boolean,
    )

    fun updateDictationSoftkeys(chat: ChatModel)

    fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    )

    fun isConversationControlFocused(): Boolean

    fun updateComposeSoftkeys(chat: ChatModel)

    fun showBatchChatActionsMenu() {}
}

/** Focus seams [OverlaySoftkeySync] needs back into
 * `MainActivity` for the focus moves that stay there. */
interface OverlayFocusHost {
    fun focusSelectedTabView()

    fun isTabViewFocused(): Boolean

    fun focusChatAt(position: Int)

    fun isViewVisible(view: View?): Boolean

    fun focusMessageAt(
        position: Int,
        fromDirection: Int,
    )

    fun focusConversationZoneBelowMessages(): Boolean

    fun rebuildProfileFocusChain(allViews: List<View>)
}

/**
 * Active-call overlay plus per-screen softkey/focus sync: the
 * overlay shows over host screens while a call is live, and the
 * softkeys follow whichever screen (and focused control) is
 * current. Extracted verbatim from `MainActivity` (CODE-01
 * slice 44); delegating stubs there keep every call site
 * unchanged, and sibling holders arrive as providers so
 * constructing this holder does not force their lazy
 * initialization.
 */
class OverlaySoftkeySync(
    private val activity: AppCompatActivity,
    private val telegramManager: () -> TelegramManager,
    private val siblings: OverlaySoftkeySiblings,
    private val voicePlayer: () -> VoicePlayer,
    private val state: OverlaySoftkeyState,
    private val views: OverlaySoftkeyViews,
    private val host: OverlaySoftkeyHost,
    private val focusHost: OverlayFocusHost,
) {
    private val audioMiniPlayerOverlay: AudioMiniPlayerOverlay? by lazy {
        siblings.audioMiniPlayerActions?.let { actionsProvider ->
            AudioMiniPlayerOverlay(
                activity = activity,
                softkeyManager = siblings.softkeyManager,
                actions =
                    object : AudioMiniPlayerActions {
                        override fun activePlaybackState(): ActiveAudioPlaybackState? = actionsProvider().activePlaybackState()

                        override fun togglePlayback() = actionsProvider().togglePlayback()

                        override fun stopPlayback() = actionsProvider().stopPlayback()

                        override fun goToChat(state: ActiveAudioPlaybackState) = actionsProvider().goToChat(state)
                    },
                host =
                    AudioMiniPlayerHost(
                        isHostScreenForOverlay = { isHostScreenForOverlay() },
                        currentScreen = { state.currentScreen() },
                        activeChatId = { state.activeChat()?.id },
                        rvMessages = { views.rvMessages() },
                        messageAdapter = { views.messageAdapter() },
                        isActiveCallOverlayFocused = { isActiveCallOverlayFocused() },
                        focusCurrentScreenTopTarget = { focusCurrentScreenTopTarget() },
                        syncCurrentScreenSoftkeys = { syncCurrentScreenSoftkeys() },
                        onVisibilityChanged = { rebuildActiveScreenFocusChain() },
                    ),
            )
        }
    }

    fun setupActiveCallOverlay() {
        val overlayView = activity.findViewById<View>(R.id.layout_active_call_overlay)
        if (overlayView != null) {
            overlayView.setOnClickListener {
                val groupCall = telegramManager().activeGroupCall.value
                if (isGroupCallOverlayEligible(groupCall)) {
                    siblings.groupVoiceChatScreen?.invoke()?.returnToGroupCall()
                } else {
                    siblings.inCallScreen().returnToCall()
                }
            }
            overlayView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val call = telegramManager().activeCall.value
                    val groupCall = telegramManager().activeGroupCall.value
                    if (isCallOverlayEligible(call)) {
                        applyActiveCallOverlaySoftkeys(call!!)
                    } else if (isGroupCallOverlayEligible(groupCall)) {
                        applyActiveGroupCallOverlaySoftkeys(groupCall!!)
                    }
                } else if (isHostScreenForOverlay() && !isAudioMiniPlayerFocused()) {
                    syncCurrentScreenSoftkeys()
                }
            }
        }
        audioMiniPlayerOverlay?.setup()
    }

    fun isHostScreenForOverlay(): Boolean =
        state.activeDialogCount() <= 0 &&
            state.currentScreen() != Screen.IN_CALL &&
            state.currentScreen() != Screen.GROUP_VOICE_CHAT &&
            state.currentScreen() != Screen.PASSCODE_LOCK &&
            state.currentScreen() != Screen.LOGIN

    fun isCallOverlayEligible(call: ActiveCall?): Boolean =
        call != null &&
            call.state != CallState.DISCARDED &&
            call.state != CallState.ERROR &&
            isHostScreenForOverlay()

    fun isGroupCallOverlayEligible(call: com.teleflip.app.model.ActiveGroupCall?): Boolean = call != null && call.isOngoing && isHostScreenForOverlay()

    fun isActiveCallOverlayVisible(): Boolean = activity.findViewById<View>(R.id.layout_active_call_overlay)?.visibility == View.VISIBLE

    fun isActiveCallOverlayFocused(): Boolean = activity.findViewById<View>(R.id.layout_active_call_overlay)?.hasFocus() == true

    fun isAudioMiniPlayerVisible(): Boolean = audioMiniPlayerOverlay?.isVisible() == true

    fun isAudioMiniPlayerFocused(): Boolean = audioMiniPlayerOverlay?.isFocused() == true

    fun focusAudioMiniPlayerIfVisible(): Boolean = audioMiniPlayerOverlay?.focusIfVisible() == true

    fun focusTopOverlayIfVisible(): Boolean = focusAudioMiniPlayerIfVisible() || focusActiveCallOverlayIfVisible()

    fun updateAudioMiniPlayerOverlay() {
        audioMiniPlayerOverlay?.update()
    }

    fun focusActiveCallOverlayIfVisible(): Boolean {
        val overlayView = activity.findViewById<View>(R.id.layout_active_call_overlay) ?: return false
        return overlayView.visibility == View.VISIBLE &&
            (overlayView.requestFocus() || overlayView.requestFocusFromTouch())
    }

    fun focusQuickLockIfVisible(): Boolean {
        val lockView = activity.findViewById<View>(R.id.btn_quick_lock) ?: return false
        return lockView.visibility == View.VISIBLE &&
            lockView.isFocusable &&
            (lockView.requestFocus() || lockView.requestFocusFromTouch())
    }

    fun focusConnectionStatusIfVisible(): Boolean {
        val statusView = activity.findViewById<View>(R.id.tv_connection_status) ?: return false
        return statusView.visibility == View.VISIBLE &&
            statusView.isFocusable &&
            (statusView.requestFocus() || statusView.requestFocusFromTouch())
    }

    fun applyActiveCallOverlaySoftkeys(call: ActiveCall) {
        val isIncomingPending = !call.isOutgoing && call.state == CallState.PENDING
        if (isIncomingPending) {
            siblings.softkeyManager().update(
                left = "Accept",
                center = "Return to Call",
                right = "Decline",
                onLeft = { siblings.inCallScreen().acceptAudioCall(call.callId) },
                onCenter = { siblings.inCallScreen().returnToCall() },
                onRight = { telegramManager().discardCall(call.callId, 0) },
            )
        } else {
            siblings.softkeyManager().update(
                left = "Return to Call",
                center = if (call.isMuted) "Unmute" else "Mute",
                right = "End Call",
                onLeft = { siblings.inCallScreen().returnToCall() },
                onCenter = { siblings.inCallScreen().toggleInCallMute() },
                onRight = { telegramManager().endCurrentCall() },
            )
        }
    }

    fun applyActiveGroupCallOverlaySoftkeys(call: com.teleflip.app.model.ActiveGroupCall) {
        val centerRes =
            when {
                !call.canUnmuteSelf && call.isHandRaised -> R.string.group_voice_chat_btn_lower_hand
                !call.canUnmuteSelf -> R.string.group_voice_chat_btn_raise_hand
                call.isMuted -> R.string.group_voice_chat_btn_unmute
                else -> R.string.group_voice_chat_btn_mute
            }
        siblings.softkeyManager().update(
            left = activity.getString(R.string.menu_voice_chat_title),
            center = activity.getString(centerRes),
            right = activity.getString(R.string.group_voice_chat_btn_leave),
            onLeft = { siblings.groupVoiceChatScreen?.invoke()?.returnToGroupCall() },
            onCenter = { siblings.groupVoiceChatScreen?.invoke()?.handleMuteOrRaiseHand() },
            onRight = { telegramManager().groupCalls.leaveGroupCall() },
        )
    }

    fun applyChatListSoftkeys() {
        val selection = siblings.chatListSelectionFlow()
        val isSelectionMode = selection?.isSelectionMode == true
        val tvTitle = activity.findViewById<TextView>(R.id.tv_app_title)
        val tvHint = activity.findViewById<TextView>(R.id.tv_chat_list_hint)
        if (isSelectionMode) {
            tvTitle?.text = ChatListSelectionPolicy.headerTitle(selection?.selectedCount ?: 0)
            tvHint?.text = ChatListSelectionPolicy.SELECTION_HINT_TEXT
            siblings.softkeyManager().update(
                left = "Actions",
                center = "Toggle",
                right = "Cancel",
                onLeft = { host.showBatchChatActionsMenu() },
                onCenter = { handleChatListCenterSoftkey() },
                onRight = { selection?.exitSelectionMode() },
            )
            return
        }
        tvTitle?.text = ChatListSelectionPolicy.DEFAULT_APP_TITLE
        tvHint?.text = ChatListSelectionPolicy.DEFAULT_HINT_TEXT
        val currentFocused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val centerLabel =
            when (currentFocused?.id) {
                R.id.btn_quick_lock -> "Lock"
                R.id.tv_connection_status -> "Status"
                else -> "Open"
            }
        siblings.softkeyManager().update(
            left = "Options",
            center = centerLabel,
            right = "Exit",
            onLeft = { host.showChatListOptionsMenu() },
            onCenter = { handleChatListCenterSoftkey() },
            onRight = { activity.finish() },
        )
    }

    private fun handleChatListCenterSoftkey() {
        val focusedView = activity.currentFocus ?: activity.window?.decorView?.findFocus() ?: return
        val rv = views.rvChats()
        val selection = siblings.chatListSelectionFlow()
        val isSelectionMode = selection?.isSelectionMode == true
        if (focusHost.isTabViewFocused() ||
            focusedView.id == R.id.tv_connection_status ||
            focusedView.id == R.id.btn_quick_lock
        ) {
            focusedView.performClick()
        } else if (rv != null) {
            val itemView = rv.findContainingItemView(focusedView)
            val targetChat =
                if (itemView != null) {
                    val pos = rv.getChildAdapterPosition(itemView)
                    if (pos != RecyclerView.NO_POSITION) views.chatListAdapter()?.getItemAt(pos) else null
                } else if ((views.chatListAdapter()?.itemCount ?: 0) > 0) {
                    views.chatListAdapter()?.getItemAt(0)
                } else {
                    null
                }
            if (targetChat != null) {
                if (isSelectionMode) {
                    selection?.toggleChatSelection(targetChat)
                } else {
                    host.openConversation(targetChat)
                }
            }
        }
    }

    fun syncConversationSoftkeys(chat: ChatModel) {
        when (state.audioCaptureMode()) {
            AudioCaptureMode.VOICE_RECORDING -> return
            AudioCaptureMode.DICTATION_RECORDING -> {
                host.updateDictationSoftkeys(chat)
                return
            }
            AudioCaptureMode.VOICE_REVIEW -> {
                val pending = state.pendingVoiceRecording()
                if (pending != null) {
                    host.updateVoiceReviewSoftkeys(chat, voicePlayer().isPlayingPath(pending.file.absolutePath))
                }
                return
            }
            AudioCaptureMode.NONE -> Unit
        }
        val focusedMsg =
            state.focusedMessageId()?.let { id ->
                views.messageAdapter()?.currentList?.firstOrNull { it.id == id }
            }
        if (focusedMsg != null && views.etComposeInput()?.hasFocus() != true) {
            host.updateSoftkeysForFocusedMessage(chat, focusedMsg)
        } else if (!host.isConversationControlFocused()) {
            host.updateComposeSoftkeys(chat)
        }
    }

    fun syncCurrentScreenSoftkeys() {
        if (!isHostScreenForOverlay() || isActiveCallOverlayFocused() || isAudioMiniPlayerFocused()) return
        when (state.currentScreen()) {
            Screen.CHAT_LIST -> applyChatListSoftkeys()
            Screen.CALLS -> siblings.callsScreen?.invoke()?.applySoftkeys()
            Screen.CONVERSATION -> state.activeChat()?.let { syncConversationSoftkeys(it) }
            Screen.SETTINGS -> state.settingsSoftkeyUpdater()?.invoke(activity.currentFocus ?: activity.window?.decorView?.findFocus())
            Screen.PROFILE -> state.profileSoftkeyUpdater()?.invoke(activity.currentFocus ?: activity.window?.decorView?.findFocus())
            else -> {}
        }
    }

    fun focusCurrentScreenTopTarget(includeConnectionStatus: Boolean = false) {
        when (state.currentScreen()) {
            Screen.CHAT_LIST -> focusChatListTopTarget(includeConnectionStatus)
            Screen.CALLS -> siblings.callsScreen?.invoke()?.focusTopTarget()
            Screen.CONVERSATION -> focusConversationTopTarget()
            Screen.PROFILE -> {
                views.profileFocusControls().firstOrNull { it.visibility == View.VISIBLE }?.requestFocus()
            }
            Screen.SETTINGS -> {
                val topTarget =
                    views.settingsFocusControls().firstOrNull { it.visibility == View.VISIBLE }
                        ?: activity.findViewById<View>(R.id.layout_settings_profile_card)
                        ?: activity.findViewById<View>(R.id.liv_api_id)
                topTarget?.requestFocus()
            }
            else -> {}
        }
    }

    private fun focusChatListTopTarget(includeConnectionStatus: Boolean) {
        if (includeConnectionStatus && (focusQuickLockIfVisible() || focusConnectionStatusIfVisible())) {
            return
        }
        focusHost.focusSelectedTabView()
        if (!focusHost.isTabViewFocused()) {
            if ((views.chatListAdapter()?.itemCount ?: 0) > 0) {
                focusHost.focusChatAt(0)
            }
            if (!includeConnectionStatus && views.rvChats()?.hasFocus() != true && !focusQuickLockIfVisible()) {
                focusConnectionStatusIfVisible()
            }
        }
    }

    fun focusConversationTopTarget() {
        val count = views.messageAdapter()?.itemCount ?: 0
        when {
            views.focusActionBannerIfVisible() -> {
                state.setFocusedMessageId(null)
            }
            focusHost.isViewVisible(views.layoutTranslationBanner()) -> {
                state.setFocusedMessageId(null)
                views.layoutTranslationBanner()?.requestFocus()
            }
            focusHost.isViewVisible(views.layoutPinnedBanner()) -> {
                state.setFocusedMessageId(null)
                views.layoutPinnedBanner()?.requestFocus()
            }
            count > 0 -> focusHost.focusMessageAt(0, 1)
            else -> focusHost.focusConversationZoneBelowMessages()
        }
    }

    fun updateActiveCallOverlay() {
        val overlayView = activity.findViewById<View>(R.id.layout_active_call_overlay) ?: return
        val call = telegramManager().activeCall.value
        val groupCall = telegramManager().activeGroupCall.value

        if (isCallOverlayEligible(call)) {
            val activeCall = call!!
            overlayView.visibility = View.VISIBLE
            val tvName = overlayView.findViewById<TextView>(R.id.tv_overlay_name)
            val tvStatus = overlayView.findViewById<TextView>(R.id.tv_overlay_status)

            tvName?.text = activeCall.userName
            val statusText =
                when (activeCall.state) {
                    CallState.PENDING -> CallLabels.pendingStatus(activeCall.isOutgoing, activeCall.isVideo)
                    CallState.EXCHANGING_KEYS -> "Exchanging encryption keys..."
                    CallState.CONNECTING -> "Connecting audio..."
                    CallState.READY ->
                        CallLabels.inCallStatus(activeCall.isVideo, siblings.inCallScreen().formatCallDuration(activeCall.durationSec))
                    CallState.HANGING_UP -> "Hanging up..."
                    CallState.DISCARDED -> "Call Ended"
                    CallState.ERROR -> "Call Failed"
                }
            tvStatus?.text = statusText

            overlayView.setOnClickListener {
                siblings.inCallScreen().returnToCall()
            }

            if (overlayView.hasFocus()) {
                applyActiveCallOverlaySoftkeys(activeCall)
            }
        } else if (isGroupCallOverlayEligible(groupCall)) {
            val activeGroup = groupCall!!
            overlayView.visibility = View.VISIBLE
            val tvName = overlayView.findViewById<TextView>(R.id.tv_overlay_name)
            val tvStatus = overlayView.findViewById<TextView>(R.id.tv_overlay_status)
            tvName?.text = activeGroup.callTitle.ifBlank { activeGroup.chatTitle }
            val duration = siblings.groupVoiceChatScreen?.invoke()?.formatDuration(activeGroup.durationSec) ?: "00:00"
            tvStatus?.text =
                if (activeGroup.state == com.teleflip.app.model.GroupCallConnectionState.JOINING) {
                    activity.getString(R.string.group_voice_chat_overlay_joining)
                } else {
                    activity.getString(R.string.group_voice_chat_overlay_status, duration)
                }
            overlayView.setOnClickListener {
                siblings.groupVoiceChatScreen?.invoke()?.returnToGroupCall()
            }
            if (overlayView.hasFocus()) {
                applyActiveGroupCallOverlaySoftkeys(activeGroup)
            }
        } else {
            val hadFocus = overlayView.hasFocus()
            overlayView.visibility = View.GONE
            if (hadFocus && isHostScreenForOverlay()) {
                focusCurrentScreenTopTarget()
                syncCurrentScreenSoftkeys()
            }
        }
        audioMiniPlayerOverlay?.update()
        rebuildActiveScreenFocusChain()
    }

    private fun rebuildActiveScreenFocusChain() {
        if (state.currentScreen() == Screen.PROFILE && views.profileFocusControls().isNotEmpty()) {
            focusHost.rebuildProfileFocusChain(views.profileFocusControls())
        } else if (state.currentScreen() == Screen.SETTINGS && views.settingsFocusControls().isNotEmpty()) {
            focusHost.rebuildProfileFocusChain(views.settingsFocusControls())
        }
    }

    fun restoreCurrentScreenSoftkeys() {
        syncCurrentScreenSoftkeys()
    }
}
