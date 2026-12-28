package com.teleflip.app.media

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.SourceResult
import coil.request.Options
import coil.request.Parameters
import coil.size.Size
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.model.LottieCompositionCache
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
class TgsDecoderTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        LottieCompositionFactory.clearCache(context)
    }

    @After
    fun tearDown() {
        AnimationMotionPolicy.setReduceMotionEnabled(context, false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        LottieCompositionFactory.clearCache(context)
    }

    private fun writeTgsFile(
        name: String,
        sizePx: Int = 128,
    ): File {
        val file = folder.newFile(name)
        val json =
            """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":$sizePx,"h":$sizePx,"nm":"Sticker","ddd":0,"assets":[],"layers":[]}"""
        GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
        return file
    }

    @Test
    fun staticFrameDecodePassesNullCacheKeyAndDoesNotPopulateLottieCache(): Unit =
        runBlocking {
            val file = writeTgsFile("static_thumb.tgs", sizePx = 512)
            val cacheKey = file.toOkioPath().toString()
            val options =
                Options(
                    context = context,
                    size = Size(24, 24),
                    diskCacheKey = "disk-static-key",
                    parameters = Parameters.Builder().set(TgsDecoder.PARAM_STATIC_FRAME, true).build(),
                )

            ImageSource(file.toOkioPath(), FileSystem.SYSTEM, diskCacheKey = "disk-static-key").use { source ->
                val result = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                assertTrue(result.drawable is BitmapDrawable)
            }

            val cache = LottieCompositionCache.getInstance()
            assertNull("Static decode must not cache by file path", cache.get(cacheKey))
            assertNull("Static decode must not cache by diskCacheKey", cache.get("disk-static-key"))
        }

    @Test
    fun animatedDecodePopulatesLottieCacheAndClearsOnClearCache(): Unit =
        runBlocking {
            val file = writeTgsFile("animated_sticker.tgs", sizePx = 128)
            val cacheKey = file.toOkioPath().toString()
            val options = Options(context = context, size = Size(64, 64), diskCacheKey = "disk-anim-key")

            ImageSource(file.toOkioPath(), FileSystem.SYSTEM, diskCacheKey = "disk-anim-key").use { source ->
                val result = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                assertTrue(result.drawable is LottieDrawable)
            }

            val cache = LottieCompositionCache.getInstance()
            assertNotNull("Animated decode should populate LottieCompositionCache", cache.get(cacheKey))

            LottieCompositionFactory.clearCache(context)
            assertNull("LottieCompositionFactory.clearCache should evict cached compositions", cache.get(cacheKey))
        }

    @Test
    fun animatedDecodeRespectsReduceMotionPolicyWithoutBreakingStaticFrame(): Unit =
        runBlocking {
            val file = writeTgsFile("reduced_motion_sticker.tgs", sizePx = 128)
            val options = Options(context = context, size = Size(64, 64))

            ImageSource(file.toOkioPath(), FileSystem.SYSTEM).use { source ->
                val normalResult = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                val lottie = normalResult.drawable as LottieDrawable
                assertTrue("Normal animated TGS should repeat (not 0)", lottie.repeatCount != 0)
            }

            AnimationMotionPolicy.setReduceMotionEnabled(context, true)
            ImageSource(file.toOkioPath(), FileSystem.SYSTEM).use { source ->
                val reducedResult = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                val lottie = reducedResult.drawable as LottieDrawable
                assertEquals(0, lottie.repeatCount)
                assertEquals(0f, lottie.progress, 0.001f)
            }
        }
}
