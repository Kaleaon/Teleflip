// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.teleflip.app.R
import com.teleflip.app.media.AnimatedDrawableController
import java.util.Locale

internal data class PhotoSoftkeyActionSpec(
    val leftLabel: String,
    val onLeft: () -> Unit,
    val stageCenterLabel: String,
    val onStageCenter: () -> Unit,
)

/**
 * Coordinates animated drawable playback (GIFs, animated TGS stickers, and
 * VideoView fallback GIFs displayed in `iv_viewer_photo`) inside
 * [MediaViewerDialog], updating the focusable pause/play control, `tvZoomBadge`,
 * softkeys, and TalkBack state descriptions.
 */
@Suppress("LongParameterList")
internal class MediaViewerAnimationController(
    private val context: Context,
    private val ivPhoto: ImageView?,
    private val tvZoomBadge: TextView?,
    internal val btnAnimPlayPause: Button?,
    private val btnVideoPlayPause: Button?,
    private val isVideoMedia: () -> Boolean,
    private val zoomLevel: () -> Float,
    private val refreshSoftkeys: () -> Unit,
    private val ensureFocusValid: () -> Unit,
    private val announce: (String) -> Unit,
) {
    private val controller = AnimatedDrawableController(ivPhoto)

    val isAnimated: Boolean
        get() = controller.isAnimated

    val isPlaying: Boolean
        get() = controller.isPlaying

    fun onPhotoDrawableLoaded() {
        if (!controller.isAnimated) {
            btnAnimPlayPause?.visibility = View.GONE
            return
        }
        controller.applyInitialMotionPolicy(context)
        syncUiState(announceTransition = false)
        ensureFocusValid()
    }

    fun toggle(): Boolean {
        if (!controller.isAnimated) return false
        controller.toggle()
        syncUiState(announceTransition = true)
        return controller.isPlaying
    }

    fun restart() {
        if (!controller.isAnimated) return
        controller.restart()
        syncUiState(announceTransition = true)
    }

    fun reset() {
        controller.stop()
        btnAnimPlayPause?.visibility = View.GONE
    }

    fun stop() {
        controller.stop()
    }

    fun updateButtonVisibility() {
        val showPhotoAnimButton = controller.isAnimated && !isVideoMedia()
        btnAnimPlayPause?.visibility = if (showPhotoAnimButton) View.VISIBLE else View.GONE
    }

    fun resolvePhotoSoftkeys(
        onOptions: (() -> Unit)?,
        cycleZoomIn: () -> Unit,
    ): PhotoSoftkeyActionSpec {
        if (!controller.isAnimated) {
            return PhotoSoftkeyActionSpec(
                leftLabel = if (onOptions != null) "Actions" else "Zoom",
                onLeft = onOptions ?: cycleZoomIn,
                stageCenterLabel = "Zoom",
                onStageCenter = cycleZoomIn,
            )
        }
        val animLabel = if (controller.isPlaying) "Pause" else "Play"
        val toggleAction: () -> Unit = { toggle() }
        return PhotoSoftkeyActionSpec(
            leftLabel = if (onOptions != null) "Actions" else animLabel,
            onLeft = onOptions ?: toggleAction,
            stageCenterLabel = if (onOptions != null) animLabel else "Zoom",
            onStageCenter = if (onOptions != null) toggleAction else cycleZoomIn,
        )
    }

    fun syncUiState(announceTransition: Boolean) {
        if (!controller.isAnimated) {
            btnAnimPlayPause?.visibility = View.GONE
            return
        }
        val playing = controller.isPlaying
        val buttonText = if (playing) "⏸ Pause" else "▶ Play"
        val stateDesc =
            context.getString(
                if (playing) R.string.cd_animation_state_playing else R.string.cd_animation_state_paused,
            )

        updateButtonVisibility()
        applyButtonState(btnAnimPlayPause, buttonText, stateDesc)
        if (isVideoMedia()) {
            applyButtonState(btnVideoPlayPause, buttonText, stateDesc)
        }

        tvZoomBadge?.text = formatAnimationBadge(playing, zoomLevel())
        ivPhoto?.let { ViewCompat.setStateDescription(it, stateDesc) }
        tvZoomBadge?.let { ViewCompat.setStateDescription(it, stateDesc) }

        refreshSoftkeys()
        if (announceTransition) {
            announce(stateDesc)
        }
    }

    private fun applyButtonState(
        button: Button?,
        text: String,
        stateDesc: String,
    ) {
        button ?: return
        button.text = text
        ViewCompat.setStateDescription(button, stateDesc)
    }

    private fun formatAnimationBadge(
        playing: Boolean,
        currentZoom: Float,
    ): String =
        when {
            !playing && currentZoom > 1.0f -> String.format(Locale.US, "%.1fx · Paused ⏸", currentZoom)
            !playing -> "Paused ⏸"
            currentZoom > 1.0f -> String.format(Locale.US, "%.1fx ▶", currentZoom)
            else -> "Playing ▶"
        }

    companion object {
        @Suppress("LongParameterList")
        fun bindMediaViewer(
            dialog: Dialog,
            ivPhoto: ImageView?,
            tvZoomBadge: TextView?,
            btnVideoPlayPause: Button?,
            isVideoMedia: () -> Boolean,
            zoomLevel: () -> Float,
            refreshSoftkeys: () -> Unit,
            ensureFocusValid: () -> Unit,
            announce: (String) -> Unit,
        ): MediaViewerAnimationController {
            val btnAnim = dialog.findViewById<Button>(R.id.btn_anim_play_pause)
            val controller =
                MediaViewerAnimationController(
                    context = dialog.context,
                    ivPhoto = ivPhoto,
                    tvZoomBadge = tvZoomBadge,
                    btnAnimPlayPause = btnAnim,
                    btnVideoPlayPause = btnVideoPlayPause,
                    isVideoMedia = isVideoMedia,
                    zoomLevel = zoomLevel,
                    refreshSoftkeys = refreshSoftkeys,
                    ensureFocusValid = ensureFocusValid,
                    announce = announce,
                )
            btnAnim?.apply {
                contentDescription = "Play or pause animation"
                setOnClickListener { controller.toggle() }
            }
            return controller
        }
    }
}
