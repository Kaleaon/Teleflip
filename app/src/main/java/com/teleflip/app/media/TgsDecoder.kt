package com.teleflip.app.media

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.Dimension
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import okio.ByteString.Companion.toByteString
import java.util.zip.GZIPInputStream

/** Telegram's TGS stickers are gzip-compressed Lottie compositions. */
class TgsDecoder(
    private val result: SourceResult,
    private val options: Options? = null,
) : Decoder {
    override suspend fun decode(): DecodeResult {
        val staticBounds = resolveStaticFrameBounds(options)
        val cacheKey =
            if (staticBounds != null) {
                null
            } else {
                result.source.fileOrNull()?.toString() ?: options?.diskCacheKey
            }
        val composition =
            GZIPInputStream(result.source.source().inputStream()).use {
                LottieCompositionFactory.fromJsonInputStreamSync(it, cacheKey).value
            } ?: error("Unable to decode Telegram animated sticker")

        if (options != null && staticBounds != null) {
            return decodeStaticFrame(composition, options, staticBounds.first, staticBounds.second)
        }

        val reduceMotion = options?.context?.let { AnimationMotionPolicy.shouldReduceMotion(it) } == true
        val drawable =
            LottieDrawable().apply {
                setComposition(composition)
                repeatCount = if (reduceMotion) 0 else ValueAnimator.INFINITE
                if (reduceMotion) {
                    progress = 0f
                }
            }
        return DecodeResult(drawable, false)
    }

    private fun resolveStaticFrameBounds(options: Options?): Pair<Int, Int>? {
        if (options?.parameters?.value<Boolean>(PARAM_STATIC_FRAME) != true) return null
        val requestedWidth = (options.size.width as? Dimension.Pixels)?.px ?: return null
        val requestedHeight = (options.size.height as? Dimension.Pixels)?.px ?: return null
        if (requestedWidth <= 0 || requestedHeight <= 0) return null
        return requestedWidth to requestedHeight
    }

    private fun decodeStaticFrame(
        composition: LottieComposition,
        options: Options,
        requestedWidth: Int,
        requestedHeight: Int,
    ): DecodeResult {
        val srcWidth = composition.bounds.width()
        val srcHeight = composition.bounds.height()
        val (targetWidth, targetHeight) =
            if (srcWidth > 0 && srcHeight > 0) {
                val scale =
                    minOf(
                        requestedWidth.toFloat() / srcWidth,
                        requestedHeight.toFloat() / srcHeight,
                        1f,
                    )
                (srcWidth * scale).toInt().coerceIn(1, requestedWidth) to
                    (srcHeight * scale).toInt().coerceIn(1, requestedHeight)
            } else {
                requestedWidth to requestedHeight
            }
        val lottieDrawable =
            LottieDrawable().apply {
                setComposition(composition)
                progress = 0f
                setBounds(0, 0, targetWidth, targetHeight)
            }
        val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        lottieDrawable.draw(canvas)
        val isSampled = srcWidth > targetWidth || srcHeight > targetHeight
        return DecodeResult(BitmapDrawable(options.context.resources, bitmap), isSampled)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val signature = byteArrayOf(0x1f, 0x8b.toByte()).toByteString()
            return if (result.source.source().rangeEquals(0, signature)) TgsDecoder(result, options) else null
        }
    }

    companion object {
        const val PARAM_STATIC_FRAME = "teleflip_tgs_static_frame"
    }
}
