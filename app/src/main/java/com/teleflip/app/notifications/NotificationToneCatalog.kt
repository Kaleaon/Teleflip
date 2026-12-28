package com.teleflip.app.notifications

import android.content.Context
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class NotificationToneOption(
    val title: String,
    val uri: String?,
    val isSilent: Boolean = false,
)

interface TonePreviewHandle {
    fun play()

    fun stop()
}

object NotificationToneCatalog {
    const val LABEL_DEFAULT = "Default"
    const val LABEL_SILENT = "Silent"
    const val LABEL_CUSTOM = "Custom Tone"

    @VisibleForTesting
    @Volatile
    internal var testTonesProvider: ((Context) -> List<NotificationToneOption>)? = null

    fun baseOptions(): List<NotificationToneOption> =
        listOf(
            NotificationToneOption(title = LABEL_DEFAULT, uri = null, isSilent = false),
            NotificationToneOption(title = LABEL_SILENT, uri = null, isSilent = true),
        )

    suspend fun loadNotificationTones(
        context: Context,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): List<NotificationToneOption> =
        withContext(ioDispatcher) {
            queryDeviceNotificationTones(context)
        }

    fun queryDeviceNotificationTones(context: Context): List<NotificationToneOption> {
        val provider = testTonesProvider
        if (provider != null) {
            return provider(context)
        }
        val tones = ArrayList<NotificationToneOption>()
        tones.addAll(baseOptions())
        val seenUris = HashSet<String>()
        runCatching {
            val manager = RingtoneManager(context.applicationContext ?: context)
            manager.setType(RingtoneManager.TYPE_NOTIFICATION)
            manager.cursor?.use { cursor ->
                while (cursor.moveToNext()) {
                    val position = cursor.position
                    val uriStr = manager.getRingtoneUri(position)?.toString()?.takeIf { it.isNotBlank() } ?: continue
                    if (seenUris.add(uriStr)) {
                        val title =
                            cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                                ?.trim()
                                ?.takeIf { it.isNotEmpty() }
                                ?: LABEL_CUSTOM
                        tones.add(NotificationToneOption(title = title, uri = uriStr, isSilent = false))
                    }
                }
            }
        }
        return tones
    }

    fun resolveToneLabel(
        context: Context,
        uriString: String?,
        isSoundMuted: Boolean,
    ): String {
        if (isSoundMuted) return LABEL_SILENT
        if (uriString.isNullOrBlank()) return LABEL_DEFAULT
        val provider = testTonesProvider
        if (provider != null) {
            return provider(context).firstOrNull { it.uri == uriString }?.title ?: LABEL_CUSTOM
        }
        return runCatching {
            val appCtx = context.applicationContext ?: context
            val ringtone = RingtoneManager.getRingtone(appCtx, Uri.parse(uriString))
            ringtone?.getTitle(appCtx)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull() ?: LABEL_CUSTOM
    }
}

class NotificationTonePreviewPlayer(
    private val context: Context,
    private val previewDurationMs: Long = DEFAULT_PREVIEW_DURATION_MS,
    private val handleFactory: (Context, Uri) -> TonePreviewHandle? = ::createAndroidPreviewHandle,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeHandle: TonePreviewHandle? = null
    private var stopRunnable: Runnable? = null

    fun playPreview(option: NotificationToneOption): Boolean {
        stop()
        if (option.isSilent) return false
        val targetUri =
            if (!option.uri.isNullOrBlank()) {
                Uri.parse(option.uri)
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            } ?: return false
        val handle = runCatching { handleFactory(context, targetUri) }.getOrNull() ?: return false
        activeHandle = handle
        runCatching { handle.play() }
        val stopTask = Runnable { stop() }
        stopRunnable = stopTask
        mainHandler.postDelayed(stopTask, previewDurationMs)
        return true
    }

    fun stop() {
        stopRunnable?.let { mainHandler.removeCallbacks(it) }
        stopRunnable = null
        val handle = activeHandle
        activeHandle = null
        if (handle != null) {
            runCatching { handle.stop() }
        }
    }

    companion object {
        const val DEFAULT_PREVIEW_DURATION_MS = 3000L

        private fun createAndroidPreviewHandle(
            context: Context,
            uri: Uri,
        ): TonePreviewHandle? {
            val appCtx = context.applicationContext ?: context
            val ringtone: Ringtone = RingtoneManager.getRingtone(appCtx, uri) ?: return null
            return object : TonePreviewHandle {
                override fun play() {
                    ringtone.play()
                }

                override fun stop() {
                    if (ringtone.isPlaying) {
                        ringtone.stop()
                    }
                }
            }
        }
    }
}
