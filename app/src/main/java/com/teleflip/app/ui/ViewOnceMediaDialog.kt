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
import android.widget.TextView
import android.widget.VideoView
import coil.dispose
import coil.load
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
) : BaseDialog(context) {
    private val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main + dialogJob +
                CoroutineFailureHandler.handler("ViewOnceMediaDialog"),
        )

    private var tvSender: TextView? = null
    private var ivPhoto: ImageView? = null
    private var vvVideo: VideoView? = null
    private var tvStatus: TextView? = null
    private var tvZoomBadge: TextView? = null

    private val zoomSteps = listOf(1.0f, 1.5f, 2.0f)
    private val panStepPx = 48f
    private var isVideoPlaying = false
    private var contentOpenedDispatched = false
    private var downloadRequested = false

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
        tvZoomBadge = findViewById(R.id.tv_view_once_zoom_badge)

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
    }

    private fun observeMessageUpdates() {
        val updates = messageUpdates ?: return
        dialogScope.launch {
            updates.collect { map ->
                val latest = map[message.chatId]?.find { it.id == message.id } ?: return@collect
                val pathChanged = latest.mediaFilePath != message.mediaFilePath
                message = latest
                if (latest.isExpiredMedia) {
                    stopVideoPlayback()
                    ivPhoto?.dispose()
                    ivPhoto?.setImageDrawable(null)
                    dismiss()
                } else if (pathChanged && !latest.mediaFilePath.isNullOrBlank()) {
                    bindMedia()
                }
            }
        }
    }

    private fun bindMedia() {
        if (message.isExpiredMedia) {
            showStatus("This view-once media has expired")
            return
        }
        val path = message.mediaFilePath
        if (path.isNullOrBlank() || !File(path).isFile) {
            showStatus("Downloading view-once media…")
            if (!downloadRequested && message.mediaFileId > 0) {
                downloadRequested = true
                onRequestDownload(message.mediaFileId)
            }
            return
        }

        tvStatus?.visibility = View.GONE
        if (isVideoMedia) {
            ivPhoto?.visibility = View.GONE
            bindVideo(path)
        } else {
            vvVideo?.visibility = View.GONE
            bindPhoto(path)
        }
        notifyContentOpenedOnce()
    }

    private fun bindPhoto(path: String) {
        val photoView = ivPhoto ?: return
        photoView.visibility = View.VISIBLE
        photoView.load(File(path)) {
            allowHardware(false)
        }
        applyTransform()
        updateSoftkeys()
    }

    private fun bindVideo(path: String) {
        val videoView = vvVideo ?: return
        videoView.visibility = View.VISIBLE
        videoView.setVideoURI(Uri.fromFile(File(path)))
        videoView.setOnPreparedListener { mp ->
            mp.isLooping = false
            isVideoPlaying = true
            videoView.start()
            updateSoftkeys()
        }
        videoView.setOnCompletionListener {
            isVideoPlaying = false
            updateSoftkeys()
        }
        videoView.setOnErrorListener { _, _, _ ->
            isVideoPlaying = false
            showStatus("Unable to play view-once video")
            true
        }
        updateSoftkeys()
    }

    private fun showStatus(statusText: String) {
        ivPhoto?.visibility = View.GONE
        vvVideo?.visibility = View.GONE
        tvStatus?.text = statusText
        tvStatus?.visibility = View.VISIBLE
    }

    private fun notifyContentOpenedOnce() {
        if (contentOpenedDispatched) return
        contentOpenedDispatched = true
        onOpenContent(message.chatId, message.id)
    }

    private fun updateSoftkeys() {
        val manager = softkeyManager ?: return
        if (isVideoMedia) {
            manager.update(
                left = if (isVideoPlaying) "Pause" else "Play",
                center = "Restart",
                right = "Close",
                onLeft = { toggleVideoPlayback() },
                onCenter = { restartVideo() },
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

    private fun toggleVideoPlayback() {
        val videoView = vvVideo ?: return
        if (isVideoPlaying) {
            videoView.pause()
            isVideoPlaying = false
        } else {
            videoView.start()
            isVideoPlaying = true
        }
        updateSoftkeys()
    }

    private fun restartVideo() {
        val videoView = vvVideo ?: return
        videoView.seekTo(0)
        videoView.start()
        isVideoPlaying = true
        updateSoftkeys()
    }

    private fun stopVideoPlayback() {
        isVideoPlaying = false
        try {
            vvVideo?.stopPlayback()
        } catch (ignored: Exception) {
            android.util.Log.d("ViewOnceMediaDialog", "stopPlayback ignored: ${ignored.message}")
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled =
            if (event.action == KeyEvent.ACTION_DOWN && !isVideoMedia && zoomLevel > 1.0f) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        panBy(panStepPx, 0f)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        panBy(-panStepPx, 0f)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        panBy(0f, panStepPx)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        panBy(0f, -panStepPx)
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    override fun dismiss() {
        stopVideoPlayback()
        ivPhoto?.dispose()
        ivPhoto?.setImageDrawable(null)
        dialogJob.cancelChildren()
        super.dismiss()
    }
}
