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
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.calls.CallLabels
import java.util.Collections

object NotificationHelper {
    const val CHANNEL_MESSAGES = "teleflip_messages"
    const val CHANNEL_MESSAGES_SILENT = "teleflip_messages_silent"
    const val CHANNEL_CALLS = "teleflip_calls"
    const val CHANNEL_BACKGROUND_SYNC = "teleflip_bg_sync"
    const val CHANNEL_CHAT_PREFIX = "teleflip_chat_"
    const val EXTRA_OPEN_CHAT_ID = "extra_open_chat_id"
    const val EXTRA_OPEN_CALLS_MISSED = "extra_open_calls_missed"
    private const val MISSED_CALL_NOTIFICATION_ID_BASE = 950000

    private val postedMissedCallIds: MutableSet<Int> = Collections.synchronizedSet(mutableSetOf())

    @Volatile
    private var channelsCreated = false

    @VisibleForTesting
    fun resetChannelsCreatedForTests() {
        channelsCreated = false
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
        try {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_CHAT_ID, chatId)
                }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(context, chatId.toInt(), openIntent, pendingFlags)

            val channelId =
                if (isSoundMuted) {
                    CHANNEL_MESSAGES_SILENT
                } else if (!customSoundUri.isNullOrBlank()) {
                    val perChatChannelId = "${CHANNEL_CHAT_PREFIX}$chatId"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val uri = Uri.parse(customSoundUri)
                        val audioAttrs =
                            AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .build()
                        val chatChannel =
                            NotificationChannel(
                                perChatChannelId,
                                "$chatTitle Notifications",
                                NotificationManager.IMPORTANCE_HIGH,
                            ).apply {
                                description = "Custom notifications for $chatTitle"
                                setSound(uri, audioAttrs)
                                enableVibration(true)
                                enableLights(true)
                            }
                        nm.createNotificationChannel(chatChannel)
                    }
                    perChatChannelId
                } else {
                    CHANNEL_MESSAGES
                }

            val contentTitle = if (senderName.isNotBlank() && senderName != chatTitle) "$chatTitle ($senderName)" else chatTitle
            val builder =
                NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(contentTitle)
                    .setContentText(messageText)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)

            if (isSoundMuted) {
                builder.setSound(null)
                builder.setDefaults(0)
            } else if (!customSoundUri.isNullOrBlank()) {
                builder.setSound(Uri.parse(customSoundUri))
            }

            nm.notify(chatId.hashCode(), builder.build())
            acquireWakeLock(context, 3000L)
        } catch (_: Throwable) {
            // Safe no-op in headless unit tests where NotificationManager is mocked
        }
    }

    fun cancelMessageNotification(
        context: Context,
        chatId: Long,
    ) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(chatId.hashCode())
        } catch (_: Throwable) {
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
                    .build()

            nm.notify(900000 + callId, notification)
            acquireWakeLock(context, 10000L)
        } catch (_: Throwable) {
        }
    }

    fun showMissedCallNotification(
        context: Context,
        callId: Int,
        callerName: String,
        isVideo: Boolean = false,
    ) {
        try {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val notificationId = MISSED_CALL_NOTIFICATION_ID_BASE + callId
            val openIntent =
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_CALLS_MISSED, true)
                }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(context, notificationId, openIntent, pendingFlags)

            val notification =
                NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(CallLabels.missedCallNotificationTitle(isVideo))
                    .setContentText(CallLabels.missedCallNotificationText(callerName, isVideo))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()

            postedMissedCallIds.add(notificationId)
            nm.notify(notificationId, notification)
            acquireWakeLock(context, 3000L)
        } catch (_: Throwable) {
        }
    }

    fun cancelMissedCallNotifications(context: Context) {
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
        } catch (_: Throwable) {
        }
    }

    private fun acquireWakeLock(
        context: Context,
        timeoutMs: Long,
    ) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "teleflip:notification_wake")
            wl?.setReferenceCounted(false)
            wl?.acquire(timeoutMs)
        } catch (_: Throwable) {
        }
    }
}
