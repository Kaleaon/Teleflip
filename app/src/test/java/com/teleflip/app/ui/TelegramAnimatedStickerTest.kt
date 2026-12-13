package com.teleflip.app.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.SourceResult
import coil.request.Options
import coil.request.Parameters
import coil.size.Size
import com.airbnb.lottie.LottieDrawable
import com.teleflip.app.media.TgsDecoder
import kotlinx.coroutines.runBlocking
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
class TelegramAnimatedStickerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun tgsStickerDecodesAsAnAnimatedDrawable() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = folder.newFile("animation.tgs")
            val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":64,"h":64,"nm":"Sticker","ddd":0,"assets":[],"layers":[]}"""
            GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
            ImageSource(file.source().buffer(), context).use { source ->
                val result = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK)).decode()
                val drawable = result.drawable
                assertTrue(drawable is LottieDrawable)
                assertEquals(64, drawable.intrinsicWidth)
                assertTrue((drawable as LottieDrawable).composition.duration > 0)
            }
        }

    @Test
    fun tgsStickerStaticFrameDecodesToBoundedBitmapDrawable() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = folder.newFile("reaction_512.tgs")
            val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":512,"h":512,"nm":"Reaction","ddd":0,"assets":[],"layers":[]}"""
            GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
            val targetSize = 24
            val options =
                Options(
                    context = context,
                    size = Size(targetSize, targetSize),
                    parameters = Parameters.Builder().set(TgsDecoder.PARAM_STATIC_FRAME, true).build(),
                )
            ImageSource(file.source().buffer(), context).use { source ->
                val result = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                val drawable = result.drawable
                assertTrue("Static frame request should decode to BitmapDrawable", drawable is BitmapDrawable)
                assertTrue("512x512 decoded to 24x24 should be marked sampled", result.isSampled)
                val bitmap = (drawable as BitmapDrawable).bitmap
                assertTrue("Bitmap width should not exceed targetSize", bitmap.width <= targetSize)
                assertTrue("Bitmap height should not exceed targetSize", bitmap.height <= targetSize)
                val fullCanvasBytes = 512 * 512 * 4
                assertEquals(targetSize * targetSize * 4, bitmap.byteCount)
                assertTrue(
                    "Bounded bitmap (${bitmap.byteCount} B) should be much smaller than 512x512 ($fullCanvasBytes B)",
                    bitmap.byteCount < fullCanvasBytes,
                )
            }
        }

    @Test
    fun tgsStickerStaticFrameWithOriginalSizeReturnsAnimatedDrawable() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = folder.newFile("reaction_original.tgs")
            val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":512,"h":512,"nm":"Reaction","ddd":0,"assets":[],"layers":[]}"""
            GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
            val options =
                Options(
                    context = context,
                    size = Size.ORIGINAL,
                    parameters = Parameters.Builder().set(TgsDecoder.PARAM_STATIC_FRAME, true).build(),
                )
            ImageSource(file.source().buffer(), context).use { source ->
                val result = TgsDecoder(SourceResult(source, "application/x-tgsticker", DataSource.DISK), options).decode()
                assertTrue("Size.ORIGINAL should fall back to animated LottieDrawable", result.drawable is LottieDrawable)
                assertFalse(result.isSampled)
            }
        }

    @Test
    fun tgsStickerFactoryWithoutStaticFrameKeepsAnimatedDrawable() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = folder.newFile("sticker_factory.tgs")
            val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":128,"h":128,"nm":"Sticker","ddd":0,"assets":[],"layers":[]}"""
            GZIPOutputStream(file.outputStream()).use { it.write(json.toByteArray()) }
            val options = Options(context = context, size = Size(48, 48))
            val imageLoader = ImageLoader(context)
            try {
                ImageSource(file.source().buffer(), context).use { source ->
                    val decoder =
                        TgsDecoder.Factory().create(
                            SourceResult(source, "application/x-tgsticker", DataSource.DISK),
                            options,
                            imageLoader,
                        )
                    assertNotNull(decoder)
                    val result = decoder!!.decode()
                    assertNotNull(result)
                    assertTrue("Factory without PARAM_STATIC_FRAME should return LottieDrawable", result!!.drawable is LottieDrawable)
                }
            } finally {
                imageLoader.shutdown()
            }
        }
}
