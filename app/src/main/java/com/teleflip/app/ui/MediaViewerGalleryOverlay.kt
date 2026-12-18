package com.teleflip.app.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel

/**
 * Renders the optional left/right step indicators and compact dot counter
 * inside [MediaViewerDialog]'s stage when browsing a multi-photo gallery
 * (e.g., user profile photo history). Hidden for single-item and video views.
 */
internal object MediaViewerGalleryOverlay {
    private const val MAX_DOTS = 12
    private const val DOT_SIZE_DP = 6
    private const val DOT_MARGIN_DP = 3
    private const val ACTIVE_ALPHA = 1.0f
    private const val DISABLED_ALPHA = 0.35f

    data class PlaylistUpdateResult(
        val playlist: List<MessageModel>,
        val shouldApplyToCurrent: Boolean,
        val currentTarget: MessageModel?,
    )

    fun bind(
        root: View?,
        onStep: (Int) -> Unit,
    ) {
        root?.findViewById<View>(R.id.tv_viewer_prev_indicator)?.setOnClickListener { onStep(-1) }
        root?.findViewById<View>(R.id.tv_viewer_next_indicator)?.setOnClickListener { onStep(1) }
    }

    fun applyHeaderAndStage(
        root: View?,
        tvTitle: TextView?,
        titleProvider: ((MessageModel, Int, Int) -> String)?,
        currentMessage: MessageModel,
        playlistIndex: Int,
        playlistSize: Int,
        isVideoMedia: Boolean,
    ) {
        if (titleProvider != null) {
            tvTitle?.text = titleProvider.invoke(currentMessage, playlistIndex, playlistSize.coerceAtLeast(1))
        }
        val stage = root?.findViewById<View>(R.id.layout_viewer_stage) ?: return
        update(stage, playlistSize, playlistIndex, isVideoMedia)
    }

    fun applyPlaylistFileUpdate(
        playlist: List<MessageModel>,
        playlistIndex: Int,
        currentMessage: MessageModel,
        updated: MessageModel,
    ): PlaylistUpdateResult {
        val updatedPath = updated.mediaFilePath
        if (playlist.isEmpty() || updated.mediaFileId == 0 || updatedPath.isNullOrBlank()) {
            return PlaylistUpdateResult(playlist, shouldApplyToCurrent = true, currentTarget = null)
        }
        val nextPlaylist =
            playlist.map { item ->
                if (item.mediaFileId == updated.mediaFileId) item.copy(mediaFilePath = updatedPath) else item
            }
        val matchesCurrent = currentMessage.id == updated.id || currentMessage.mediaFileId == updated.mediaFileId
        val target = nextPlaylist.getOrNull(playlistIndex)?.takeIf { matchesCurrent && it.mediaFileId == updated.mediaFileId }
        return PlaylistUpdateResult(nextPlaylist, shouldApplyToCurrent = matchesCurrent, currentTarget = target)
    }

    fun update(
        root: View,
        playlistSize: Int,
        playlistIndex: Int,
        isVideoMedia: Boolean,
    ) {
        val prevView = root.findViewById<View>(R.id.tv_viewer_prev_indicator)
        val nextView = root.findViewById<View>(R.id.tv_viewer_next_indicator)
        val dotsContainer = root.findViewById<LinearLayout>(R.id.layout_viewer_dots)

        val showGalleryChrome = playlistSize > 1 && !isVideoMedia
        if (!showGalleryChrome) {
            prevView?.visibility = View.GONE
            nextView?.visibility = View.GONE
            dotsContainer?.visibility = View.GONE
            return
        }

        prevView?.visibility = View.VISIBLE
        prevView?.alpha = if (playlistIndex > 0) ACTIVE_ALPHA else DISABLED_ALPHA
        nextView?.visibility = View.VISIBLE
        nextView?.alpha = if (playlistIndex < playlistSize - 1) ACTIVE_ALPHA else DISABLED_ALPHA

        if (dotsContainer == null) return
        if (playlistSize > MAX_DOTS) {
            dotsContainer.visibility = View.GONE
            return
        }

        dotsContainer.visibility = View.VISIBLE
        dotsContainer.removeAllViews()
        val ctx = dotsContainer.context
        val dotPx = dpToPx(ctx, DOT_SIZE_DP)
        val marginPx = dpToPx(ctx, DOT_MARGIN_DP)
        val activeColor = resolveThemeColor(ctx, R.attr.tfFocus, 0xFF00E5FF.toInt())
        val inactiveColor = resolveThemeColor(ctx, R.attr.tfTextSecondary, 0xFF5A6577.toInt())

        for (i in 0 until playlistSize) {
            val dot =
                View(ctx).apply {
                    layoutParams =
                        LinearLayout.LayoutParams(dotPx, dotPx).apply {
                            setMargins(marginPx, 0, marginPx, 0)
                        }
                    background =
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(if (i == playlistIndex) activeColor else inactiveColor)
                        }
                }
            dotsContainer.addView(dot)
        }
    }

    private fun dpToPx(
        context: Context,
        dp: Int,
    ): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun resolveThemeColor(
        context: Context,
        attrRes: Int,
        fallback: Int,
    ): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, typedValue, true)) {
            typedValue.data
        } else {
            fallback
        }
    }
}
