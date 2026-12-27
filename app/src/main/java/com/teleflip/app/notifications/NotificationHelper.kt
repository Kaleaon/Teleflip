package com.teleflip.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.security.PasscodeManager
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

data class IncomingMessageNotification(
    val chatId: Long,
    val chatTitle: String,
    val senderKey: String,
    val senderName: String,
    val messageText: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isSoundMuted: Boolean = false,
    val customSoundUri: String? = null,
    val showPreview: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val showBadge: Boolean = true,
    val badgeCount: Int? = null,
)

object NotificationHelper {
    const val CHANNEL_MESSAGES = "teleflip_messages"
    const val CHANNEL_MESSAGES_SILENT = "teleflip_messages_silent"
    const val CHANNEL_CALLS = "teleflip_calls"
    const val CHANNEL_BACKGROUND_SYNC = "teleflip_bg_sync"
    const val CHANNEL_CHAT_PREFIX = "teleflip_chat_"
    const val CHANNEL_MSG_VERSIONED_PREFIX = "teleflip_msg_"
    const val EXTRA_OPEN_CHAT_ID = "extra_open_chat_id"
    const val EXTRA_OPEN_CALLS_MISSED = "extra_open_calls_missed"
    const val GROUP_KEY_MESSAGES = "com.teleflip.app.GROUP_MESSAGES"
    const val SUMMARY_NOTIFICATION_ID = 4202
    const val CALL_NOTIFICATION_ID_OFFSET = 900000
    const val KEY_TEXT_REPLY = "key_text_reply"
    const val REDACTED_MESSAGE_TEXT = "New message"
    const val QUICK_MUTE_DURATION_SECONDS = 3600
    val QUICK_REPLY_CHOICES: List<String> =
        listOf(
            "OK",
            "On my way",
            "Call you later",
            "Busy right now",
        )

    @VisibleForTesting
    internal val messageBuffer = NotificationMessageBuffer()

    @Volatile
    private var channelsCreated = false

    @VisibleForTesting
    fun resetChannelsCreatedForTests() {
        channelsCreated = false
        resetCustomChannelsAndWakeLockForTests()
    }

    @VisibleForTesting
    fun clearMessageBufferForTests() {
        messageBuffer.clearAll()
    }

    fun ensureChannels(context: Context) {
        if (channelsCreated) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        synchronized(this) {
            if (!channelsCreated) {
                val defaultNotifSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val defaultCallSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

                val notifAudioAttr =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                val callAudioAttr =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                val msgChannel =
                    NotificationChannel(
                        CHANNEL_MESSAGES,
                        "Telegram Messages",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Alerts for new Telegram messages when flip phone is closed"
                        enableVibration(true)
                        enableLights(true)
                        setSound(defaultNotifSound, notifAudioAttr)
                    }

                val msgSilentChannel =
                    NotificationChannel(
                        CHANNEL_MESSAGES_SILENT,
                        "Telegram Messages (Silent)",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Silent alerts for new Telegram messages"
                        setSound(null, null)
                        enableVibration(true)
                        enableLights(true)
                    }

                val callChannel =
                    NotificationChannel(
                        CHANNEL_CALLS,
                        "Telegram Voice Calls",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = "Incoming encrypted Telegram voice calls"
                        enableVibration(true)
                        enableLights(true)
                        setSound(defaultCallSound, callAudioAttr)
                    }

                val syncChannel =
                    NotificationChannel(
                        CHANNEL_BACKGROUND_SYNC,
                        "Background Flip-Closed Push Sync",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Keeps MTProto connection alive while the flip phone is closed"
                        setShowBadge(false)
                    }

                nm.createNotificationChannels(listOf(msgChannel, msgSilentChannel, callChannel, syncChannel))
                channelsCreated = true
            }
        }
    }

