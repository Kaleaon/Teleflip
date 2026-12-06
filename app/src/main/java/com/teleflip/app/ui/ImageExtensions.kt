package com.teleflip.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import coil.dispose
import coil.load
import coil.transform.CircleCropTransformation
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
 * Decodes a bitmap from file path with downsampling calculated using display bounds.
 */
fun decodeSampledBitmapFromFile(
    filePath: String,
    reqWidth: Int,
    reqHeight: Int,
    context: android.content.Context? = null,
): Bitmap? {
    return try {
        val resolvedPath = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, filePath) ?: filePath
        val file = File(resolvedPath)
        if (!file.exists()) return null

        val options =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
        BitmapFactory.decodeFile(resolvedPath, options)

        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
        options.inJustDecodeBounds = false

        BitmapFactory.decodeFile(resolvedPath, options)
    } catch (_: Throwable) {
        null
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
        dispose()
        setImageDrawable(null)
        visibility = View.GONE
        fallbackTextView?.visibility = View.VISIBLE
        fallbackTextView?.text = fallbackLetters ?: ""
        return
    }

    try {
        val resolvedPath = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, path) ?: path
        val file = File(resolvedPath)
        visibility = View.VISIBLE
        load(file) {
            transformations(CircleCropTransformation())
            listener(
                onSuccess = { _, _ ->
                    visibility = View.VISIBLE
                    fallbackTextView?.visibility = View.GONE
                },
                onError = { _, _ ->
                    visibility = View.GONE
                    fallbackTextView?.visibility = View.VISIBLE
                    fallbackTextView?.text = fallbackLetters ?: ""
                },
            )
        }
    } catch (_: Throwable) {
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
) {
    if (path.isNullOrEmpty()) {
        dispose()
        setImageDrawable(null)
        visibility = View.GONE
        return
    }

    try {
        val resolvedPath = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, path) ?: path
        val file = File(resolvedPath)
        visibility = View.VISIBLE
        load(file) {
            listener(
                onSuccess = { _, _ ->
                    visibility = View.VISIBLE
                },
                onError = { _, _ ->
                    showMediaLoadFailed(errorTextView)
                },
            )
        }
    } catch (_: Throwable) {
        showMediaLoadFailed(errorTextView)
    }
}

private fun ImageView.showMediaLoadFailed(errorTextView: TextView?) {
    setImageDrawable(null)
    visibility = View.VISIBLE
    contentDescription = MEDIA_LOAD_FAILED_TEXT
    errorTextView?.let {
        it.text = MEDIA_LOAD_FAILED_TEXT
        it.visibility = View.VISIBLE
    }
}
