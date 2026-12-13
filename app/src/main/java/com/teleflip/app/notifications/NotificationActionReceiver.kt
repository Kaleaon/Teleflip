package com.teleflip.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.app.RemoteInput
import com.teleflip.app.MainActivity
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal interface NotificationActionDispatcher {
    fun sendMessage(
        chatId: Long,
        text: String,
    )

    fun markChatAsRead(chatId: Long)

    fun acceptCall(callId: Int)

    fun discardCall(callId: Int)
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
            ACTION_DISMISS_MESSAGE -> handleDismissMessage(context, intent)
            ACTION_ACCEPT_CALL -> handleAcceptCall(context, intent)
            ACTION_DECLINE_CALL -> handleDeclineCall(context, intent)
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

    private fun isPasscodeLocked(context: Context): Boolean = runCatching { PasscodeManager.isLocked(context) }.getOrDefault(false)

    companion object {
        const val ACTION_REPLY = "com.teleflip.app.NOTIFICATION_REPLY"
        const val ACTION_MARK_READ = "com.teleflip.app.NOTIFICATION_MARK_READ"
        const val ACTION_DISMISS_MESSAGE = "com.teleflip.app.NOTIFICATION_DISMISS_MESSAGE"
        const val ACTION_ACCEPT_CALL = "com.teleflip.app.NOTIFICATION_ACCEPT_CALL"
        const val ACTION_DECLINE_CALL = "com.teleflip.app.NOTIFICATION_DECLINE_CALL"

        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val EXTRA_CHAT_TITLE = "extra_chat_title"
        const val EXTRA_CALL_ID = "extra_call_id"

        private val defaultExecutor: Executor = Executors.newSingleThreadExecutor()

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

                override fun acceptCall(callId: Int) {
                    manager.acceptCall(callId)
                }

                override fun discardCall(callId: Int) {
                    manager.discardCall(callId)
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