    fun showIncomingMessageNotification(
        context: Context,
        chatId: Long,
        chatTitle: String,
        senderName: String,
        messageText: String,
        isSoundMuted: Boolean = false,
        customSoundUri: String? = null,
    ) {
        showIncomingMessageNotification(
            context = context,
            notification =
                IncomingMessageNotification(
                    chatId = chatId,
                    chatTitle = chatTitle,
                    senderKey = senderName.ifBlank { chatId.toString() },
                    senderName = senderName,
                    messageText = messageText,
                    timestampMs = System.currentTimeMillis(),
                    isSoundMuted = isSoundMuted,
                    customSoundUri = customSoundUri,
                ),
        )
    }

    fun showIncomingMessageNotification(
        context: Context,
        notification: IncomingMessageNotification,
    ) {
        try {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val bufferedMessages =
                messageBuffer.append(
                    chatId = notification.chatId,
                    chatTitle = notification.chatTitle,
                    message =
                        BufferedNotificationMessage(
                            senderKey = notification.senderKey.ifBlank { notification.senderName.ifBlank { notification.chatId.toString() } },
                            senderName = notification.senderName,
                            text = notification.messageText,
                            timestampMs = notification.timestampMs,
                            isSelf = false,
                            showPreview = notification.showPreview,
                        ),
                )

            val channelId =
                resolveMessageChannel(
                    nm = nm,
                    chatId = notification.chatId,
                    chatTitle = notification.chatTitle,
                    isSoundMuted = notification.isSoundMuted,
                    customSoundUri = notification.customSoundUri,
                    vibrateEnabled = notification.vibrateEnabled,
                    showBadge = notification.showBadge,
                )

            val builder =
                buildMessageNotificationBuilder(
                    context = context,
                    channelId = channelId,
                    notification = notification,
                    messages = bufferedMessages,
                    onlyAlertOnce = false,
                )

            nm.notify(notification.chatId.hashCode(), builder.build())
            updateGroupSummary(context, nm)
            acquireWakeLock(context, WAKE_LOCK_MESSAGE_MS)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun appendRepliedMessage(
        context: Context,
        chatId: Long,
        chatTitle: String,
        replyText: String,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        try {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val resolvedTitle = chatTitle.ifBlank { messageBuffer.getChatTitle(chatId).orEmpty().ifBlank { "Telegram" } }
            val preserveShowPreview = messageBuffer.getMessages(chatId).lastOrNull()?.showPreview ?: true
            val bufferedMessages =
                messageBuffer.append(
                    chatId = chatId,
                    chatTitle = resolvedTitle,
                    message =
                        BufferedNotificationMessage(
                            senderKey = SELF_PERSON_KEY,
                            senderName = SELF_PERSON_NAME,
                            text = replyText,
                            timestampMs = timestampMs,
                            isSelf = true,
                            showPreview = preserveShowPreview,
                        ),
                )
            val notification =
                IncomingMessageNotification(
                    chatId = chatId,
                    chatTitle = resolvedTitle,
                    senderKey = SELF_PERSON_KEY,
                    senderName = SELF_PERSON_NAME,
                    messageText = replyText,
                    timestampMs = timestampMs,
                    isSoundMuted = true,
                    showPreview = preserveShowPreview,
                )
            val builder =
                buildMessageNotificationBuilder(
                    context = context,
                    channelId = CHANNEL_MESSAGES_SILENT,
                    notification = notification,
                    messages = bufferedMessages,
                    onlyAlertOnce = true,
                )
            nm.notify(chatId.hashCode(), builder.build())
            updateGroupSummary(context, nm)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun cancelMessageNotification(
        context: Context,
        chatId: Long,
    ) {
        messageBuffer.clearChat(chatId)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(chatId.hashCode())
            updateGroupSummary(context, nm)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun onMessageNotificationDismissed(
        context: Context,
        chatId: Long,
    ) {
        messageBuffer.clearChat(chatId)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            updateGroupSummary(context, nm)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun showIncomingCallNotification(
        context: Context,
        callId: Int,
        callerName: String,
        isVideo: Boolean = false,
    ) {
        try {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(context, callId, openIntent, pendingFlags)
            val answerPendingIntent =
                buildCallActionPendingIntent(
                    context = context,
                    action = NotificationActionReceiver.ACTION_ACCEPT_CALL,
                    callId = callId,
                    requestSalt = REQUEST_SALT_CALL_ACCEPT,
                )
            val declinePendingIntent =
                buildCallActionPendingIntent(
                    context = context,
                    action = NotificationActionReceiver.ACTION_DECLINE_CALL,
                    callId = callId,
                    requestSalt = REQUEST_SALT_CALL_DECLINE,
                )

            val notification =
                NotificationCompat.Builder(context, CHANNEL_CALLS)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(CallLabels.incomingTitle(isVideo))
                    .setContentText("$callerName is calling...")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .addAction(0, "Answer", answerPendingIntent)
                    .addAction(0, "Decline", declinePendingIntent)
                    .build()

            nm.notify(CALL_NOTIFICATION_ID_OFFSET + callId, notification)
            acquireWakeLock(context, WAKE_LOCK_CALL_MS)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun cancelCallNotification(
        context: Context,
        callId: Int,
    ) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(CALL_NOTIFICATION_ID_OFFSET + callId)
        } catch (ignored: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }
}

@VisibleForTesting
fun NotificationHelper.resetCustomChannelsAndWakeLockForTests() {
    registeredCustomChannels.clear()
    synchronized(wakeLockLock) {
        sharedWakeLock = null
        wakeLockExpiresAtElapsedMs = Long.MIN_VALUE
    }
}

fun NotificationHelper.deleteAllCustomChannels(context: Context) {
    registeredCustomChannels.clear()
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = runCatching { nm.notificationChannels }.getOrNull().orEmpty()
        for (channel in existing) {
            val id = channel?.id ?: continue
            if (id.startsWith(NotificationHelper.CHANNEL_CHAT_PREFIX) ||
                id.startsWith(NotificationHelper.CHANNEL_MSG_VERSIONED_PREFIX)
            ) {
                runCatching { nm.deleteNotificationChannel(id) }
            }
        }
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where NotificationManager is mocked
    }
}

fun NotificationHelper.cancelAllMessageNotifications(context: Context) {
    val activeChatIds = messageBuffer.activeChatIds()
    messageBuffer.clearAll()
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        for (chatId in activeChatIds) {
            nm.cancel(chatId.hashCode())
        }
        nm.cancel(NotificationHelper.SUMMARY_NOTIFICATION_ID)
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where NotificationManager is mocked
    }
}

private const val MISSED_CALL_NOTIFICATION_ID_BASE = 950000
private val postedMissedCallIds: MutableSet<Int> = Collections.synchronizedSet(mutableSetOf())

fun NotificationHelper.showMissedCallNotification(
    context: Context,
    callId: Int,
    callerName: String,
    isVideo: Boolean = false,
    callerUserId: Long = 0L,
) {
    try {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val notificationId = MISSED_CALL_NOTIFICATION_ID_BASE + callId
        val openIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, true)
            }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, notificationId, openIntent, pendingFlags)
        val isLocked = isPasscodeLocked(context)

        val builder =
            NotificationCompat.Builder(context, NotificationHelper.CHANNEL_MESSAGES)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(CallLabels.missedCallNotificationTitle(isVideo))
                .setContentText(CallLabels.missedCallNotificationText(callerName, isVideo))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

        if (isLocked) {
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        } else if (callerUserId > 0L) {
            val callBackIntent =
                Intent(context, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_CALL_BACK
                    putExtra(NotificationActionReceiver.EXTRA_CALL_ID, callId)
                    putExtra(NotificationActionReceiver.EXTRA_USER_ID, callerUserId)
                }
            val callBackPendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    callId * 31 + REQUEST_SALT_CALL_BACK,
                    callBackIntent,
                    pendingFlags,
                )
            val callBackAction =
                NotificationCompat.Action.Builder(0, "Call back", callBackPendingIntent)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_CALL)
                    .setShowsUserInterface(true)
                    .build()

            val messageIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, callerUserId)
                }
            val messagePendingIntent =
                PendingIntent.getActivity(
                    context,
                    callId * 31 + REQUEST_SALT_MISSED_MESSAGE,
                    messageIntent,
                    pendingFlags,
                )
            val messageAction =
                NotificationCompat.Action.Builder(0, "Message", messagePendingIntent)
                    .setShowsUserInterface(true)
                    .build()

