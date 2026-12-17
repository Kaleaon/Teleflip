package com.teleflip.app.calls

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.telegram.TelegramManager

class CallAudioService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private val wakeLockRefreshRunnable =
        object : Runnable {
            override fun run() {
                if (destroyed) return
                val lock = wakeLock ?: return
                if (TelegramManager.getInstance(this@CallAudioService).hasOngoingCall) {
                    lock.acquire(WAKE_LOCK_TIMEOUT_MS)
                    mainHandler.postDelayed(this, WAKE_LOCK_REFRESH_INTERVAL_MS)
                } else if (lock.isHeld) {
                    lock.release()
                }
            }
        }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Ongoing calls", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val end = PendingIntent.getService(this, 1, Intent(this, CallAudioService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(
            4201,
            NotificationCompat.Builder(
                this,
                CHANNEL,
            ).setSmallIcon(
                R.mipmap.ic_launcher,
            ).setContentTitle(
                "TeleFlip call",
            ).setContentText("Call in progress").setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL).setContentIntent(open).addAction(0, "End call", end).build(),
        )
        wakeLock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TeleFlip:Call")
                .apply {
                    setReferenceCounted(false)
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
        mainHandler.postDelayed(wakeLockRefreshRunnable, WAKE_LOCK_REFRESH_INTERVAL_MS)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == END) {
            val manager = TelegramManager.getInstance(this)
            manager.endCurrentCall()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        mainHandler.removeCallbacks(wakeLockRefreshRunnable)
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
        TelegramManager.getInstance(this).onCallAudioServiceStopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "ongoing_call_audio"
        private const val END = "com.teleflip.app.END_CALL"
        internal const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
        internal const val WAKE_LOCK_REFRESH_INTERVAL_MS = 8 * 60 * 1000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CallAudioService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallAudioService::class.java))
        }
    }
}
