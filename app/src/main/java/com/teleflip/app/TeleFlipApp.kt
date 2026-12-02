package com.teleflip.app

import android.app.Application
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.update.UpdateCheckWorker
import org.telegram.messenger.ApplicationLoader

class TeleFlipApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ApplicationLoader.applicationContext = this
        com.teleflip.app.storage.FallbackMediaResolver.applicationContext = this
        NotificationHelper.ensureChannels(this)

        // Daily self-update check (1.0.7): KEEP means one schedule only.
        UpdateCheckWorker.enqueueDaily(this)

        val telegramManager = TelegramManager.getInstance(this)
        if (telegramManager.backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(this, true)
        }

        val imageCacheDir = StorageManager.getCacheDirectory(this).resolve("image_cache")
        val imageLoader =
            ImageLoader
                .Builder(this)
                .diskCache {
                    DiskCache
                        .Builder()
                        .directory(imageCacheDir)
                        .build()
                }.components {
                    add(TgsDecoder.Factory())
                    add(VideoFrameDecoder.Factory())
                    if (Build.VERSION.SDK_INT >= 28) {
                        add(ImageDecoderDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                }.build()
        Coil.setImageLoader(imageLoader)
    }
}