            builder.addAction(callBackAction)
            builder.addAction(messageAction)
        }

        val notification = builder.build()

        postedMissedCallIds.add(notificationId)
        nm.notify(notificationId, notification)
        acquireWakeLock(context, WAKE_LOCK_MESSAGE_MS)
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where NotificationManager is mocked
    }
}

fun NotificationHelper.cancelMissedCallNotification(
    context: Context,
    callId: Int,
) {
    val notificationId = MISSED_CALL_NOTIFICATION_ID_BASE + callId
    postedMissedCallIds.remove(notificationId)
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(notificationId)
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where NotificationManager is mocked
    }
}

fun NotificationHelper.cancelMissedCallNotifications(context: Context) {
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val idsToCancel =
            synchronized(postedMissedCallIds) {
                val snapshot = postedMissedCallIds.toList()
                postedMissedCallIds.clear()
                snapshot
            }
        for (id in idsToCancel) {
            nm.cancel(id)
        }
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where NotificationManager is mocked
    }
}

private const val SELF_PERSON_KEY = "self"
private const val SELF_PERSON_NAME = "You"
private const val REQUEST_SALT_REPLY = 1
private const val REQUEST_SALT_MARK_READ = 2
private const val REQUEST_SALT_DISMISS = 3
private const val REQUEST_SALT_MUTE = 4
private const val REQUEST_SALT_CALL_ACCEPT = 11
private const val REQUEST_SALT_CALL_DECLINE = 12
private const val REQUEST_SALT_CALL_BACK = 13
private const val REQUEST_SALT_MISSED_MESSAGE = 14
private const val SUMMARY_OPEN_REQUEST_CODE = 4202
private const val SUMMARY_MARK_ALL_READ_REQUEST_CODE = 4203
private const val WAKE_LOCK_MESSAGE_MS = 3000L
private const val WAKE_LOCK_CALL_MS = 10000L

