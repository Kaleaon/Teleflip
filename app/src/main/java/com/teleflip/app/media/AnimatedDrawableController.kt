// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.os.Build
import android.widget.ImageView
import coil.drawable.ScaleDrawable
import com.airbnb.lottie.LottieDrawable

/**
 * Shared playback controller for animated drawables displayed in an [ImageView].
 *
 * Supports:
 * - [LottieDrawable] (TGS stickers): preserves frame position via
 *   [LottieDrawable.pauseAnimation] and [LottieDrawable.resumeAnimation] (WCAG 2.2 G4).
 * - API 28+ [AnimatedImageDrawable] (`ImageDecoderDecoder`) and pre-API 28 Coil
 *   [Animatable] drawables (`GifDecoder`): stops and restarts cleanly (WCAG 2.2 G186).
 */
class AnimatedDrawableController(
    private val drawableProvider: () -> Drawable?,
) {
    constructor(imageView: ImageView?) : this({ imageView?.drawable })

    private var playingState: Boolean = false

    val isAnimated: Boolean
        get() = resolveAnimatedTarget(drawableProvider()) != null

    val isPlaying: Boolean
        get() {
            val target = resolveAnimatedTarget(drawableProvider()) ?: return false
            return when (target) {
                is AnimatedTarget.Lottie -> target.drawable.isAnimating || playingState
                is AnimatedTarget.AnimatedImage ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        target.drawable.isRunning || playingState
                    } else {
                        playingState
                    }
                is AnimatedTarget.GenericAnimatable -> target.animatable.isRunning || playingState
            }
        }

    /**
     * Applies [AnimationMotionPolicy] to the currently loaded drawable.
     * When reduced motion is active, pauses on frame 0; otherwise ensures playback is running.
     * Returns `true` if an animated drawable is active and currently playing.
     */
    fun applyInitialMotionPolicy(context: Context): Boolean {
        val target = resolveAnimatedTarget(drawableProvider())
        if (target == null) {
            playingState = false
            return false
        }
        if (AnimationMotionPolicy.shouldReduceMotion(context)) {
            pauseAtFirstFrame()
            return false
        }
        play()
        return true
    }

    fun play(): Boolean {
        val target = resolveAnimatedTarget(drawableProvider()) ?: return false
        when (target) {
            is AnimatedTarget.Lottie -> {
                target.drawable.repeatCount = ValueAnimator.INFINITE
                target.drawable.setIgnoreDisabledSystemAnimations(true)
                target.drawable.resumeAnimation()
            }
            is AnimatedTarget.AnimatedImage -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    target.drawable.start()
                }
            }
            is AnimatedTarget.GenericAnimatable -> {
                target.animatable.start()
            }
        }
        playingState = true
        return true
    }

    fun resume(): Boolean = play()

    fun pause(): Boolean {
        val target = resolveAnimatedTarget(drawableProvider()) ?: return false
        when (target) {
            is AnimatedTarget.Lottie -> {
                target.drawable.pauseAnimation()
            }
            is AnimatedTarget.AnimatedImage -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    target.drawable.stop()
                }
            }
            is AnimatedTarget.GenericAnimatable -> {
                target.animatable.stop()
            }
        }
        playingState = false
        return true
    }

    fun pauseAtFirstFrame(): Boolean {
        val target = resolveAnimatedTarget(drawableProvider()) ?: return false
        when (target) {
            is AnimatedTarget.Lottie -> {
                target.drawable.cancelAnimation()
                target.drawable.progress = 0f
            }
            is AnimatedTarget.AnimatedImage -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    target.drawable.stop()
                }
            }
            is AnimatedTarget.GenericAnimatable -> {
                target.animatable.stop()
            }
        }
        playingState = false
        return true
    }

    fun restart(): Boolean {
        val target = resolveAnimatedTarget(drawableProvider()) ?: return false
        when (target) {
            is AnimatedTarget.Lottie -> {
                target.drawable.repeatCount = ValueAnimator.INFINITE
                target.drawable.setIgnoreDisabledSystemAnimations(true)
                target.drawable.progress = 0f
                target.drawable.playAnimation()
            }
            is AnimatedTarget.AnimatedImage -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    target.drawable.stop()
                    target.drawable.start()
                }
            }
            is AnimatedTarget.GenericAnimatable -> {
                target.animatable.stop()
                target.animatable.start()
            }
        }
        playingState = true
        return true
    }

    fun toggle(): Boolean {
        if (!isAnimated) return false
        if (isPlaying) {
            pause()
        } else {
            play()
        }
        return isPlaying
    }

    fun stop() {
        val target = resolveAnimatedTarget(drawableProvider())
        if (target != null) {
            when (target) {
                is AnimatedTarget.Lottie -> target.drawable.cancelAnimation()
                is AnimatedTarget.AnimatedImage -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        target.drawable.stop()
                    }
                }
                is AnimatedTarget.GenericAnimatable -> target.animatable.stop()
            }
        }
        playingState = false
    }

    private sealed interface AnimatedTarget {
        class Lottie(val drawable: LottieDrawable) : AnimatedTarget

        class AnimatedImage(val drawable: AnimatedImageDrawable) : AnimatedTarget

        class GenericAnimatable(val animatable: Animatable) : AnimatedTarget
    }

    companion object {
        private const val MAX_UNWRAP_DEPTH = 4

        private fun resolveAnimatedTarget(raw: Drawable?): AnimatedTarget? {
            var current: Drawable? = raw
            var depth = 0
            while (current != null && depth < MAX_UNWRAP_DEPTH) {
                val direct = directTarget(current)
                if (direct != null) return direct
                val child = unwrapChild(current)
                if (child == null || child === current) {
                    return (current as? Animatable)?.let { AnimatedTarget.GenericAnimatable(it) }
                }
                current = child
                depth++
            }
            return (raw as? Animatable)?.let { AnimatedTarget.GenericAnimatable(it) }
        }

        private fun directTarget(drawable: Drawable): AnimatedTarget? =
            when {
                drawable is LottieDrawable -> AnimatedTarget.Lottie(drawable)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable ->
                    AnimatedTarget.AnimatedImage(drawable)
                else -> null
            }

        private fun unwrapChild(drawable: Drawable): Drawable? =
            when (drawable) {
                is ScaleDrawable -> drawable.child
                is DrawableWrapper -> drawable.drawable
                else -> null
            }
    }
}
