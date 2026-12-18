package com.teleflip.app.ui

import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/** Pending post-unlock state MainActivity holds across the lock. */
class PasscodeUnlockPendingState(
    val pendingProxyItem: () -> ProxyItem?,
    val setPendingProxyItem: (ProxyItem?) -> Unit,
    val pendingTargetChatId: () -> Long,
    val setPendingTargetChatId: (Long) -> Unit,
    val pendingNavigationAction: () -> (() -> Unit)?,
    val setPendingNavigationAction: ((() -> Unit)?) -> Unit,
    val pendingOpenMissedCalls: () -> Boolean = { false },
    val setPendingOpenMissedCalls: (Boolean) -> Unit = {},
)

/** Live MainActivity state the passcode-unlock flow reads/writes. */
class PasscodeUnlockState(
    val currentScreen: () -> Screen,
    val telegramManager: () -> TelegramManager,
    val passcodeLockDialogs: () -> PasscodeLockDialogs,
    val pending: PasscodeUnlockPendingState,
    val passcodeEntryLength: () -> Int,
)

/** MainActivity actions the passcode-unlock flow calls back into. */
class PasscodeUnlockActions(
    val updateLoginConnectionState: (String) -> Unit,
    val maybeOpenPendingShare: () -> Unit,
    val maybeOpenPendingTelegramLink: () -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val showChatListScreen: () -> Unit,
    val showLoginScreen: (AuthState) -> Unit,
    val performLogout: () -> Unit,
    val attemptPasscodeUnlock: () -> Unit,
    val softkeyHandleKeyEvent: (Int, KeyEvent) -> Boolean,
)

/**
 * Post-unlock continuation, main-or-login routing, passcode reset
 * and passcode-lock key handling. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 56); the stubs there delegate
 * here, and live state plus actions arrive as providers so
 * constructing this holder forces nothing early.
 */
class PasscodeUnlockFlow(
    private val activity: AppCompatActivity,
    private val state: PasscodeUnlockState,
    private val actions: PasscodeUnlockActions,
    private val passcodePinLength: Int,
    private val showCallsScreen: (Boolean) -> Unit = {},
) {
    // Post-unlock continuation, verbatim from the old
    // attemptPasscodeUnlock: a pending proxy prompt, share, Telegram
    // link or navigation action runs first; otherwise the chat list
    // or the login screen.
    fun handlePasscodeUnlocked() {
        if (state.pending.pendingProxyItem() != null) {
            val proxyItem = state.pending.pendingProxyItem()
            state.pending.setPendingProxyItem(null)
            ProxySettingsDialog(
                context = activity,
                telegramManager = state.telegramManager(),
                timeoutMs = state.telegramManager().keypadTimeoutMs,
                initialProxyItem = proxyItem,
                onProxyChanged = {
                    if (state.currentScreen() == Screen.LOGIN) {
                        actions.updateLoginConnectionState(state.telegramManager().connectionState.value)
                    }
                },
            ).show()
        }
        actions.maybeOpenPendingShare()
        actions.maybeOpenPendingTelegramLink()
        if (state.pending.pendingTargetChatId() != 0L) {
            val targetId = state.pending.pendingTargetChatId()
            state.pending.setPendingTargetChatId(0L)
            state.pending.setPendingNavigationAction(null)
            val targetChat =
                state.telegramManager().chats.value.find { it.id == targetId }
                    ?: ChatModel(
                        id = targetId,
                        title = "Chat #$targetId",
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.DIRECT,
                        avatarLetters = "TG",
                    )
            actions.openConversation(targetChat)
        } else if (state.pending.pendingOpenMissedCalls()) {
            state.pending.setPendingOpenMissedCalls(false)
            state.pending.setPendingNavigationAction(null)
            showCallsScreen(true)
        } else {
            val pending = state.pending.pendingNavigationAction()
            state.pending.setPendingNavigationAction(null)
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
    fun showMainOrLogin() {
        if (state.telegramManager().authState.value is AuthState.Ready) {
            actions.showChatListScreen()
        } else {
            actions.showLoginScreen(state.telegramManager().authState.value)
        }
    }

    // "Log Out & Reset" from the forgot-passcode dialog: clear pending
    // navigation state, clear the passcode, sign out, and show login.
    fun handlePasscodeReset() {
        state.pending.setPendingTargetChatId(0L)
        state.pending.setPendingOpenMissedCalls(false)
        state.pending.setPendingNavigationAction(null)
        PasscodeManager.disablePasscode(activity)
        actions.performLogout()
        actions.showLoginScreen(AuthState.WaitPhoneNumber())
    }

    fun handlePasscodeLockKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val action = event.action
        val isSupportedAction = action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP
        if (!isSupportedAction || !isHandledPasscodeLockKey(keyCode)) return false
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            dispatchPasscodeLockKeyDown(keyCode, event)
        }
        return true
    }

    private fun isHandledPasscodeLockKey(keyCode: Int): Boolean =
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> true
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> true
            keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> true
            keyCode == KeyEvent.KEYCODE_DEL -> true
            keyCode == KeyEvent.KEYCODE_STAR -> true
            SoftkeyUtils.isCenterKey(keyCode) -> true
            else -> false
        }

    private fun dispatchPasscodeLockKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ) {
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> state.passcodeLockDialogs().focusForgotButton()
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> state.passcodeLockDialogs().focusPasscodeDots()
            keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                state.passcodeLockDialogs().focusPasscodeDots()
                val digit = (keyCode - KeyEvent.KEYCODE_0).toString()
                state.passcodeLockDialogs().onDigitPressed(digit)
            }
            keyCode == KeyEvent.KEYCODE_DEL -> {
                state.passcodeLockDialogs().focusPasscodeDots()
                state.passcodeLockDialogs().onBackspacePressed()
            }
            keyCode == KeyEvent.KEYCODE_STAR -> {
                if (state.passcodeLockDialogs().isBiometricAvailable()) {
                    state.passcodeLockDialogs().triggerBiometricUnlock()
                }
            }
            SoftkeyUtils.isCenterKey(keyCode) -> handlePasscodeCenterKey(keyCode, event)
        }
    }

    private fun handlePasscodeCenterKey(
        keyCode: Int,
        event: KeyEvent,
    ) {
        if (state.passcodeLockDialogs().isForgotButtonFocused()) {
            state.passcodeLockDialogs().performForgotClick()
        } else if (state.passcodeEntryLength() == passcodePinLength) {
            actions.attemptPasscodeUnlock()
        } else {
            actions.softkeyHandleKeyEvent(keyCode, event)
        }
    }
}