private val registeredCustomChannels = ConcurrentHashMap<Long, String>()
private val wakeLockLock = Any()
private var sharedWakeLock: PowerManager.WakeLock? = null
private var wakeLockExpiresAtElapsedMs: Long = Long.MIN_VALUE

internal fun deterministicChannelConfigHash(
    isSoundMuted: Boolean,
    soundUri: String?,
    vibrateEnabled: Boolean,
    showBadge: Boolean,
): String {
    val payload = "m=$isSoundMuted|u=${soundUri.orEmpty()}|v=$vibrateEnabled|b=$showBadge"
    var hash = 0x811c9dc5.toInt()
    for (ch in payload) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return String.format(java.util.Locale.US, "%08x", hash)
}

internal fun versionedChatChannelId(
    chatId: Long,
    isSoundMuted: Boolean,
    soundUri: String?,
    vibrateEnabled: Boolean,
    showBadge: Boolean,
): String {
    val hash = deterministicChannelConfigHash(isSoundMuted, soundUri, vibrateEnabled, showBadge)
    return "${NotificationHelper.CHANNEL_CHAT_PREFIX}${chatId}_$hash"
}

private fun deleteSupersededChatChannels(
    nm: NotificationManager,
    chatId: Long,
    keepChannelId: String?,
) {
    val previousId = registeredCustomChannels[chatId]
    if (previousId != null && previousId != keepChannelId) {
        runCatching { nm.deleteNotificationChannel(previousId) }
    }
    val legacyId = "${NotificationHelper.CHANNEL_CHAT_PREFIX}$chatId"
    val versionPrefix = "${NotificationHelper.CHANNEL_CHAT_PREFIX}${chatId}_"
    val existing = runCatching { nm.notificationChannels }.getOrNull().orEmpty()
    for (channel in existing) {
        val id = channel?.id ?: continue
        val belongsToChat = id == legacyId || id.startsWith(versionPrefix)
        if (belongsToChat && id != keepChannelId) {
            runCatching { nm.deleteNotificationChannel(id) }
        }
    }
}

