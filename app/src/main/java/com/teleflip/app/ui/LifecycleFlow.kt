package com.teleflip.app.ui

import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.report.CleanShutdownMarker
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the lifecycle flow reads. */
class LifecycleState(
    val telegramManager: () -> TelegramManager,
    val currentScreen: () -> Screen,
    val activeChat: () -> ChatModel?,
    val pendingTargetMessageId: () -> Long?,
)

/** Live MainActivity views the lifecycle flow restores focus into. */
class LifecycleViews(
    val rvChats: () -> RecyclerView?,
    val chatListAdapter: () -> ChatListAdapter?,
    val focusedChatId: () -> Long?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
    val focusedMessageId: () -> Long?,
    val etComposeInput: () -> EditText?,
)

/** MainActivity render/navigation actions the lifecycle flow calls. */
class LifecycleActions(
    val navigateTo: (Screen, () -> Unit) -> Unit,
    val renderConversation: (ChatModel, Long?) -> Unit,
    val renderProfileScreen: (ChatModel) -> Unit,
    val renderSettingsScreen: () -> Unit,
    val renderCallsScreen: () -> Unit,
    val renderLoginScreen: () -> Unit,
    val renderChatListScreen: () -> Unit,
    val markVisibleConversationRead: () -> Unit,
    val ensureLiveLocationRefreshLoop: () -> Unit,
)

/** Focus checks/restores the window-focus handler calls back into. */
class LifecycleFocusActions(
    val isActiveCallOverlayFocused: () -> Boolean,
    val isTabViewFocused: () -> Boolean,
    val focusChatAt: (Int) -> Unit,
    val restoreCallsFocus: () -> Unit,
    val isConversationControlFocused: () -> Boolean,
    val focusMessageAt: (Int) -> Unit,
)

/** Teardown steps run from onDestroy, in their original order. */
class LifecycleTeardown(
    val cancelLiveLocationRefresh: () -> Unit,
    val unregisterReportFlushNetworkCallback: () -> Unit,
    val cancelMcpAssist: () -> Unit,
    val cancelJobs: () -> Unit,
    val cancelActiveVoiceOperations: () -> Unit,
    val cancelVoiceRecorder: () -> Unit,
    val cancelDictationPcm: () -> Unit,
    val stopVoicePlayer: () -> Unit,
    val shutdownDeviceTts: () -> Unit,
)

/** Remaining teardown steps, after the clean-shutdown marker check. */
class LifecycleShutdown(
    val shutdownDeviceStt: () -> Unit,
    val cleanupInCallAudio: () -> Unit,
    val commitPendingUndo: () -> Unit,
)

/**
 * Activity lifecycle bodies (onStart/onResume/onWindowFocusChanged/
 * onStop/onDestroy) verbatim. Extracted from `MainActivity`
 * (CODE-01 slice 61); the overrides keep their `super` calls and
 * delegate, and all state/views/sibling flows arrive as providers
 * so nothing is forced early.
 */
