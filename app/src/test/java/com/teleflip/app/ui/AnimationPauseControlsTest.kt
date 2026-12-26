package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import android.widget.VideoView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import com.airbnb.lottie.LottieDrawable
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.media.AnimationMotionPolicy
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AnimationPauseControlsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var previousLoader: ImageLoader

    private class FakeGifDrawable : Drawable(), Animatable {
        var running: Boolean = false

        override fun start() {
            running = true
        }

        override fun stop() {
            running = false
        }

        override fun isRunning(): Boolean = running

        override fun draw(canvas: Canvas) = Unit

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        previousLoader = Coil.imageLoader(context)
        PasscodeManager.disablePasscode(context)
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun tearDown() {
        Coil.setImageLoader(previousLoader)
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    private fun writeTgsFile(name: String): File {
        val file = tempFolder.newFile(name)
        val json = """{"v":"5.5.7","fr":30,"ip":0,"op":60,"w":64,"h":64,"nm":"Sticker","ddd":0,"assets":[],"layers":[]}"""
        GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
        return file
    }

    private fun installTestLoader(fakeGifDrawable: FakeGifDrawable? = null): ImageLoader {
        val loader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .components {
                    add(TgsDecoder.Factory())
                    if (fakeGifDrawable != null) {
                        add(
                            Decoder.Factory { _: SourceResult, _: Options, _: ImageLoader ->
                                Decoder { DecodeResult(fakeGifDrawable, false) }
                            },
                        )
                    }
                }
                .build()
        Coil.setImageLoader(loader)
        return loader
    }

    @Test
    fun gifPreviewDialogExposesLeftSoftkeyPausePlayToggleAndStateDescription() {
        val tgsFile = writeTgsFile("preview_anim.tgs")
        val loader = installTestLoader()
        try {
            val dialog = GifPreviewDialog(context, "Wave Sticker", tgsFile.absolutePath) {}
            dialog.show()
            shadowOf(Looper.getMainLooper()).idle()

            val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
            val ivPreview = dialog.findViewById<ImageView>(R.id.iv_gif_preview)
            assertTrue(ivPreview.drawable is LottieDrawable)
            assertEquals("Pause", tvLeft.text.toString())
            assertEquals(context.getString(R.string.cd_animation_state_playing), ViewCompat.getStateDescription(ivPreview))

            tvLeft.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Play", tvLeft.text.toString())
            assertEquals(context.getString(R.string.cd_animation_state_paused), ViewCompat.getStateDescription(ivPreview))
            assertFalse((ivPreview.drawable as LottieDrawable).isAnimating)

            tvLeft.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Pause", tvLeft.text.toString())
            assertEquals(context.getString(R.string.cd_animation_state_playing), ViewCompat.getStateDescription(ivPreview))

            dialog.dismiss()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun gifPreviewDialogOpensPausedOnFrameZeroWhenSystemReduceMotionActive() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val tgsFile = writeTgsFile("reduced_preview.tgs")
        val loader = installTestLoader()
        try {
            val dialog = GifPreviewDialog(context, "Reduced Sticker", tgsFile.absolutePath) {}
            dialog.show()
            shadowOf(Looper.getMainLooper()).idle()

            val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
            val ivPreview = dialog.findViewById<ImageView>(R.id.iv_gif_preview)
            val lottie = ivPreview.drawable as LottieDrawable
            assertEquals("Play", tvLeft.text.toString())
            assertFalse(lottie.isAnimating)
            assertEquals(0f, lottie.progress, 0.001f)
            assertEquals(context.getString(R.string.cd_animation_state_paused), ViewCompat.getStateDescription(ivPreview))

            dialog.dismiss()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun mediaViewerDialogTgsStickerExposesPausePlayButtonSoftkeyAndBadge() {
        val tgsFile = writeTgsFile("viewer_sticker.tgs")
        val loader = installTestLoader()
        try {
            val message =
                MessageModel(
                    id = 10L,
                    chatId = 100L,
                    senderName = "Alice",
                    text = "",
                    time = "12:00",
                    isOutbound = false,
                    mediaType = MediaType.STICKER,
                    stickerFormat = "tgs",
                    stickerEmoji = "🎉",
                    mediaFilePath = tgsFile.absolutePath,
                )
            val dialog = MediaViewerDialog(context, message, {}, {})
            dialog.show()
            awaitPhotoDrawable(dialog)

            val btnAnim = dialog.findViewById<Button>(R.id.btn_anim_play_pause)
            val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
            val tvBadge = dialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
            assertEquals(View.VISIBLE, btnAnim.visibility)
            assertEquals("Pause", tvLeft.text.toString())
            assertEquals("Playing ▶", tvBadge.text.toString())

            btnAnim.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Play", tvLeft.text.toString())
            assertEquals("Paused ⏸", tvBadge.text.toString())
            assertEquals(context.getString(R.string.cd_animation_state_paused), ViewCompat.getStateDescription(btnAnim))

            tvLeft.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Pause", tvLeft.text.toString())
            assertEquals("Playing ▶", tvBadge.text.toString())

            dialog.dismiss()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun mediaViewerDialogGifAndFallbackGifRespectReduceMotionAndToggle() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, true)
        val fakeGif = FakeGifDrawable()
        val gifFile = tempFolder.newFile("sample.gif").apply { writeBytes(byteArrayOf(0x47, 0x49, 0x46)) }
        val fallbackFile = tempFolder.newFile("fallback.mp4").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val loader = installTestLoader(fakeGif)
        try {
            // 1. Direct .gif routed to ivPhoto via MediaViewerSurfacePolicy (IMAGE_VIEW)
            val gifMsg =
                MessageModel(
                    id = 11L,
                    chatId = 100L,
                    senderName = "Bob",
                    text = "",
                    time = "12:01",
                    isOutbound = false,
                    mediaType = MediaType.ANIMATION,
                    mediaFilePath = gifFile.absolutePath,
                )
            val gifDialog = MediaViewerDialog(context, gifMsg, {}, {})
            gifDialog.show()
            awaitPhotoDrawable(gifDialog)

            val btnAnimPlayPause = gifDialog.findViewById<Button>(R.id.btn_anim_play_pause)
            val tvBadge = gifDialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge)
            assertEquals(View.VISIBLE, btnAnimPlayPause.visibility)
            assertFalse("Reduced motion must start GIF paused", fakeGif.isRunning)
            assertEquals("Paused ⏸", tvBadge.text.toString())
            assertEquals("▶ Play", btnAnimPlayPause.text.toString())

            btnAnimPlayPause.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Clicking Play must start GIF", fakeGif.isRunning)
            assertEquals("Playing ▶", tvBadge.text.toString())
            assertEquals("⏸ Pause", btnAnimPlayPause.text.toString())
            gifDialog.dismiss()

            // 2. VideoView error fallback GIF path (syncSurface switches to IMAGE_VIEW)
            val fallbackMsg = gifMsg.copy(id = 12L, mediaFilePath = fallbackFile.absolutePath)
            val fallbackDialog = MediaViewerDialog(context, fallbackMsg, {}, {})
            fallbackDialog.show()
            val vvVideo = fallbackDialog.findViewById<VideoView>(R.id.vv_viewer_video)
            val waitStart = System.currentTimeMillis()
            while (shadowOf(vvVideo).onErrorListener == null && System.currentTimeMillis() - waitStart < 3000) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            shadowOf(vvVideo).onErrorListener.onError(null, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
            awaitPhotoDrawable(fallbackDialog)

            val btnFallbackPlayPause = fallbackDialog.findViewById<Button>(R.id.btn_anim_play_pause)
            assertEquals(View.VISIBLE, btnFallbackPlayPause.visibility)
            assertFalse("Reduced motion must start fallback GIF paused", fakeGif.isRunning)
            assertEquals("Paused ⏸", fallbackDialog.findViewById<TextView>(R.id.tv_viewer_zoom_badge).text.toString())
            assertEquals("▶ Play", btnFallbackPlayPause.text.toString())
            btnFallbackPlayPause.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Clicking Play must start fallback GIF", fakeGif.isRunning)
            fallbackDialog.dismiss()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun settingsReduceMotionSwitchPersistsAndExposesSwitchAccessibilitySemantics() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        try {
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Screen.SETTINGS, activity.currentScreen)

            // Open Appearance & Keypad (key 4)
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4))
            shadowOf(Looper.getMainLooper()).idle()

            val btnReduceMotion = activity.findViewById<Button>(R.id.btn_reduce_motion)
            assertNotNull(btnReduceMotion)
            assertEquals("🎞️ Reduce Motion: OFF", btnReduceMotion.text.toString())
            assertEquals("Off", ViewCompat.getStateDescription(btnReduceMotion))

            val resolvedOff = AccessibilityNodeInfoCompat.wrap(btnReduceMotion.createAccessibilityNodeInfo())
            assertEquals(Switch::class.java.name, resolvedOff.className.toString())
            assertTrue(resolvedOff.isCheckable)
            assertFalse(resolvedOff.isChecked)

            btnReduceMotion.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("🎞️ Reduce Motion: ON", btnReduceMotion.text.toString())
            assertEquals("On", ViewCompat.getStateDescription(btnReduceMotion))
            assertTrue(AnimationMotionPolicy.isReduceMotionEnabled(context))
            val prefs = context.getSharedPreferences(AnimationMotionPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            assertTrue(prefs.getBoolean(AnimationMotionPolicy.KEY_REDUCE_MOTION_ENABLED, false))

            val resolvedOn = AccessibilityNodeInfoCompat.wrap(btnReduceMotion.createAccessibilityNodeInfo())
            assertEquals(Switch::class.java.name, resolvedOn.className.toString())
            assertTrue(resolvedOn.isChecked)
        } finally {
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun awaitPhotoDrawable(dialog: MediaViewerDialog) {
        val ivPhoto = dialog.findViewById<ImageView>(R.id.iv_viewer_photo)
        val deadline = System.currentTimeMillis() + 3000
        while (ivPhoto.drawable == null && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("Expected iv_viewer_photo drawable to load", ivPhoto.drawable)
    }
}