private fun resolveMessageChannel(
    nm: NotificationManager,
    chatId: Long,
    chatTitle: String,
    isSoundMuted: Boolean,
    customSoundUri: String?,
    vibrateEnabled: Boolean = true,
    showBadge: Boolean = true,
): String {
    val normalizedSoundUri = if (isSoundMuted) null else customSoundUri?.takeIf { it.isNotBlank() }
    val usesStandardDefault = normalizedSoundUri == null && vibrateEnabled && showBadge
    if (usesStandardDefault) {
        synchronized(registeredCustomChannels) {
            deleteSupersededChatChannels(nm, chatId, keepChannelId = null)
            registeredCustomChannels.remove(chatId)
        }
        return if (isSoundMuted) NotificationHelper.CHANNEL_MESSAGES_SILENT else NotificationHelper.CHANNEL_MESSAGES
    }

    val channelId = versionedChatChannelId(chatId, isSoundMuted, normalizedSoundUri, vibrateEnabled, showBadge)
    if (registeredCustomChannels[chatId] == channelId) {
        return channelId
    }
    synchronized(registeredCustomChannels) {
        if (registeredCustomChannels[chatId] == channelId) {
            return channelId
        }
        deleteSupersededChatChannels(nm, chatId, keepChannelId = channelId)
        val audioAttrs =
            AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .build()
        val soundUri =
            when {
                isSoundMuted -> null
                normalizedSoundUri != null -> Uri.parse(normalizedSoundUri)
                else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }
        val chatChannel =
            NotificationChannel(
                channelId,
                "$chatTitle Notifications",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Custom notifications for $chatTitle"
                setSound(soundUri, if (soundUri != null) audioAttrs else null)
                enableVibration(vibrateEnabled)
                enableLights(true)
                setShowBadge(showBadge)
            }
        nm.createNotificationChannel(chatChannel)
        registeredCustomChannels[chatId] = channelId
    }
    return channelId
}

private fun applyNotificationAlertAndBadge(
    builder: NotificationCompat.Builder,
    notification: IncomingMessageNotification,
) {
    val builderDefaults =
        when {
            notification.isSoundMuted && !notification.vibrateEnabled -> 0
            notification.isSoundMuted -> NotificationCompat.DEFAULT_LIGHTS
            !notification.vibrateEnabled -> NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_LIGHTS
            else -> NotificationCompat.DEFAULT_ALL
        }
    builder
        .setDefaults(builderDefaults)
        .setBadgeIconType(
            if (notification.showBadge) {
                NotificationCompat.BADGE_ICON_SMALL
            } else {
                NotificationCompat.BADGE_ICON_NONE
            },
        )
    if (notification.showBadge && (notification.badgeCount ?: 0) > 0) {
        builder.setNumber(notification.badgeCount!!)
    } else if (!notification.showBadge) {
        builder.setNumber(0)
    }
    if (notification.isSoundMuted) {
        builder.setSound(null)
    } else if (!notification.customSoundUri.isNullOrBlank()) {
        builder.setSound(Uri.parse(notification.customSoundUri))
    }
    if (!notification.vibrateEnabled) {
        builder.setVibrate(longArrayOf(0L))
    }
}

