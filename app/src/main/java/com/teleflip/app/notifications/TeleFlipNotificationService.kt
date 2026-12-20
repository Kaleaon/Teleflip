package com.teleflip.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

class TeleFlipNotificationService : Service() {
    private val networkTypeLock = Any()
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var telephonyManager: TelephonyManager? = null
    private var telephonyManagerInitialized = false
    private var lastNetworkTypeClass: Class<out TdApi.NetworkType>? = null

    companion object {
        private const val FG_NOTIFICATION_ID = 4201

        fun startOrStop(
            context: Context,
            enabled: Boolean,
        ) {
            try {
                val intent = Intent(context, TeleFlipNotificationService::class.java)
                if (enabled) {
                    context.startForegroundService(intent)
                } else {
                    context.stopService(intent)
                }
            } catch (_: Throwable) {
            }
        }
    }

    @android.annotation.SuppressLint("ForegroundServiceType")
    override fun onCreate() {
        super.onCreate()
        try {
            NotificationHelper.ensureChannels(this)
            val openIntent = Intent(this, MainActivity::class.java)
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)

            val notification =
                NotificationCompat.Builder(this, NotificationHelper.CHANNEL_BACKGROUND_SYNC)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("TeleFlip Active")
                    .setContentText("Listening for messages & calls while flip is closed")
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .setContentIntent(pendingIntent)
                    .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    FG_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(FG_NOTIFICATION_ID, notification)
            }

            registerNetworkCallback()
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        try {
            val telegramManager = TelegramManager.getInstance(applicationContext)
            telegramManager.start()
            connectivityManager?.let { updateCurrentNetworkType(it) }
        } catch (_: Throwable) {
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            val telegramManager = TelegramManager.getInstance(applicationContext)
            if (telegramManager.backgroundPushEnabled) {
                val restartIntent = Intent(applicationContext, TeleFlipNotificationService::class.java)
                val restartPending =
                    PendingIntent.getService(
                        applicationContext,
                        1,
                        restartIntent,
                        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
                    )
                val alarmService = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                alarmService?.set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + 1000L,
                    restartPending,
                )
            }
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterNetworkCallback()
        try {
            val telegramManager = TelegramManager.getInstance(applicationContext)
            if (!telegramManager.backgroundPushEnabled) {
                telegramManager.stop()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @androidx.annotation.VisibleForTesting
    internal fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            connectivityManager = cm
            updateCurrentNetworkType(cm)
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        updateCurrentNetworkType(cm)
                    }

                    override fun onLost(network: Network) {
                        updateCurrentNetworkType(cm)
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        updateCurrentNetworkType(networkCapabilities)
                    }
                }
            networkCallback = callback
            cm.registerDefaultNetworkCallback(callback)
        } catch (_: Throwable) {
        }
    }

    private fun unregisterNetworkCallback() {
        try {
            networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        } catch (_: Throwable) {
        }
        networkCallback = null
        synchronized(networkTypeLock) {
            lastNetworkTypeClass = null
        }
    }

    private fun updateCurrentNetworkType(cm: ConnectivityManager) {
        try {
            dispatchNetworkType(getTdNetworkType(cm))
        } catch (_: Throwable) {
        }
    }

    private fun updateCurrentNetworkType(caps: NetworkCapabilities) {
        try {
            dispatchNetworkType(getTdNetworkType(caps))
        } catch (_: Throwable) {
        }
    }

    private fun dispatchNetworkType(type: TdApi.NetworkType) {
        val typeClass = type.javaClass
        synchronized(networkTypeLock) {
            if (lastNetworkTypeClass == typeClass) {
                return
            }
            lastNetworkTypeClass = typeClass
        }
        val telegramManager = TelegramManager.getInstance(applicationContext)
        telegramManager.setNetworkType(type)
    }

    private fun getCachedTelephonyManager(): TelephonyManager? =
        synchronized(networkTypeLock) {
            if (!telephonyManagerInitialized) {
                telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                telephonyManagerInitialized = true
            }
            telephonyManager
        }

    private fun getTdNetworkType(cm: ConnectivityManager): TdApi.NetworkType {
        val activeNetwork = cm.activeNetwork ?: return TdApi.NetworkTypeNone()
        val caps = cm.getNetworkCapabilities(activeNetwork)
        return getTdNetworkType(caps)
    }

    private fun getTdNetworkType(caps: NetworkCapabilities?): TdApi.NetworkType {
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return TdApi.NetworkTypeNone()
        }
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> TdApi.NetworkTypeWiFi()
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val tm = getCachedTelephonyManager()
                if (tm?.isNetworkRoaming == true) {
                    TdApi.NetworkTypeMobileRoaming()
                } else {
                    TdApi.NetworkTypeMobile()
                }
            }
            else -> TdApi.NetworkTypeOther()
        }
    }
}
