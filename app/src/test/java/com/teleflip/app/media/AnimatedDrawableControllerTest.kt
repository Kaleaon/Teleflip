package com.teleflip.app.media

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import coil.drawable.ScaleDrawable
import coil.size.Scale
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnimatedDrawableControllerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun tearDown() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    private fun createLottieDrawable(): LottieDrawable {
        val json = """{"v":"5.5.7","fr":30,"ip":0,"op":60,"w":64,"h":64,"nm":"Test","ddd":0,"assets":[],"layers":[]}"""
        val composition = LottieCompositionFactory.fromJsonStringSync(json, null).value!!
        return LottieDrawable().apply {
            setComposition(composition)
            repeatCount = ValueAnimator.INFINITE
        }
    }

    private class FakeAnimatableDrawable : Drawable(), Animatable {
        var running: Boolean = false
        var startCalls: Int = 0
        var stopCalls: Int = 0

        override fun start() {
            running = true
            startCalls++
        }

        override fun stop() {
            running = false
            stopCalls++
        }

        override fun isRunning(): Boolean = running

        override fun draw(canvas: Canvas) = Unit

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    @Test
    fun lottieDrawablePreservesFrameOnPauseAndResumes() {
        val lottie = createLottieDrawable()
        val imageView = ImageView(context).apply { setImageDrawable(lottie) }
        val controller = AnimatedDrawableController(imageView)

        assertTrue(controller.isAnimated)
        assertTrue(controller.applyInitialMotionPolicy(context))
        assertTrue(controller.isPlaying)

        lottie.progress = 0.5f
        assertTrue(controller.pause())
        assertFalse(controller.isPlaying)
        assertEquals(0.5f, lottie.progress, 0.05f)

        assertTrue(controller.resume())
        assertTrue(controller.isPlaying)
        assertTrue(lottie.repeatCount != 0)
    }

    @Test
    fun lottieDrawableStartsPausedOnFrameZeroWhenReducedMotionEnabled() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, true)
        val lottie =
            createLottieDrawable().apply {
                repeatCount = 0
                progress = 0.4f
                playAnimation()
            }
        val imageView = ImageView(context).apply { setImageDrawable(lottie) }
        val controller = AnimatedDrawableController(imageView)

        assertFalse(controller.applyInitialMotionPolicy(context))
        assertFalse(controller.isPlaying)
        assertEquals(0f, lottie.progress, 0.001f)

        // Manual toggle resumes playback with looping enabled.
        assertTrue(controller.toggle())
        assertTrue(controller.isPlaying)
        assertTrue(lottie.repeatCount != 0)
    }

    @Test
    fun animatableAndScaleWrappedDrawablesStopAndStartCleanly() {
        val animatable = FakeAnimatableDrawable()
        val wrapped = ScaleDrawable(animatable, Scale.FIT)
        val imageView = ImageView(context).apply { setImageDrawable(wrapped) }
        val controller = AnimatedDrawableController(imageView)

        assertTrue(controller.isAnimated)
        assertTrue(controller.applyInitialMotionPolicy(context))
        assertTrue(controller.isPlaying)
        assertTrue(animatable.isRunning)

        assertFalse(controller.toggle())
        assertFalse(controller.isPlaying)
        assertFalse(animatable.isRunning)
        assertEquals(1, animatable.stopCalls)

        assertTrue(controller.toggle())
        assertTrue(controller.isPlaying)
        assertTrue(animatable.isRunning)
        assertTrue(animatable.startCalls >= 2)
    }

    @Test
    fun staticBitmapDrawableIsNotAnimated() {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val imageView = ImageView(context).apply { setImageDrawable(BitmapDrawable(context.resources, bmp)) }
        val controller = AnimatedDrawableController(imageView)

        assertFalse(controller.isAnimated)
        assertFalse(controller.applyInitialMotionPolicy(context))
        assertFalse(controller.toggle())
    }
}
