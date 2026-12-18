package com.teleflip.app.ui

import android.graphics.BitmapFactory
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import coil.transform.CircleCropTransformation
import com.teleflip.app.media.TgsDecoder
import java.io.File

/**
 * Calculates an optimal [BitmapFactory.Options.inSampleSize] value based on requested display dimensions.
 */
fun calculateInSampleSize(
    options: BitmapFactory.Options,
    reqWidth: Int,
    reqHeight: Int,
): Int {
    val height = options.outHeight
    val width = options.outWidth
    var inSampleSize = 1

    if (reqWidth <= 0 || reqHeight <= 0 || height <= 0 || width <= 0) {
        return inSampleSize
    }

    if (height > reqHeight || width > reqWidth) {
        val halfHeight = height / 2
        val halfWidth = width / 2

        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }

    return inSampleSize
}

/**
 * Cancels any active Coil image request on this [ImageView] and clears its drawable
 * so decoded bitmaps are released promptly.
 */
fun ImageView.clearCoilImage() {
    dispose()
    setImageDrawable(null)
}

/**
 * Safely detaches the [RecyclerView.Adapter] when the receiver is non-null and has an
 * adapter attached, allowing ViewHolders to recycle and release image resources.
 */
fun RecyclerView?.detachAdapter() {
    if (this != null && adapter != null) {
        adapter = null
    }
}

/**
 * Extension function for [ImageView] to handle loading circular avatars or falling back to letter initials.
 *
 * @param path The local file path to the avatar image.
 * @param fallbackLetters The letter initials to display if the avatar image is unavailable.
 * @param fallbackTextView Optional [TextView] used to display fallback letter initials.
 */
fun ImageView.loadCircularAvatarOrFallback(
    path: String?,
    fallbackLetters: String?,
    fallbackTextView: TextView?,
) {
    if (path.isNullOrEmpty()) {
        clearCoilImage()
        visibility = View.GONE
        fallbackTextView?.visibility = View.VISIBLE
        fallbackTextView?.text = fallbackLetters ?: ""
        return
    }

    try {
        val file = File(path)
        visibility = View.VISIBLE
        load(file) {
            // 40dp slot: cap the decode instead of letting Coil
            // size from a not-yet-laid-out recycled view (render
            // audit Dec 12 2026 — full-size avatar decodes on a
            // 48 MiB heap while scrolling).
            size(AVATAR_DECODE_PX, AVATAR_DECODE_PX)
            transformations(CircleCropTransformation())
            listener(
                onSuccess = { _, _ ->
                    visibility = View.VISIBLE
                    fallbackTextView?.visibility = View.GONE
                },
                onError = { _, _ ->
                    com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
                    visibility = View.GONE
                    fallbackTextView?.visibility = View.VISIBLE
                    fallbackTextView?.text = fallbackLetters ?: ""
                },
            )
        }
    } catch (_: Throwable) {
        com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
        visibility = View.GONE
        fallbackTextView?.visibility = View.VISIBLE
        fallbackTextView?.text = fallbackLetters ?: ""
    }
}

/**
 * Placeholder shown in the chat row when a photo, sticker, or animated GIF
 * file is on disk but Coil cannot decode it. The row's Center key opens the
 * viewer, which re-issues the load from the same file — that is the retry.
 */
const val MEDIA_LOAD_FAILED_TEXT = "🖼 Picture — couldn't load · Center to retry"

/**
 * Extension function for [ImageView] to load photos, stickers, and animated GIFs safely.
 *
 * On a decode failure the view is never hidden: it stays visible and the
 * failure is shown as text in [errorTextView] (when supplied) so the row
 * explains itself instead of going blank. Pass the row's media label
 * (MessageAdapter's tvMedia) as [errorTextView]; callers without a label
 * (the sticker/GIF pickers) leave it null and keep the empty-slot behaviour.
 */
fun ImageView.loadMediaFromFile(
    path: String?,
    errorTextView: TextView? = null,
    maxWidthPx: Int? = null,
    maxHeightPx: Int? = null,
) {
    if (path.isNullOrEmpty()) {
        clearCoilImage()
        visibility = View.GONE
        return
    }

    try {
        val file = File(path)
        val (decodeWidthPx, decodeHeightPx) =
            resolveMediaDecodeBoundsPx(
                density = resources.displayMetrics.density,
                layoutWidthPx = layoutParams?.width ?: 0,
                layoutHeightPx = layoutParams?.height ?: 0,
                maxWidthPx = maxWidthPx,
                maxHeightPx = maxHeightPx,
            )
        visibility = View.VISIBLE
        load(file) {
            // Scale decode bounds to the display density and target slot
            // size while capping at 480x360 so recycled views never decode
            // full-resolution files into the heap.
            size(decodeWidthPx, decodeHeightPx)
            setParameter(TgsDecoder.PARAM_STATIC_FRAME, true)
            listener(
                onSuccess = { _, _ ->
                    visibility = View.VISIBLE
                },
                onError = { _, _ ->
                    com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
                    showMediaLoadFailed(errorTextView)
                },
            )
        }
    } catch (_: Throwable) {
        com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
        showMediaLoadFailed(errorTextView)
    }
}

internal fun resolveMediaDecodeBoundsPx(
    density: Float,
    layoutWidthPx: Int = 0,
    layoutHeightPx: Int = 0,
    maxWidthPx: Int? = null,
    maxHeightPx: Int? = null,
): Pair<Int, Int> {
    val effectiveDensity = if (density.isFinite() && density > 0f) density else 1f
    val defaultWidthPx = (DEFAULT_MEDIA_SLOT_WIDTH_DP * effectiveDensity).toInt()
    val defaultHeightPx = (DEFAULT_MEDIA_SLOT_HEIGHT_DP * effectiveDensity).toInt()
    val resolvedWidthPx =
        when {
            maxWidthPx != null && maxWidthPx > 0 -> maxWidthPx
            layoutWidthPx > 0 -> layoutWidthPx
            else -> defaultWidthPx
        }.coerceIn(1, MEDIA_DECODE_WIDTH_PX)
    val resolvedHeightPx =
        when {
            maxHeightPx != null && maxHeightPx > 0 -> maxHeightPx
            layoutHeightPx > 0 -> layoutHeightPx
            else -> defaultHeightPx
        }.coerceIn(1, MEDIA_DECODE_HEIGHT_PX)
    return resolvedWidthPx to resolvedHeightPx
}

private const val AVATAR_DECODE_PX = 120
private const val DEFAULT_MEDIA_SLOT_WIDTH_DP = 160
private const val DEFAULT_MEDIA_SLOT_HEIGHT_DP = 120
private const val MEDIA_DECODE_WIDTH_PX = 480
private const val MEDIA_DECODE_HEIGHT_PX = 360

private fun ImageView.showMediaLoadFailed(errorTextView: TextView?) {
    setImageDrawable(null)
    visibility = View.VISIBLE
    contentDescription = MEDIA_LOAD_FAILED_TEXT
    errorTextView?.let {
        it.text = MEDIA_LOAD_FAILED_TEXT
        it.visibility = View.VISIBLE
    }
}
