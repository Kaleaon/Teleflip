package com.teleflip.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.app.RemoteInput
import com.teleflip.app.IdleTimeoutExecutors
import com.teleflip.app.MainActivity
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import java.util.concurrent.Executor

internal interface NotificationActionDispatcher {
    fun sendMessage(
        chatId: Long,
        text: String,
    )

    fun markChatAsRead(chatId: Long)

    fun muteChat(
        chatId: Long,
        muteForSeconds: Int,
    )

    fun acceptCall(callId: Int)

    fun discardCall(callId: Int)

    fun initiateTelegramCall(userId: Long)
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext ?: context
        val pendingResult = goAsync()
        backgroundExecutor.execute {
            try {
                handleAction(appContext, intent, action)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun handleAction(
        context: Context,
        intent: Intent,
        action: String,
    ) {
        when (action) {
            ACTION_REPLY -> handleReply(context, intent)
            ACTION_MARK_READ -> handleMarkRead(context, intent)
            ACTION_MUTE_CHAT -> handleMuteChat(context, intent)
            ACTION_MARK_ALL_READ -> handleMarkAllRead(context)
            ACTION_DISMISS_MESSAGE -> handleDismissMessage(context, intent)
            ACTION_ACCEPT_CALL -> handleAcceptCall(context, intent)
            ACTION_DECLINE_CALL -> handleDeclineCall(context, intent)
            ACTION_CALL_BACK -> handleCallBack(context, intent)
        }
    }

    private fun handleReply(
        context: Context,
        intent: Intent,
    ) {
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        if (chatId == 0L) return
        if (isPasscodeLocked(context)) return
        val replyText =
            RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(NotificationHelper.KEY_TEXT_REPLY)
                ?.toString()
                ?.trim()
                .orEmpty()
        if (replyText.isBlank()) return

        dispatcherProvider(context).sendMessage(chatId, replyText)
        val chatTitle = intent.getStringExtra(EXTRA_CHAT_TITLE).orEmpty()
        NotificationHelper.appendRepliedMessage(
            context = context,
            chatId = chatId,
            chatTitle = chatTitle,
            replyText = replyText,
        )
    }

    private fun handleMarkRead(
        context: Context,
        intent: Intent,
    ) {
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        if (chatId == 0L) return
        if (isPasscodeLocked(context)) return

        dispatcherProvider(context).markChatAsRead(chatId)
        NotificationHelper.cancelMessageNotification(context, chatId)
    }

    private fun handleMuteChat(
        context: Context,
        intent: Intent,
    ) {
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        if (chatId == 0L) return
        if (isPasscodeLocked(context)) return

        val muteForSeconds =
            intent.getIntExtra(EXTRA_MUTE_DURATION_SECONDS, DEFAULT_MUTE_DURATION_SECONDS)
                .takeIf { it > 0 } ?: DEFAULT_MUTE_DURATION_SECONDS
        dispatcherProvider(context).muteChat(chatId, muteForSeconds)
        NotificationHelper.cancelMessageNotification(context, chatId)
    }

    private fun handleMarkAllRead(context: Context) {
        if (isPasscodeLocked(context)) return

        val chatIds = NotificationHelper.messageBuffer.activeChatIds()
        if (chatIds.isNotEmpty()) {
            val dispatcher = dispatcherProvider(context)
            for (chatId in chatIds) {
                dispatcher.markChatAsRead(chatId)
            }
        }
        NotificationHelper.cancelAllMessageNotifications(context)
    }

    private fun handleDismissMessage(
        context: Context,
        intent: Intent,
    ) {
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        if (chatId == 0L) return
        NotificationHelper.onMessageNotificationDismissed(context, chatId)
    }

    private fun handleAcceptCall(
        context: Context,
        intent: Intent,
    ) {
        val callId = intent.getIntExtra(EXTRA_CALL_ID, 0)
        if (callId == 0) return

        dispatcherProvider(context).acceptCall(callId)
        NotificationHelper.cancelCallNotification(context, callId)
        runCatching {
            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            context.startActivity(openIntent)
        }
    }

    private fun handleDeclineCall(
        context: Context,
        intent: Intent,
    ) {
        val callId = intent.getIntExtra(EXTRA_CALL_ID, 0)
        if (callId == 0) return

        dispatcherProvider(context).discardCall(callId)
        NotificationHelper.cancelCallNotification(context, callId)
    }

    private fun handleCallBack(
        context: Context,
        intent: Intent,
    ) {
        val userId = intent.getLongExtra(EXTRA_USER_ID, 0L)
        if (userId <= 0L) return
        if (isPasscodeLocked(context)) return

        val callId = intent.getIntExtra(EXTRA_CALL_ID, 0)
        dispatcherProvider(context).initiateTelegramCall(userId)
        if (callId != 0) {
            NotificationHelper.cancelMissedCallNotification(context, callId)
        }
        runCatching {
            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            context.startActivity(openIntent)
        }
    }

    private fun isPasscodeLocked(context: Context): Boolean = runCatching { PasscodeManager.isLocked(context) }.getOrDefault(false)

    companion object {
        const val ACTION_REPLY = "com.teleflip.app.NOTIFICATION_REPLY"
        const val ACTION_MARK_READ = "com.teleflip.app.NOTIFICATION_MARK_READ"
        const val ACTION_MUTE_CHAT = "com.teleflip.app.NOTIFICATION_MUTE_CHAT"
        const val ACTION_MARK_ALL_READ = "com.teleflip.app.NOTIFICATION_MARK_ALL_READ"
        const val ACTION_DISMISS_MESSAGE = "com.teleflip.app.NOTIFICATION_DISMISS_MESSAGE"
        const val ACTION_ACCEPT_CALL = "com.teleflip.app.NOTIFICATION_ACCEPT_CALL"
        const val ACTION_DECLINE_CALL = "com.teleflip.app.NOTIFICATION_DECLINE_CALL"
        const val ACTION_CALL_BACK = "com.teleflip.app.NOTIFICATION_CALL_BACK"

        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val EXTRA_CHAT_TITLE = "extra_chat_title"
        const val EXTRA_MUTE_DURATION_SECONDS = "extra_mute_duration_seconds"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_USER_ID = "extra_user_id"
        const val DEFAULT_MUTE_DURATION_SECONDS = 3600

        private val defaultExecutor: Executor =
            IdleTimeoutExecutors.newSingleThreadExecutor("NotificationActionWorker")

        private val defaultDispatcherProvider: (Context) -> NotificationActionDispatcher = { ctx ->
            val manager = TelegramManager.getInstance(ctx.applicationContext ?: ctx)
            object : NotificationActionDispatcher {
                override fun sendMessage(
                    chatId: Long,
                    text: String,
                ) {
                    manager.sendMessage(chatId = chatId, text = text)
                }

                override fun markChatAsRead(chatId: Long) {
                    manager.markChatAsRead(chatId)
                }

                override fun muteChat(
                    chatId: Long,
                    muteForSeconds: Int,
                ) {
                    manager.setChatNotificationMute(chatId, muteForSeconds)
                }

                override fun acceptCall(callId: Int) {
                    manager.acceptCall(callId)
                }

                override fun discardCall(callId: Int) {
                    manager.discardCall(callId)
                }

                override fun initiateTelegramCall(userId: Long) {
                    manager.initiateTelegramCall(userId)
                }
            }
        }

        @VisibleForTesting
        internal var backgroundExecutor: Executor = defaultExecutor

        @VisibleForTesting
        internal var dispatcherProvider: (Context) -> NotificationActionDispatcher = defaultDispatcherProvider

        @VisibleForTesting
        internal fun resetForTests() {
            backgroundExecutor = defaultExecutor
            dispatcherProvider = defaultDispatcherProvider
        }
    }
}