class LifecycleFlow(
    private val activity: AppCompatActivity,
    private val state: LifecycleState,
    private val views: LifecycleViews,
    private val actions: LifecycleActions,
    private val focusActions: LifecycleFocusActions,
    private val teardown: LifecycleTeardown,
    private val shutdown: LifecycleShutdown,
) {
    fun onStart() {
        recordMarkerState(CleanShutdownMarker.STATE_FOREGROUND)
        state.telegramManager().isAppInForeground = true
        PasscodeManager.onAppForegrounded(activity)
        if (PasscodeManager.isLocked(activity) && state.currentScreen() != Screen.PASSCODE_LOCK) {
            val targetScreen = state.currentScreen()
            val restorationAction: () -> Unit =
                when (targetScreen) {
                    Screen.CONVERSATION -> {
                        state.activeChat()?.let { chat ->
                            { actions.renderConversation(chat, state.pendingTargetMessageId()) }
                        }
                            ?: { actions.renderChatListScreen() }
                    }
                    Screen.PROFILE -> {
                        state.activeChat()?.let { chat -> { actions.renderProfileScreen(chat) } }
                            ?: { actions.renderChatListScreen() }
                    }
                    Screen.SETTINGS -> {
                        { actions.renderSettingsScreen() }
                    }
                    Screen.CALLS -> {
                        { actions.renderCallsScreen() }
                    }
                    Screen.LOGIN -> {
                        { actions.renderLoginScreen() }
                    }
                    else -> {
                        { actions.renderChatListScreen() }
                    }
                }
            actions.navigateTo(targetScreen, restorationAction)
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
        if (PasscodeManager.isLocked(activity) || state.currentScreen() != Screen.CONVERSATION) return
        state.activeChat()?.let { state.telegramManager().openChat(it.id) }
    }

    fun onResume() {
        recordMarkerState(CleanShutdownMarker.STATE_FOREGROUND)
        state.telegramManager().isAppInForeground = true
        state.telegramManager().refreshClockFormat()
        // Messages that arrived while backgrounded produce no fresh
        // collector emission on return, so re-mark what is now visibly
        // open. markVisibleConversationRead re-checks the gate: nothing
        // is marked unless the conversation is current and resumed.
        actions.markVisibleConversationRead()
        // B3 step 2: a share started before an app restart still
        // needs its refresh loop once we are back in the foreground.
        if (state.telegramManager().activeLiveShares.value.isNotEmpty()) {
            actions.ensureLiveLocationRefreshLoop()
        }
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus || focusActions.isActiveCallOverlayFocused()) return
        when (state.currentScreen()) {
            Screen.CHAT_LIST -> restoreChatListFocus()
            Screen.CALLS -> focusActions.restoreCallsFocus()
            Screen.CONVERSATION -> restoreConversationFocus()
            else -> Unit
        }
    }

    private fun restoreChatListFocus() {
        if (focusActions.isTabViewFocused()) return
        val rv = views.rvChats() ?: return
        val hasItemFocus = activity.currentFocus?.let { rv.findContainingViewHolder(it) } != null
        if (!hasItemFocus) {
            val count = views.chatListAdapter()?.itemCount ?: 0
            if (count > 0) {
                val targetPos =
                    views.focusedChatId()?.let { id ->
                        views.chatListAdapter()?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                    } ?: 0
                focusActions.focusChatAt(targetPos)
            }
        }
    }

    private fun restoreConversationFocus() {
        val rv = views.rvMessages()
        val hasMsgFocus = activity.currentFocus?.let { rv?.findContainingViewHolder(it) } != null
        if (!hasMsgFocus && !focusActions.isConversationControlFocused() &&
            views.etComposeInput()?.hasFocus() != true
        ) {
            val msgId = views.focusedMessageId()
            val pos = msgId?.let { views.messageAdapter()?.getPositionForMessageId(it) } ?: -1
            if (pos >= 0) {
                focusActions.focusMessageAt(pos)
            } else {
                views.etComposeInput()?.requestFocus()
            }
        }
    }

    fun onStop() {
        // Record background BEFORE teardown: if the OS reclaims
        // the process while backgrounded, the next launch's
        // SystemExit report must say so instead of reading as a
        // foreground crash (Dec 13, 2026 1.1.7 triage).
        recordMarkerState(CleanShutdownMarker.STATE_BACKGROUND)
        state.telegramManager().isAppInForeground = false
        teardown.cancelActiveVoiceOperations()
        shutdown.shutdownDeviceStt()
        PasscodeManager.onAppBackgrounded()
        // The conversation is no longer on screen: close the TDLib chat
        // so its open state — and the read marking that rides on it —
        // does not linger while the app is backgrounded (Joe-reported
        // 1.0.7 bug (d): phantom read receipts). Re-opened in onStart
        // when the user returns to the conversation.
        state.activeChat()?.let { state.telegramManager().closeChat(it.id) }
    }

    fun onDestroy() {
        teardown.cancelLiveLocationRefresh()
        teardown.unregisterReportFlushNetworkCallback()
        teardown.cancelMcpAssist()
        teardown.cancelJobs()
        teardown.cancelActiveVoiceOperations()
        teardown.cancelVoiceRecorder()
        teardown.cancelDictationPcm()
        teardown.stopVoicePlayer()
        teardown.shutdownDeviceTts()
        shutdown.shutdownDeviceStt()
        shutdown.cleanupInCallAudio()
        shutdown.commitPendingUndo()
        if (activity.isFinishing && !state.telegramManager().backgroundPushEnabled &&
            !state.telegramManager().hasOngoingCall
        ) {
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
                CleanShutdownMarker.removeAsync(activity.filesDir)
            } catch (ignored: Throwable) {
                // Diagnostics only; teardown continues regardless.
            }
        } else {
            // The process outlives the activity (background
            // service / ongoing call) or this is a config-change
            // destroy: the marker stays, stamped so a later
            // background death is not read as foreground.
            recordMarkerState(CleanShutdownMarker.STATE_ACTIVITY_DESTROYED)
        }
        if (!state.telegramManager().backgroundPushEnabled && !state.telegramManager().hasOngoingCall) {
            state.telegramManager().stop()
        }
    }

    /**
     * Records a lifecycle state in the clean-shutdown marker so an
     * unclean exit report can tell foreground death from
     * background reclaim. Diagnostics only: guarded, and a removed
     * (clean-exit) marker is never recreated by this.
     */
    private fun recordMarkerState(markerState: String) {
        try {
            CleanShutdownMarker.recordStateAsync(
                activity.filesDir,
                markerState,
                state.currentScreen().name,
            )
        } catch (ignored: Throwable) {
            // Diagnostics only; lifecycle continues regardless.
        }
    }
}