private fun buildMessageNotificationBuilder(
    context: Context,
    channelId: String,
    notification: IncomingMessageNotification,
    messages: List<BufferedNotificationMessage>,
    onlyAlertOnce: Boolean,
): NotificationCompat.Builder {
    val openIntent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, notification.chatId)
        }
    val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    val pendingIntent = PendingIntent.getActivity(context, notification.chatId.toInt(), openIntent, pendingFlags)
    val contentTitle =
        if (notification.senderName.isNotBlank() && notification.senderName != notification.chatTitle) {
            "${notification.chatTitle} (${notification.senderName})"
        } else {
            notification.chatTitle
        }
    val isLocked = isPasscodeLocked(context)
    val redactPreview = isLocked || !notification.showPreview
    val displayText = if (redactPreview) NotificationHelper.REDACTED_MESSAGE_TEXT else notification.messageText
    val style = buildMessagingStyle(notification.chatId, notification.chatTitle, messages, redactPreview)

    val builder =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(contentTitle)
            .setContentText(displayText)
            .setWhen(notification.timestampMs)
            .setStyle(style)
            .setGroup(NotificationHelper.GROUP_KEY_MESSAGES)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setContentIntent(pendingIntent)
            .setDeleteIntent(buildDismissPendingIntent(context, notification.chatId))

    applyNotificationAlertAndBadge(builder, notification)

    if (isLocked) {
        builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
    } else {
        attachMessageActions(context, builder, notification.chatId, notification.chatTitle)
    }

    return builder
}

private fun buildMessagingStyle(
    chatId: Long,
    chatTitle: String,
    messages: List<BufferedNotificationMessage>,
    redactAll: Boolean = false,
): NotificationCompat.MessagingStyle {
    val selfPerson =
        Person.Builder()
            .setKey(SELF_PERSON_KEY)
            .setName(SELF_PERSON_NAME)
            .build()
    val style = NotificationCompat.MessagingStyle(selfPerson)
    if (chatTitle.isNotBlank()) {
        style.setConversationTitle(chatTitle)
    }
    val isGroupConversation =
        messages.any { !it.isSelf && it.senderName.isNotBlank() && it.senderName != chatTitle }
    style.setGroupConversation(isGroupConversation)

    for (entry in messages) {
        val person =
            if (entry.isSelf) {
                selfPerson
            } else {
                Person.Builder()
                    .setKey(entry.senderKey.ifBlank { entry.senderName.ifBlank { chatId.toString() } })
                    .setName(entry.senderName.ifBlank { chatTitle.ifBlank { "Telegram" } })
                    .build()
            }
        val entryText =
            if (redactAll || !entry.showPreview) {
                NotificationHelper.REDACTED_MESSAGE_TEXT
            } else {
                entry.text
            }
        style.addMessage(entryText, entry.timestampMs, person)
    }
    return style
}

private fun attachMessageActions(
    context: Context,
    builder: NotificationCompat.Builder,
    chatId: Long,
    chatTitle: String,
) {
    val replyIntent =
        Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_REPLY
            putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            putExtra(NotificationActionReceiver.EXTRA_CHAT_TITLE, chatTitle)
        }
    val replyPendingFlags =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
    val replyPendingIntent =
        PendingIntent.getBroadcast(
            context,
            chatRequestCode(chatId, REQUEST_SALT_REPLY),
            replyIntent,
            replyPendingFlags,
        )
    val remoteInput =
        RemoteInput.Builder(NotificationHelper.KEY_TEXT_REPLY)
            .setLabel("Reply")
            .setChoices(NotificationHelper.QUICK_REPLY_CHOICES.toTypedArray<CharSequence>())
            .build()
    val replyAction =
        NotificationCompat.Action.Builder(0, "Reply", replyPendingIntent)
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()

    val markReadIntent =
        Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_READ
            putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
        }
    val markReadPendingIntent =
        PendingIntent.getBroadcast(
            context,
            chatRequestCode(chatId, REQUEST_SALT_MARK_READ),
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    val markReadAction =
        NotificationCompat.Action.Builder(0, "Mark as read", markReadPendingIntent)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

    val muteIntent =
        Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MUTE_CHAT
            putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            putExtra(
                NotificationActionReceiver.EXTRA_MUTE_DURATION_SECONDS,
                NotificationHelper.QUICK_MUTE_DURATION_SECONDS,
            )
        }
    val mutePendingIntent =
        PendingIntent.getBroadcast(
            context,
            chatRequestCode(chatId, REQUEST_SALT_MUTE),
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    val muteAction =
        NotificationCompat.Action.Builder(0, "Mute 1h", mutePendingIntent)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE)
            .setShowsUserInterface(false)
            .build()

    builder.addAction(replyAction)
    builder.addAction(markReadAction)
    builder.addAction(muteAction)
}

