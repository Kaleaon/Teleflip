// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import coil.dispose
import coil.load
import coil.request.CachePolicy
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.DownloadProgress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Hardened modal viewer for view-once photos and videos.
 *
 * Applies [WindowManager.LayoutParams.FLAG_SECURE], omits save controls
 * and video resume persistence, dispatches [onOpenContent] once upon
 * media load, and closes automatically if TDLib marks the message expired.
 */
class ViewOnceMediaDialog(
    context: Context,
    private var message: MessageModel,
    private val onOpenContent: (chatId: Long, messageId: Long) -> Unit,
    private val onRequestDownload: (Int) -> Unit,
    private val messageUpdates: StateFlow<Map<Long, List<MessageModel>>>? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val downloadProgress: StateFlow<Map<Int, DownloadProgress>>? = null,
    private val onRetryDownload: (Int) -> Unit = onRequestDownload,
) : BaseDialog(context) {
    internal val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main + dialogJob +
                CoroutineFailureHandler.handler("ViewOnceMediaDialog"),
        )
    private var mediaResolveJob: Job? = null
    private var progressJob: Job? = null

    internal val videoAudioController =
        VideoAudioController(
            context = context,
            onTransientLoss = { pauseVideoPlayback() },
            onFullLoss = { stopVideoForFocusLoss() },
            onAnnounce = { text -> AccessibilityAnnouncer.announce(window?.decorView, text) },
        )

    private var tvSender: TextView? = null
    private var ivPhoto: ImageView? = null
    private var vvVideo: VideoView? = null
    private var tvStatus: TextView? = null
    private var downloadViews: MediaViewerDownloadViews? = null
    private var tvZoomBadge: TextView? = null
    private var layoutProgress: View? = null
    private var pbProgress: ProgressBar? = null
    private var tvTime: TextView? = null

    private val zoomSteps = listOf(1.0f, 1.5f, 2.0f)
    private val panStepPx = 48f
    private var isVideoPlaying = false
    private var contentOpenedDispatched = false
    private var downloadRequested = false
    private var isMediaDownloaded = false
    private var currentDownloadState: ViewerDownloadState = ViewerDownloadState(ViewerDownloadPhase.IDLE)

    private val videoKeyActions =
        MediaViewerVideoKeyActions(
            togglePlayback = ::toggleVideoPlayback,
            cycleSpeed = {},
            toggleMute = videoAudioController::toggleVideoMute,
            restart = ::restartVideo,
            adjustVolume = videoAudioController::adjustVideoVolume,
            seekBy = ::seekVideoBy,
        )

    private val photoKeyActions =
        MediaViewerPhotoKeyActions(
            zoomIn = ::cycleZoom,
            zoomOut = ::zoomOut,
            reset = ::resetZoomAndPan,
            panBy = ::panBy,
            panStepPx = panStepPx,
        )

    var zoomLevel: Float = 1.0f
        private set
    var panX: Float = 0f
        private set
    var panY: Float = 0f
        private set

    private val isVideoMedia: Boolean
        get() = message.mediaType == MediaType.VIDEO

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.dialog_view_once_media)
        setupDismissKeys()

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        tvSender = findViewById(R.id.tv_view_once_sender)
        ivPhoto = findViewById(R.id.iv_view_once_photo)
        vvVideo = findViewById(R.id.vv_view_once_video)
        tvStatus = findViewById(R.id.tv_view_once_status)
        downloadViews =
            MediaViewerDownloadViews(
                container = findViewById(R.id.layout_view_once_download_status),
                tvTitle = tvStatus,
                tvDetail = findViewById(R.id.tv_view_once_download_detail),
                progressBar = findViewById(R.id.pb_view_once_download_progress),
                tvBytes = findViewById(R.id.tv_view_once_download_bytes),
                tvPrompt = findViewById(R.id.tv_view_once_download_prompt),
            )
        tvZoomBadge = findViewById(R.id.tv_view_once_zoom_badge)
        layoutProgress = findViewById(R.id.layout_view_once_progress)
        pbProgress = findViewById(R.id.pb_view_once_progress)
        tvTime = findViewById(R.id.tv_view_once_time)

        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        val tvLeft = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = findViewById<TextView>(R.id.tv_softkey_right)
        if (tvLeft != null && tvCenter != null && tvRight != null) {
            softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)
        }

        tvSender?.text = message.senderName.ifBlank { "View Once" }
        updateSoftkeys()
        bindMedia()
        observeMessageUpdates()
        observeDownloadProgress()
    }

    private fun observeDownloadProgress() {
        val progressFlow = downloadProgress ?: return
        dialogScope.launch {
            progressFlow.collect { progressMap ->
                val fileId = message.mediaFileId
                if (!isMediaDownloaded && fileId > 0 && !message.isExpiredMedia) {
                    val state =
                        MediaViewerDownloadController.resolveForFile(
                            fileId = fileId,
                            progressMap = progressMap,
                            isFileReady = false,
                            mediaLabel = "view-once media",
                        )
                    applyDownloadState(state)
                }
            }
        }
    }

    private fun applyDownloadState(state: ViewerDownloadState) {
        currentDownloadState = state
        if (state.phase != ViewerDownloadPhase.IDLE) {
            ivPhoto?.visibility = View.GONE
            vvVideo?.visibility = View.GONE
            layoutProgress?.visibility = View.GONE
        }
        downloadViews?.renderDownloadState(context, state)
        updateSoftkeys()
    }

    private fun retryActiveDownload() {
        val fileId = message.mediaFileId
        if (fileId <= 0) return
        applyDownloadState(MediaViewerDownloadController.pendingDownloadState(fileId, "view-once media"))
        onRetryDownload(fileId)
    }

    private fun observeMessageUpdates() {
        val updates = messageUpdates ?: return
        dialogScope.launch {
            updates.collect { map ->
                val latest = map[message.chatId]?.find { it.id == message.id } ?: return@collect
                val pathChanged = latest.mediaFilePath != message.mediaFilePath
                message = latest
                if (latest.isExpiredMedia) {
                    dismiss()
                } else if (pathChanged && !latest.mediaFilePath.isNullOrBlank()) {
                    bindMedia()
                }
            }
        }
    }

    private fun bindMedia() {
        mediaResolveJob?.cancel()
        mediaResolveJob = null
        val currentMessage = message
        val path = currentMessage.mediaFilePath
        if (currentMessage.isExpiredMedia) {
            showStatus("This view-once media has expired")
        } else if (path.isNullOrBlank()) {
            showDownloadingAndRequestIfNeeded(currentMessage)
        } else {
            mediaResolveJob =
                dialogScope.launch {
                    val fileExists = withContext(ioDispatcher) { File(path).isFile }
                    if (!isActive || isStaleMessage(currentMessage)) return@launch
                    if (!fileExists) {
                        showDownloadingAndRequestIfNeeded(currentMessage)
                        return@launch
                    }

                    isMediaDownloaded = true
                    currentDownloadState = ViewerDownloadState(ViewerDownloadPhase.IDLE)
                    downloadViews?.hide()
                    if (isVideoMedia) {
                        ivPhoto?.visibility = View.GONE
                        bindVideo(path)
                    } else {
                        vvVideo?.visibility = View.GONE
                        bindPhoto(path)
                    }
                }
        }
    }

    private fun isStaleMessage(expected: MessageModel): Boolean =
        message.id != expected.id ||
            message.mediaFilePath != expected.mediaFilePath ||
            message.isExpiredMedia

    private fun showDownloadingAndRequestIfNeeded(currentMessage: MessageModel) {
        isMediaDownloaded = false
        val state =
            MediaViewerDownloadController.resolveForFile(
                fileId = currentMessage.mediaFileId,
                progressMap = downloadProgress?.value.orEmpty(),
                isFileReady = false,
                mediaLabel = "view-once media",
            )
        applyDownloadState(state)
        if (!downloadRequested && currentMessage.mediaFileId > 0) {
            downloadRequested = true
            onRequestDownload(currentMessage.mediaFileId)
        }
    }

    private fun bindPhoto(path: String) {
        val photoView = ivPhoto ?: return
        layoutProgress?.visibility = View.GONE
        val metrics = context.resources.displayMetrics
        photoView.visibility = View.VISIBLE
        photoView.load(File(path)) {
            size(
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
            )
            memoryCachePolicy(CachePolicy.DISABLED)
            diskCachePolicy(CachePolicy.DISABLED)
            allowHardware(false)
            listener(
                onSuccess = { _, _ ->
                    downloadViews?.hide()
                    photoView.visibility = View.VISIBLE
                    applyTransform()
                    updateSoftkeys()
                    notifyContentOpenedOnce()
                },
                onError = { _, _ ->
                    photoView.visibility = View.GONE
                    showStatus("Unable to display view-once photo")
                    updateSoftkeys()
                },
            )
        }
        applyTransform()
        updateSoftkeys()
    }

    private fun bindVideo(path: String) {
        val videoView = vvVideo ?: return
        layoutProgress?.visibility = View.VISIBLE
        updateProgressUI(currentMs = 0, totalMs = 0)
        videoView.visibility = View.VISIBLE
        videoView.setVideoURI(Uri.fromFile(File(path)))
        videoView.setOnPreparedListener { mp ->
            mp.isLooping = false
            videoAudioController.requestVideoAudioFocus()
            isVideoPlaying = true
            videoView.start()
            updateProgressUI()
            startProgressTracking()
            notifyContentOpenedOnce()
            updateSoftkeys()
        }
        videoView.setOnCompletionListener {
            stopProgressTracking()
            val totalMs = videoView.duration
            updateProgressUI(currentMs = totalMs, totalMs = totalMs)
            isVideoPlaying = false
            videoAudioController.abandonVideoAudioFocus()
            updateSoftkeys()
        }
        videoView.setOnErrorListener { _, _, _ ->
            stopProgressTracking()
            isVideoPlaying = false
            videoAudioController.abandonVideoAudioFocus()
            showStatus("Unable to play view-once video")
            updateSoftkeys()
            true
        }
        updateSoftkeys()
    }

    private fun showStatus(statusText: String) {
        ivPhoto?.visibility = View.GONE
        vvVideo?.visibility = View.GONE
        layoutProgress?.visibility = View.GONE
        downloadViews?.showPlainStatus(context, statusText)
    }

    private fun notifyContentOpenedOnce() {
        if (contentOpenedDispatched) return
        contentOpenedDispatched = true
        onOpenContent(message.chatId, message.id)
    }

    private fun updateSoftkeys() {
        val manager = softkeyManager ?: return
        if (currentDownloadState.canRetry && message.mediaFileId > 0) {
            manager.update(
                left = "",
                center = currentDownloadState.centerSoftkeyLabel ?: "Retry",
                right = "Close",
                onLeft = null,
                onCenter = { retryActiveDownload() },
                onRight = { dismiss() },
            )
            return
        }
        if (isVideoMedia) {
            manager.update(
                left = "Restart",
                center = if (isVideoPlaying) "Pause" else "Play",
                right = "Close",
                onLeft = { restartVideo() },
                onCenter = { toggleVideoPlayback() },
                onRight = { dismiss() },
            )
        } else {
            manager.update(
                left = "Zoom",
                center = "Reset",
                right = "Close",
                onLeft = { cycleZoom() },
                onCenter = { resetZoomAndPan() },
                onRight = { dismiss() },
            )
        }
    }

    internal fun cycleZoom() {
        if (isVideoMedia) return
        val currentIdx = zoomSteps.indexOfFirst { it == zoomLevel }
        zoomLevel = zoomSteps[(currentIdx + 1) % zoomSteps.size]
        if (zoomLevel == 1.0f) {
            panX = 0f
            panY = 0f
        }
        applyTransform()
    }

    internal fun zoomOut() {
        if (isVideoMedia) return
        val currentIdx = zoomSteps.indexOfFirst { it == zoomLevel }
        val prevIdx = if (currentIdx > 0) currentIdx - 1 else 0
        zoomLevel = zoomSteps[prevIdx]
        if (zoomLevel == 1.0f) {
            panX = 0f
            panY = 0f
        }
        applyTransform()
    }

    internal fun resetZoomAndPan() {
        if (isVideoMedia) return
        zoomLevel = 1.0f
        panX = 0f
        panY = 0f
        applyTransform()
    }

    private fun panBy(
        dx: Float,
        dy: Float,
    ) {
        if (isVideoMedia || zoomLevel <= 1.0f) return
        val maxPan = 200f * (zoomLevel - 1.0f)
        panX = (panX + dx).coerceIn(-maxPan, maxPan)
        panY = (panY + dy).coerceIn(-maxPan, maxPan)
        applyTransform()
    }

    private fun applyTransform() {
        ivPhoto?.scaleX = zoomLevel
        ivPhoto?.scaleY = zoomLevel
        ivPhoto?.translationX = panX
        ivPhoto?.translationY = panY
        if (zoomLevel > 1.0f) {
            tvZoomBadge?.text = String.format(Locale.US, "• %.1fx", zoomLevel)
            tvZoomBadge?.visibility = View.VISIBLE
        } else {
            tvZoomBadge?.visibility = View.GONE
        }
    }

    internal fun startProgressTracking() {
        stopProgressTracking()
        progressJob =
            dialogScope.launch {
                while (isActive) {
                    updateProgressUI()
                    delay(PROGRESS_POLL_INTERVAL_MS)
                }
            }
    }

    internal fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }

    internal fun updateProgressUI(
        currentMs: Int = vvVideo?.currentPosition ?: 0,
        totalMs: Int = vvVideo?.duration ?: 0,
    ) {
        val pb = pbProgress ?: return
        val tv = tvTime ?: return

        if (totalMs <= 0) {
            pb.max = 100
            pb.progress = 0
            tv.setText(R.string.ui_mediaviewerdialog_v_0_00_0_00)
        } else {
            pb.max = totalMs
            val safeCurrent = currentMs.coerceIn(0, totalMs)
            pb.progress = safeCurrent
            tv.text = tv.context.getString(R.string.ui_mediaviewerdialog_text_2, formatTimeMs(safeCurrent), formatTimeMs(totalMs))
        }
    }

    internal fun formatTimeMs(ms: Int): String {
        val safeMs = ms.coerceAtLeast(0)
        val totalSec = safeMs / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    internal fun seekVideoBy(deltaMs: Int) {
        val videoView = vvVideo ?: return
        val duration = videoView.duration
        if (duration <= 0) {
            updateProgressUI(currentMs = 0, totalMs = 0)
            return
        }
        val target = (videoView.currentPosition + deltaMs).coerceIn(0, duration)
        videoView.seekTo(target)
        updateProgressUI(currentMs = target, totalMs = duration)
    }

    private fun toggleVideoPlayback() {
        val videoView = vvVideo ?: return
        if (isVideoPlaying) {
            videoView.pause()
            isVideoPlaying = false
            stopProgressTracking()
            updateProgressUI()
        } else {
            videoView.start()
            isVideoPlaying = true
            updateProgressUI()
            startProgressTracking()
        }
        updateSoftkeys()
    }

    private fun restartVideo() {
        val videoView = vvVideo ?: return
        videoView.seekTo(0)
        videoView.start()
        isVideoPlaying = true
        updateProgressUI(currentMs = 0, totalMs = videoView.duration)
        startProgressTracking()
        updateSoftkeys()
    }

    private fun pauseVideoPlayback() {
        if (!isVideoPlaying) return
        vvVideo?.pause()
        isVideoPlaying = false
        stopProgressTracking()
        updateProgressUI()
        updateSoftkeys()
    }

    private fun stopVideoForFocusLoss() {
        stopVideoPlayback()
        videoAudioController.abandonVideoAudioFocus()
        updateSoftkeys()
    }

    private fun stopVideoPlayback() {
        stopProgressTracking()
        isVideoPlaying = false
        try {
            vvVideo?.stopPlayback()
        } catch (ignored: Exception) {
            android.util.Log.d("ViewOnceMediaDialog", "stopPlayback ignored: ${ignored.message}")
        }
    }

    private fun releaseResources() {
        mediaResolveJob?.cancel()
        mediaResolveJob = null
        stopProgressTracking()
        vvVideo?.setOnPreparedListener(null)
        vvVideo?.setOnCompletionListener(null)
        vvVideo?.setOnErrorListener(null)
        stopVideoPlayback()
        videoAudioController.abandonVideoAudioFocus()
        ivPhoto?.dispose()
        ivPhoto?.setImageDrawable(null)
        dialogJob.cancelChildren()
    }

    private fun isHandledMediaKey(
        keyCode: Int,
        shortcutsEnabled: Boolean,
    ): Boolean {
        val allowed = if (isVideoMedia) VIDEO_HANDLED_KEYS else PHOTO_HANDLED_KEYS
        return keyCode in allowed && KeypadShortcutPolicy.allowsShortcutKey(keyCode, shortcutsEnabled)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (softkeyManager?.handleKeyEvent(event.keyCode, event) == true) return true
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        val handled =
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    val isInitialDown = event.repeatCount == 0
                    if (isVideoMedia) {
                        handleMediaViewerVideoKey(event.keyCode, isInitialDown, videoKeyActions, shortcutsEnabled)
                    } else {
                        handleMediaViewerPhotoKey(event.keyCode, isInitialDown, photoKeyActions, shortcutsEnabled)
                    }
                }
                KeyEvent.ACTION_UP -> isHandledMediaKey(event.keyCode, shortcutsEnabled)
                else -> false
            }
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    public override fun onStop() {
        releaseResources()
        super.onStop()
    }

    override fun dismiss() {
        releaseResources()
        super.dismiss()
    }

    companion object {
        private const val PROGRESS_POLL_INTERVAL_MS = 250L

        private val VIDEO_HANDLED_KEYS =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_0,
            )

        private val PHOTO_HANDLED_KEYS =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_2,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_8,
            )
    }
}
