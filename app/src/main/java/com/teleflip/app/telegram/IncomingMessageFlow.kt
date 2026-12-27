package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.ui.ChatNotificationGate
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Incoming-message handling: appends a live message, then posts
 * its notification unless the open-chat / mute gates say not to
 * (unknown chats fetch settings via GetChat first, and the gate
 * is re-checked at post time). Extracted verbatim from
 * TelegramManager (CODE-01 slice 116); TelegramManager keeps a
 * delegating stub with the original signature. The caches and
 * messages flow arrive as shared-state seams; openChatId,
 * backgroundPushEnabled and tdClient arrive as providers
 * re-reading the manager vars; the rest arrive as lambda seams.
 */
@Suppress("LongParameterList")
class IncomingMessageFlow(
    private val context: Context,
    private val replacedMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val openChatId: () -> Long,
    private val backgroundPushEnabled: () -> Boolean,
    private val tdClient: () -> Client?,
    private val clearChatActionForSender: (Long, TdApi.MessageSender?) -> Unit,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val appendMessage: (Long, MessageModel) -> Unit,
    private val isChatMuted: (Long) -> Boolean,
    private val isChatSoundMuted: (Long) -> Boolean,
    private val getChatSoundUri: (Long) -> String?,
    private val isNotificationSettingsMuted: (TdApi.ChatNotificationSettings?, ChatType) -> Boolean,
    private val persistChatMuted: (Long, Boolean) -> Unit,
    private val shouldShowChatPreview: (Long) -> Boolean = { true },
    private val isNotificationSettingsShowPreview: (TdApi.ChatNotificationSettings?, ChatType) -> Boolean = { _, _ -> true },
    private val updateOutgoingPaidMessageStarCount: (Long, Long) -> Unit = { _, _ -> },
    private val isAppInForeground: () -> Boolean = { false },
    private val resolveEffectiveSoundMuted: (Long, ChatType?) -> Boolean = { chatId, _ -> isChatSoundMuted(chatId) },
    private val resolveEffectiveSoundUri: (Long, ChatType?) -> String? = { chatId, _ -> getChatSoundUri(chatId) },
    private val resolveEffectiveVibrateEnabled: (Long, ChatType?) -> Boolean = { _, _ -> true },
    private val getBadgeCounterPrefs: () -> BadgeCounterPrefs = { BadgeCounterPrefs() },
    private val getInAppNotificationPrefs: () -> InAppNotificationPrefs = { InAppNotificationPrefs() },
    private val computeUnreadBadgeCount: () -> Int = { 0 },
) {
    fun handleIncomingMessage(msg: TdApi.Message) {
        if (msg.schedulingState != null) return
        if (replacedMessageIds.containsKey(msg.chatId to msg.id)) return
        if (!msg.isOutgoing) {
            clearChatActionForSender(msg.chatId, msg.senderId)
        }
        when (val content = msg.content) {
            is TdApi.MessagePaidMessagePriceChanged ->
                updateOutgoingPaidMessageStarCount(msg.chatId, content.paidMessageStarCount)
            is TdApi.MessageDirectMessagePriceChanged ->
                updateOutgoingPaidMessageStarCount(
                    msg.chatId,
                    if (content.isEnabled) content.paidMessageStarCount else 0L,
                )
        }
        val alreadyPresent = messages.value[msg.chatId].orEmpty().any { it.id == msg.id }
        val model = toMessageModel(msg)
        appendMessage(msg.chatId, model)
        // Joe-reported 1.0.7 bug (e): never notify for the chat Joe is
        // currently looking at. A TDLib replay on (re)connect would
        // otherwise re-post the notification for the chat he just
        // opened from a tap, and a message arriving while he reads the
        // chat would sit in the shade until cleared by hand.
        if (!ChatNotificationGate.shouldPostMessageNotification(
                chatId = msg.chatId,
                openChatId = openChatId(),
                alreadyPresent = alreadyPresent,
                isOutgoing = msg.isOutgoing,
                backgroundPushEnabled = backgroundPushEnabled(),
                isMuted = isChatMuted(msg.chatId),
            )
        ) {
            return
        }
        val targetChat = chatMap[msg.chatId]
        val cachedSettings = chatNotificationSettingsCache[msg.chatId]
        if (targetChat == null && cachedSettings == null) {
            val client = tdClient()
            if (client != null) {
                client.send(TdApi.GetChat(msg.chatId)) { obj ->
                    handleUnknownChatNotification(obj, msg, model)
                }
                return
            }
        }
        if (!isChatMuted(msg.chatId)) {
            val chatTitle = targetChat?.title ?: "Telegram"
            val chatType = targetChat?.chatType
            postMessageNotification(
                msg = msg,
                model = model,
                chatTitle = chatTitle,
                chatType = chatType,
                showPreview = shouldShowChatPreview(msg.chatId),
            )
        }
    }

    private fun resolveChatType(type: TdApi.ChatType?): ChatType =
        when (type) {
            is TdApi.ChatTypeBasicGroup -> ChatType.GROUP
            is TdApi.ChatTypeSupergroup -> if (type.isChannel) ChatType.CHANNEL else ChatType.GROUP
            else -> ChatType.DIRECT
        }

    /**
     * Notification decision for a message from a chat whose settings
     * the app has never seen: fetches them via GetChat and posts only
     * when they say the chat is not muted — and, re-checked here at
     * post time, only when Joe is not looking at the chat (the
     * round-trip is async; the chat may have opened meanwhile).
     * Split out of handleIncomingMessage so that function stays under
     * the detekt cyclomatic-complexity threshold.
     */
    private fun handleUnknownChatNotification(
        obj: TdApi.Object,
        msg: TdApi.Message,
        model: MessageModel,
    ) {
        if (obj is TdApi.Chat) {
            val chatType = resolveChatType(obj.type)
            val settings = obj.notificationSettings
            if (settings != null) {
                chatNotificationSettingsCache[msg.chatId] = settings
                val isMuted = isNotificationSettingsMuted(settings, chatType)
                persistChatMuted(msg.chatId, isMuted)
                if (!isMuted) {
                    postMessageNotification(
                        msg = msg,
                        model = model,
                        chatTitle = obj.title.ifBlank { "Telegram" },
                        chatType = chatType,
                        showPreview = isNotificationSettingsShowPreview(settings, chatType),
                    )
                }
            } else if (!isChatMuted(msg.chatId)) {
                postMessageNotification(
                    msg = msg,
                    model = model,
                    chatTitle = obj.title.ifBlank { "Telegram" },
                    chatType = chatType,
                    showPreview = isNotificationSettingsShowPreview(null, chatType),
                )
            }
        } else {
            if (!isChatMuted(msg.chatId)) {
                postMessageNotification(
                    msg = msg,
                    model = model,
                    chatTitle = "Telegram",
                    chatType = null,
                    showPreview = shouldShowChatPreview(msg.chatId),
                )
            }
        }
    }

    /**
     * Single post site for incoming-message notifications. Re-checks
     * the open-chat gate at post time: the GetChat callback above is
     * async, and the chat may have opened mid-round-trip.
     */
    private fun resolveSenderKey(msg: TdApi.Message): String =
        when (val sender = msg.senderId) {
            is TdApi.MessageSenderUser -> "user:${sender.userId}"
            is TdApi.MessageSenderChat -> "chat:${sender.chatId}"
            else -> "chat:${msg.chatId}"
        }

    private fun postMessageNotification(
        msg: TdApi.Message,
        model: MessageModel,
        chatTitle: String,
        chatType: ChatType? = null,
        showPreview: Boolean = true,
    ) {
        if (msg.chatId == openChatId()) return
        val timestampMs = if (msg.date > 0) msg.date.toLong() * 1000L else System.currentTimeMillis()
        val inAppPrefs = if (isAppInForeground()) getInAppNotificationPrefs() else null
        val effectiveSoundMuted =
            resolveEffectiveSoundMuted(msg.chatId, chatType) || inAppPrefs?.soundsEnabled == false
        val effectiveSoundUri =
            if (effectiveSoundMuted) null else resolveEffectiveSoundUri(msg.chatId, chatType)
        val effectiveVibrate =
            resolveEffectiveVibrateEnabled(msg.chatId, chatType) && inAppPrefs?.vibrateEnabled != false
        val effectiveShowPreview = showPreview && inAppPrefs?.previewEnabled != false
        val badgePrefs = getBadgeCounterPrefs()
        val effectiveBadgeCount = if (badgePrefs.showBadge) computeUnreadBadgeCount() else 0

        NotificationHelper.showIncomingMessageNotification(
            context = context,
            notification =
                com.teleflip.app.notifications.IncomingMessageNotification(
                    chatId = msg.chatId,
                    chatTitle = chatTitle,
                    senderKey = resolveSenderKey(msg),
                    senderName = model.senderName,
                    messageText = model.text,
                    timestampMs = timestampMs,
                    isSoundMuted = effectiveSoundMuted,
                    customSoundUri = effectiveSoundUri,
                    showPreview = effectiveShowPreview,
                    vibrateEnabled = effectiveVibrate,
                    showBadge = badgePrefs.showBadge,
                    badgeCount = effectiveBadgeCount,
                ),
        )
    }
}