private fun buildDismissPendingIntent(
    context: Context,
    chatId: Long,
): PendingIntent {
    val dismissIntent =
        Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS_MESSAGE
            putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
        }
    return PendingIntent.getBroadcast(
        context,
        chatRequestCode(chatId, REQUEST_SALT_DISMISS),
        dismissIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun updateGroupSummary(
    context: Context,
    nm: NotificationManager,
) {
    val summaries = NotificationHelper.messageBuffer.activeSummaries()
    if (summaries.size < 2) {
        nm.cancel(NotificationHelper.SUMMARY_NOTIFICATION_ID)
        return
    }

    val isLocked = isPasscodeLocked(context)
    val totalMessages = summaries.sumOf { it.messageCount }
    val summaryText = "$totalMessages new messages from ${summaries.size} chats"
    val inboxStyle =
        NotificationCompat.InboxStyle()
            .setBigContentTitle("TeleFlip")
            .setSummaryText(summaryText)
    for (chatSummary in summaries) {
        val lineSender = chatSummary.chatTitle.ifBlank { chatSummary.latestMessage.senderName }
        val lineText =
            if (isLocked || !chatSummary.showPreview) {
                NotificationHelper.REDACTED_MESSAGE_TEXT
            } else {
                chatSummary.latestMessage.text
            }
        inboxStyle.addLine("$lineSender: $lineText")
    }

    val openIntent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    val openPendingIntent =
        PendingIntent.getActivity(
            context,
            SUMMARY_OPEN_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    val summaryBuilder =
        NotificationCompat.Builder(context, NotificationHelper.CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("TeleFlip")
            .setContentText(summaryText)
            .setStyle(inboxStyle)
            .setGroup(NotificationHelper.GROUP_KEY_MESSAGES)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
    if (isLocked) {
        summaryBuilder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
    } else {
        val markAllReadIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MARK_ALL_READ
            }
        val markAllReadPendingIntent =
            PendingIntent.getBroadcast(
                context,
                SUMMARY_MARK_ALL_READ_REQUEST_CODE,
                markAllReadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val markAllReadAction =
            NotificationCompat.Action.Builder(0, "Mark all read", markAllReadPendingIntent)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
        summaryBuilder.addAction(markAllReadAction)
    }
    val summaryNotification = summaryBuilder.build()

    nm.notify(NotificationHelper.SUMMARY_NOTIFICATION_ID, summaryNotification)
}

private fun buildCallActionPendingIntent(
    context: Context,
    action: String,
    callId: Int,
    requestSalt: Int,
): PendingIntent {
    val intent =
        Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_CALL_ID, callId)
        }
    return PendingIntent.getBroadcast(
        context,
        callId * 31 + requestSalt,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun chatRequestCode(
    chatId: Long,
    salt: Int,
): Int = chatId.hashCode() * 31 + salt

private fun isPasscodeLocked(context: Context): Boolean = runCatching { PasscodeManager.isLocked(context) }.getOrDefault(false)

private fun acquireWakeLock(
    context: Context,
    timeoutMs: Long,
) {
    if (timeoutMs <= 0L) return
    try {
        synchronized(wakeLockLock) {
            val wl =
                sharedWakeLock ?: run {
                    val appContext = context.applicationContext ?: context
                    val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                    pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "teleflip:notification_wake").apply {
                        setReferenceCounted(false)
                    }.also {
                        sharedWakeLock = it
                    }
                }
            val requestedExpiryMs = SystemClock.elapsedRealtime() + timeoutMs
            if (wakeLockExpiresAtElapsedMs >= requestedExpiryMs) {
                return
            }
            wl.acquire(timeoutMs)
            wakeLockExpiresAtElapsedMs = requestedExpiryMs
        }
    } catch (ignored: Throwable) {
        // Safe no-op in headless unit tests where PowerManager is unavailable
    }
}
