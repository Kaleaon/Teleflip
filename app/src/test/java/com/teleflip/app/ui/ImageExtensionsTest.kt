package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.model.LottieCompositionCache
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.media.addTeleFlipMediaResolver
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class ImageExtensionsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var activity: Activity
    private lateinit var imageView: ImageView
    private lateinit var textView: TextView
    private lateinit var sampleImagePath: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        FallbackMediaResolver.applicationContext = context
        FallbackMediaResolver.onResolvePathInvoked = null
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        val layout = LinearLayout(activity)
        imageView = ImageView(activity)
        textView = TextView(activity)
        layout.addView(imageView)
        layout.addView(textView)
        activity.setContentView(layout)

        val mainDispatcher = kotlinx.coroutines.Dispatchers.Main
        val imageLoader =
            coil.ImageLoader.Builder(activity)
                .components {
                    addTeleFlipMediaResolver()
                    add(
                        coil.intercept.Interceptor { chain ->
                            val data = chain.request.data
                            val isCorrupted =
                                data is File && (
                                    data.name.contains("corrupted") || (
                                        data.exists() && data.length() < 100 &&
                                            runCatching { data.readText() }.getOrDefault("").let {
                                                it.contains("Not an image") || it.contains("invalid")
                                            }
                                    )
                                )
                            if (isCorrupted) {
                                throw java.io.IOException("Corrupted image file")
                            }
                            chain.proceed(chain.request)
                        },
                    )
                }
                .dispatcher(mainDispatcher)
                .interceptorDispatcher(mainDispatcher)
                .fetcherDispatcher(mainDispatcher)
                .decoderDispatcher(mainDispatcher)
                .build()
        coil.Coil.setImageLoader(imageLoader)

        // Create a temporary valid PNG image file
        val imageFile = tempFolder.newFile("test_avatar.png")
        val bitmap = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        sampleImagePath = imageFile.absolutePath
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.onResolvePathInvoked = null
    }

    @Test
    fun loadCircularAvatarOrFallback_withValidPath_showsImageViewAndHidesTextView() {
        imageView.loadCircularAvatarOrFallback(sampleImagePath, "AB", textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, imageView.visibility)
        assertEquals(View.GONE, textView.visibility)
        assertNotNull(imageView.drawable)
    }

    @Test
    fun loadCircularAvatarOrFallback_withNonExistentPath_hidesImageViewAndShowsTextView() {
        val invalidPath = File(tempFolder.root, "non_existent.png").absolutePath

        imageView.loadCircularAvatarOrFallback(invalidPath, "XY", textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, imageView.visibility)
        assertEquals(View.VISIBLE, textView.visibility)
        assertEquals("XY", textView.text.toString())
    }

    @Test
    fun loadCircularAvatarOrFallback_withNullPath_hidesImageViewAndShowsTextView() {
        imageView.loadCircularAvatarOrFallback(null, "CD", textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, imageView.visibility)
        assertEquals(View.VISIBLE, textView.visibility)
        assertEquals("CD", textView.text.toString())
    }

    @Test
    fun loadCircularAvatarOrFallback_withNullFallbackLetters_handlesNullSafely() {
        imageView.loadCircularAvatarOrFallback(null, null, textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, imageView.visibility)
        assertEquals(View.VISIBLE, textView.visibility)
        assertEquals("", textView.text.toString())
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadCircularAvatarOrFallback_withInvalidImageContent_fallsBackSafely() {
        val corruptedFile = tempFolder.newFile("corrupted.png")
        corruptedFile.writeText("Not an image content")
        org.robolectric.shadows.ShadowBitmapFactory.provideWidthAndHeightHints(corruptedFile.absolutePath, -1, -1)

        imageView.loadCircularAvatarOrFallback(corruptedFile.absolutePath, "EF", textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, imageView.visibility)
        assertEquals(View.VISIBLE, textView.visibility)
        assertEquals("EF", textView.text.toString())
    }

    @Test
    fun loadMediaFromFile_withValidPath_showsImage() {
        imageView.loadMediaFromFile(sampleImagePath)
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, imageView.visibility)
        assertNotNull(imageView.drawable)
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadMediaFromFile_withCorruptedPath_keepsVisibleAndShowsPlaceholder() {
        val corruptedFile = tempFolder.newFile("corrupted.png")
        corruptedFile.writeText("Not an image content")
        org.robolectric.shadows.ShadowBitmapFactory.provideWidthAndHeightHints(corruptedFile.absolutePath, -1, -1)

        imageView.loadMediaFromFile(corruptedFile.absolutePath, textView)
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, imageView.visibility)
        assertEquals(View.VISIBLE, textView.visibility)
        assertEquals(MEDIA_LOAD_FAILED_TEXT, textView.text.toString())
        assertEquals(MEDIA_LOAD_FAILED_TEXT, imageView.contentDescription.toString())
    }

    @Test
    fun loadMediaFromFile_withCorruptedPathAndNoErrorView_keepsVisible() {
        val corruptedFile = tempFolder.newFile("corrupted-no-label.png")
        corruptedFile.writeText("invalid image bytes")

        imageView.loadMediaFromFile(corruptedFile.absolutePath)
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, imageView.visibility)
    }

    @Test
    fun loadMediaFromFile_withNullPath_hidesImageView() {
        imageView.loadMediaFromFile(null)
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, imageView.visibility)
        org.junit.Assert.assertNull(imageView.drawable)
    }

    @Test
    fun calculateInSampleSize_withLargeImage_calculatesPowerOfTwo() {
        val options =
            android.graphics.BitmapFactory.Options().apply {
                outWidth = 2000
                outHeight = 1000
            }
        val sampleSize = calculateInSampleSize(options, 500, 500)
        assertEquals(2, sampleSize)
    }

    @Test
    fun calculateInSampleSize_withSmallImage_returnsOne() {
        val options =
            android.graphics.BitmapFactory.Options().apply {
                outWidth = 400
                outHeight = 300
            }
        val sampleSize = calculateInSampleSize(options, 800, 600)
        assertEquals(1, sampleSize)
    }

    @Test
    fun calculateInSampleSize_withZeroOrNegativeTarget_returnsOne() {
        val options =
            android.graphics.BitmapFactory.Options().apply {
                outWidth = 1000
                outHeight = 1000
            }
        assertEquals(1, calculateInSampleSize(options, 0, 500))
        assertEquals(1, calculateInSampleSize(options, 500, -10))
    }

    @Test
    fun loadMediaAndAvatar_doNotInvokeFallbackMediaResolverOnMainThread() {
        val ioLoader =
            coil.ImageLoader.Builder(activity)
                .components {
                    addTeleFlipMediaResolver()
                }
                .build()
        coil.Coil.setImageLoader(ioLoader)

        val mainThread = Thread.currentThread()
        val mainThreadResolveCount = AtomicInteger(0)
        FallbackMediaResolver.onResolvePathInvoked = {
            if (Thread.currentThread() === mainThread) {
                mainThreadResolveCount.incrementAndGet()
            }
        }

        imageView.loadCircularAvatarOrFallback(sampleImagePath, "AB", textView)
        imageView.loadMediaFromFile(sampleImagePath, textView)

        assertEquals(0, mainThreadResolveCount.get())
    }

    @Test
    fun loadMediaFromFile_withTgsSticker_decodesBoundedStaticFrameWithoutPopulatingLottieCache() {
        val tgsFile = tempFolder.newFile("chat_sticker_512.tgs")
        val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":512,"h":512,"nm":"ChatTgs","ddd":0,"assets":[],"layers":[]}"""
        GZIPOutputStream(FileOutputStream(tgsFile)).use { it.write(json.toByteArray()) }

        LottieCompositionFactory.clearCache(context)

        val recordedRequests = mutableListOf<ImageRequest>()
        val recordedSizes = mutableListOf<Size>()
        val recordingLoader =
            ImageLoader.Builder(activity)
                .dispatcher(Dispatchers.Unconfined)
                .components { add(TgsDecoder.Factory()) }
                .eventListener(
                    object : EventListener {
                        override fun onStart(request: ImageRequest) {
                            recordedRequests.add(request)
                        }

                        override fun resolveSizeEnd(
                            request: ImageRequest,
                            size: Size,
                        ) {
                            recordedSizes.add(size)
                        }
                    },
                )
                .build()

        val previousLoader = Coil.imageLoader(activity)
        Coil.setImageLoader(recordingLoader)
        try {
            imageView.loadMediaFromFile(tgsFile.absolutePath, textView)
            ShadowLooper.idleMainLooper()

            assertTrue("Expected at least one Coil request", recordedRequests.isNotEmpty())
            val req = recordedRequests.first()
            assertEquals(tgsFile, req.data)
            assertEquals(true, req.parameters.value<Boolean>(TgsDecoder.PARAM_STATIC_FRAME))
            assertTrue("Expected resolved decode size", recordedSizes.isNotEmpty())
            assertEquals(Dimension.Pixels(480), recordedSizes.first().width)
            assertEquals(Dimension.Pixels(360), recordedSizes.first().height)

            assertEquals(View.VISIBLE, imageView.visibility)
            assertFalse("TGS media row must not hold an infinite LottieDrawable", imageView.drawable is LottieDrawable)
            assertTrue("TGS media row should render a static BitmapDrawable", imageView.drawable is BitmapDrawable)
            val bitmap = (imageView.drawable as BitmapDrawable).bitmap
            assertTrue("Decoded width (${bitmap.width}) must be positive and <= 480", bitmap.width in 1..480)
            assertTrue("Decoded height (${bitmap.height}) must be positive and <= 360", bitmap.height in 1..360)

            val lottieCache = LottieCompositionCache.getInstance()
            assertNull(
                "Static TGS decode via loadMediaFromFile must not populate LottieCompositionCache by okio path",
                lottieCache.get(tgsFile.toOkioPath().toString()),
            )
            assertNull(
                "Static TGS decode via loadMediaFromFile must not populate LottieCompositionCache by file path",
                lottieCache.get(tgsFile.absolutePath),
            )
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
            LottieCompositionFactory.clearCache(context)
        }
    }
}
