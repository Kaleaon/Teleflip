package com.teleflip.app.ui

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the intent-target flow reads and writes. */
class IntentTargetState(
    val telegramManager: () -> TelegramManager,
    val pendingTargetChatId: () -> Long,
    val setPendingTargetChatId: (Long) -> Unit,
    val pendingOpenMissedCalls: () -> Boolean,
    val setPendingOpenMissedCalls: (Boolean) -> Unit,
)

/** MainActivity actions the intent-target flow calls back into. */
class IntentTargetActions(
    val handleShareIntents: (Intent?) -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val showCallsScreen: (Boolean) -> Unit,
    val showPasscodeUnlockScreen: () -> Unit,
)

/**
 * Notification deep-link targets (open-chat / missed-calls extras)
 * on cold start and onNewIntent. Extracted from `MainActivity`
 * (CODE-01 slice 60); the pending-target fields stay there (tests
 * read them directly) and arrive as providers, and the fallback
 * chat for a not-yet-loaded target is built in one place instead
 * of once per entry point.
 */
class IntentTargetFlow(
    private val activity: AppCompatActivity,
    private val state: IntentTargetState,
    private val actions: IntentTargetActions,
) {
    fun handleInitialNotificationTargets(): Boolean {
        val hadPendingTarget = state.pendingTargetChatId() != 0L || state.pendingOpenMissedCalls()
        when {
            PasscodeManager.isLocked(activity) -> actions.showPasscodeUnlockScreen()
            state.pendingTargetChatId() != 0L -> {
                val targetId = state.pendingTargetChatId()
                state.setPendingTargetChatId(0L)
                actions.openConversation(resolveTargetChat(targetId))
            }
            state.pendingOpenMissedCalls() -> {
                state.setPendingOpenMissedCalls(false)
                actions.showCallsScreen(true)
            }
        }
        return hadPendingTarget
    }

    fun handleNewIntent(intent: Intent?) {
        actions.handleShareIntents(intent)
        val targetOpenChatId = intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L
        if (targetOpenChatId != 0L) {
            state.setPendingTargetChatId(targetOpenChatId)
            if (!PasscodeManager.isLocked(activity) &&
                state.telegramManager().authState.value is AuthState.Ready
            ) {
                val targetChat = resolveTargetChat(targetOpenChatId)
                state.setPendingTargetChatId(0L)
                actions.openConversation(targetChat)
            }
        }
        val openMissedCalls = intent?.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false) ?: false
        if (openMissedCalls) {
            state.setPendingOpenMissedCalls(true)
            if (!PasscodeManager.isLocked(activity) &&
                state.telegramManager().authState.value is AuthState.Ready
            ) {
                state.setPendingOpenMissedCalls(false)
                actions.showCallsScreen(true)
            }
        }
    }

    private fun resolveTargetChat(targetId: Long): ChatModel =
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
}
