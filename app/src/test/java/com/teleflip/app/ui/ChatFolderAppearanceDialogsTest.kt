package com.teleflip.app.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.request.Disposable
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Dimension
import coil.size.Size
import com.teleflip.app.media.addTeleFlipMediaResolver
import com.teleflip.app.model.ChatThemeOption
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.model.WallpaperKind
import com.teleflip.app.model.WallpaperOption
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ChatFolderAppearanceDialogsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var activity: AppCompatActivity
    private lateinit var rv: RecyclerView
    private lateinit var currentRv: AtomicReference<RecyclerView?>
    private lateinit var wallpapers: MutableStateFlow<Map<Long, WallpaperOption>>
    private lateinit var themes: MutableStateFlow<Map<Long, String>>
    private lateinit var emojiThemes: MutableStateFlow<List<ChatThemeOption>>
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: ChatFolderAppearanceDialogs
    private lateinit var largeImagePath: String
    private var capturedRequests = mutableListOf<ImageRequest>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        StorageManager.invalidateCache()
        FallbackMediaResolver.applicationContext = context
        FallbackMediaResolver.onResolvePathInvoked = null
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()

        rv = createLaidOutRecyclerView(240, 320)
        currentRv = AtomicReference(rv)
        wallpapers = MutableStateFlow(emptyMap())
        themes = MutableStateFlow(emptyMap())
        emojiThemes = MutableStateFlow(emptyList())

        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.chatWallpapers).thenReturn(wallpapers)
        `when`(telegramManager.chatThemes).thenReturn(themes)
        `when`(telegramManager.emojiChatThemes).thenReturn(emojiThemes)

        capturedRequests.clear()
        installMainDispatcherImageLoader()

        dialogs =
            ChatFolderAppearanceDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ChatFolderAppearanceHost {
                        override fun folderOpenerView(): View? = null

                        override fun selectAllFolderChats() {}

                        override fun selectFolder(
                            folderId: Int,
                            folderTitle: String,
                        ) {}

                        override fun isFolderSelected(folderId: Int): Boolean = false

                        override fun showChatFoldersManager(
                            startInCreateMode: Boolean,
                            initialIncludedChatId: Long?,
                            openerView: View?,
                        ) {}

                        override fun messagesList(): RecyclerView? = currentRv.get()
                    },
            )

        val imageFile = tempFolder.newFile("wallpaper_1080x1920.png")
        val srcBitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        FileOutputStream(imageFile).use { out ->
            srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        srcBitmap.recycle()
        largeImagePath = imageFile.absolutePath
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.onResolvePathInvoked = null
    }

    private fun createLaidOutRecyclerView(
        width: Int,
        height: Int,
    ): RecyclerView {
        val list = RecyclerView(activity)
        if (width > 0 && height > 0) {
            list.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            list.layout(0, 0, width, height)
        }
        return list
    }

    private fun installMainDispatcherImageLoader(extraInterceptor: Interceptor? = null) {
        val mainDispatcher = Dispatchers.Main
        val loader =
            ImageLoader
                .Builder(activity)
                .components {
                    addTeleFlipMediaResolver()
                    add(
                        Interceptor { chain ->
                            capturedRequests.add(chain.request)
                            val data = chain.request.data
                            val isCorrupted =
                                data is File &&
                                    (
                                        data.name.contains("corrupted") ||
                                            (
                                                data.exists() &&
                                                    data.length() < 100 &&
                                                    runCatching { data.readText() }.getOrDefault("").contains("Not an image")
                                            )
                                    )
                            if (isCorrupted) {
                                throw IOException("Corrupted wallpaper file")
                            }
                            chain.proceed(chain.request)
                        },
                    )
                    if (extraInterceptor != null) {
                        add(extraInterceptor)
                    }
                }.dispatcher(mainDispatcher)
                .interceptorDispatcher(mainDispatcher)
                .fetcherDispatcher(mainDispatcher)
                .decoderDispatcher(mainDispatcher)
                .build()
        Coil.setImageLoader(loader)
    }

    @Test
    fun applyChatWallpaper_with1080x1920Image_decodesViaCoilInRgb565BoundedToListSize() {
        wallpapers.value =
            mapOf(
                42L to
                    WallpaperOption(
                        id = 1L,
                        name = "Large",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        colors = listOf(0x336699),
                        documentPath = largeImagePath,
                    ),
            )

        val startNs = System.nanoTime()
        dialogs.applyChatWallpaper(42L)
        val enqueueElapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        // Fallback colour is painted synchronously before Coil completes.
        assertTrue(rv.background is ColorDrawable)

        ShadowLooper.idleMainLooper()

        val drawable = rv.background as? BitmapDrawable
        assertNotNull("Expected Coil BitmapDrawable background", drawable)
        val bm = drawable!!.bitmap
        assertEquals(Bitmap.Config.RGB_565, bm.config)
        assertTrue("Expected width <= 240, got ${bm.width}", bm.width <= 240)
        assertTrue("Expected height <= 320, got ${bm.height}", bm.height <= 320)
        // Baseline 540x960 ARGB_8888 was 2,073,600 bytes; RGB_565 at <= 240x320 is <= 153,600 bytes.
        assertTrue(
            "Expected much lower memory than 2 MiB baseline, got ${bm.allocationByteCount}",
            bm.allocationByteCount <= 240 * 320 * 2,
        )
        println(
            "AFTER_METRIC: enqueueMs=${"%.2f".format(enqueueElapsedMs)} " +
                "size=${bm.width}x${bm.height} config=${bm.config} bytes=${bm.allocationByteCount}",
        )
    }

    @Test
    fun applyChatWallpaper_doesNotPerformFileIoOnMainThread() {
        val mainThread = Thread.currentThread()
        val mainThreadIoCount = AtomicInteger(0)
        val decodeLatch = CountDownLatch(1)
        val ioLoader =
            ImageLoader
                .Builder(activity)
                .components {
                    addTeleFlipMediaResolver()
                    add(
                        coil.decode.Decoder.Factory { result, options, imageLoader ->
                            if (Thread.currentThread() === mainThread) {
                                mainThreadIoCount.incrementAndGet()
                            }
                            val delegate = coil.decode.BitmapFactoryDecoder.Factory().create(result, options, imageLoader)
                            coil.decode.Decoder {
                                if (Thread.currentThread() === mainThread) {
                                    mainThreadIoCount.incrementAndGet()
                                }
                                try {
                                    delegate.decode()
                                } finally {
                                    decodeLatch.countDown()
                                }
                            }
                        },
                    )
                }.build()
        Coil.setImageLoader(ioLoader)

        FallbackMediaResolver.onResolvePathInvoked = {
            if (Thread.currentThread() === mainThread) {
                mainThreadIoCount.incrementAndGet()
            }
        }

        wallpapers.value =
            mapOf(
                42L to
                    WallpaperOption(
                        id = 1L,
                        name = "Async",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        documentPath = largeImagePath,
                    ),
            )

        val startNs = System.nanoTime()
        dialogs.applyChatWallpaper(42L)
        val callDurationMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertEquals(0, mainThreadIoCount.get())

        val deadline = System.currentTimeMillis() + 5_000L
        while (decodeLatch.count > 0 && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        assertEquals("Background Coil decode should complete", 0L, decodeLatch.count)
        assertEquals(0, mainThreadIoCount.get())
        println("ASYNC_MAIN_THREAD_METRIC: callDurationMs=${"%.2f".format(callDurationMs)} mainThreadIo=0")
    }

    @Test
    fun applyChatWallpaper_whenListUnmeasured_fallsBackToDisplayMetricsCappedAt480x800() {
        val unmeasuredRv = createLaidOutRecyclerView(0, 0)
        currentRv.set(unmeasuredRv)
        activity.resources.displayMetrics.widthPixels = 1080
        activity.resources.displayMetrics.heightPixels = 1920

        wallpapers.value =
            mapOf(
                10L to
                    WallpaperOption(
                        id = 2L,
                        name = "Capped",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        documentPath = largeImagePath,
                    ),
            )

        dialogs.applyChatWallpaper(10L)
        ShadowLooper.idleMainLooper()

        assertEquals(1, capturedRequests.size)
        val req = capturedRequests.first()
        assertEquals(Bitmap.Config.RGB_565, req.bitmapConfig)
        val resolvedSize = kotlinx.coroutines.runBlocking { req.sizeResolver.size() }
        assertEquals(Size(Dimension.Pixels(480), Dimension.Pixels(800)), resolvedSize)
    }

    @Test
    fun applyChatWallpaper_withFallbackColorsAndDarkDimming_paintsGradientAndRetainsOnCorruptFile() {
        ThemeApplier.storePalette(activity, ThemePalettes.TELEFLIP_DARK.id)
        val corruptedFile = tempFolder.newFile("corrupted_wallpaper.png")
        corruptedFile.writeText("Not an image")

        val option =
            WallpaperOption(
                id = 3L,
                name = "Gradient",
                isDark = true,
                kind = WallpaperKind.FILL,
                colors = listOf(0x112233, 0x445566),
                documentPath = corruptedFile.absolutePath,
                darkThemeDimming = 50,
            )
        wallpapers.value = mapOf(7L to option)

        dialogs.applyChatWallpaper(7L)
        assertTrue("Expected GradientDrawable fallback", rv.background is GradientDrawable)

        ShadowLooper.idleMainLooper()
        // Corrupt file fails decoding; fallback gradient remains.
        assertTrue("Expected GradientDrawable preserved after decode error", rv.background is GradientDrawable)
        val expectedColors = ChatWallpaperPolicy.paintColors(option, forDarkTheme = true)
        assertEquals(2, expectedColors.size)
    }

    @Test
    fun applyChatWallpaper_withNoWallpaper_paintsEmojiThemeFallbackOrNull() {
        ThemeApplier.storePalette(activity, ThemePalettes.TELEFLIP_LIGHT.id)
        val emojiTheme =
            ChatThemeOption(
                name = "❤️",
                lightAccent = 0xFF0000,
                darkAccent = 0x990000,
            )
        emojiThemes.value = listOf(emojiTheme)
        themes.value = mapOf(5L to "❤️")

        dialogs.applyChatWallpaper(5L)
        val expectedColor = ChatThemePolicy.paintFallbackColors(emojiTheme, forDarkTheme = false)[0]
        val bg = rv.background as? ColorDrawable
        assertNotNull(bg)
        assertEquals(expectedColor, bg!!.color)

        themes.value = emptyMap()
        dialogs.applyChatWallpaper(5L)
        assertNull(rv.background)
    }

    @Test
    fun applyChatWallpaper_whenNightModeForcesDarkOverLightPalette_usesDarkVariants() {
        ThemeApplier.storePalette(activity, ThemePalettes.TELEFLIP_LIGHT.id)
        ThemeApplier.storeNightMode(activity, NightModePolicy.ON.id)

        val emojiTheme =
            ChatThemeOption(
                name = "❤️",
                lightAccent = 0xFF0000,
                darkAccent = 0x990000,
            )
        emojiThemes.value = listOf(emojiTheme)
        themes.value = mapOf(55L to "❤️")

        dialogs.applyChatWallpaper(55L)
        val expectedDarkEmojiColor = ChatThemePolicy.paintFallbackColors(emojiTheme, forDarkTheme = true)[0]
        val bg = rv.background as? ColorDrawable
        assertNotNull(bg)
        assertEquals(expectedDarkEmojiColor, bg!!.color)

        val option =
            WallpaperOption(
                id = 99L,
                name = "Dimmed",
                isDark = false,
                kind = WallpaperKind.FILL,
                colors = listOf(0x8899AA),
                darkThemeDimming = 50,
            )
        wallpapers.value = mapOf(56L to option)
        dialogs.applyChatWallpaper(56L)
        val expectedDarkWallpaperColor = ChatWallpaperPolicy.paintColors(option, forDarkTheme = true)[0]
        val wpBg = rv.background as? ColorDrawable
        assertNotNull(wpBg)
        assertEquals(expectedDarkWallpaperColor, wpBg!!.color)

        ThemeApplier.storeNightMode(activity, NightModePolicy.OFF.id)
    }

    @Test
    fun applyChatWallpaper_onRapidChatSwitch_disposesPriorRequestAndIgnoresStaleCallback() {
        val gate = CompletableDeferred<Unit>()
        installMainDispatcherImageLoader(
            extraInterceptor =
                Interceptor { chain ->
                    if ((chain.request.data as? File)?.name == "first.png") {
                        gate.await()
                    }
                    chain.proceed(chain.request)
                },
        )

        val firstFile = tempFolder.newFile("first.png")
        val firstBm = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        FileOutputStream(firstFile).use { firstBm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        firstBm.recycle()

        wallpapers.value =
            mapOf(
                1L to
                    WallpaperOption(
                        id = 10L,
                        name = "First",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        colors = listOf(0x111111),
                        documentPath = firstFile.absolutePath,
                    ),
                2L to
                    WallpaperOption(
                        id = 20L,
                        name = "Second",
                        isDark = false,
                        kind = WallpaperKind.FILL,
                        colors = listOf(0x22AA44),
                    ),
            )

        dialogs.applyChatWallpaper(1L)
        val firstDisposable = getActiveWallpaperRequest(dialogs)
        assertNotNull(firstDisposable)
        assertFalse(firstDisposable!!.isDisposed)

        // Rapidly switch to chat 2 before chat 1 finishes.
        dialogs.applyChatWallpaper(2L)
        assertTrue("Prior Coil request must be disposed on switch", firstDisposable.isDisposed)
        gate.complete(Unit)
        ShadowLooper.idleMainLooper()

        val bg = rv.background as? ColorDrawable
        assertNotNull("Chat 2 solid fallback must not be overwritten by stale chat 1 bitmap", bg)
        assertEquals(ChatWallpaperPolicy.argb(0x22AA44), bg!!.color)
    }

    @Test
    fun applyChatWallpaper_whenMessagesListChangesBeforeSuccess_ignoresStaleList() {
        val staleRv = rv
        val replacementRv = createLaidOutRecyclerView(240, 320)
        val deferredResult = CompletableDeferred<ImageResult>()

        installMainDispatcherImageLoader(
            extraInterceptor =
                Interceptor { _ ->
                    deferredResult.await()
                },
        )

        wallpapers.value =
            mapOf(
                1L to
                    WallpaperOption(
                        id = 10L,
                        name = "Stale",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        colors = listOf(0x334455),
                        documentPath = largeImagePath,
                    ),
            )

        dialogs.applyChatWallpaper(1L)
        ShadowLooper.idleMainLooper()
        val initialBg = staleRv.background
        assertTrue(initialBg is ColorDrawable)
        assertEquals(1, capturedRequests.size)

        // Simulate host detaching staleRv and inflating a new RecyclerView.
        currentRv.set(replacementRv)
        val resultBitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.RGB_565)
        deferredResult.complete(
            SuccessResult(
                drawable = BitmapDrawable(activity.resources, resultBitmap),
                request = capturedRequests.first(),
                dataSource = coil.decode.DataSource.DISK,
            ),
        )
        ShadowLooper.idleMainLooper()

        assertTrue("Stale RecyclerView must not receive late bitmap", staleRv.background === initialBg)
        assertNull("Replacement RecyclerView must remain untouched", replacementRv.background)
    }

    @Test
    fun clearWallpaperState_disposesRequestClearsBackgroundAndReleasesWeakReference() {
        val gate = CompletableDeferred<Unit>()
        installMainDispatcherImageLoader(
            extraInterceptor =
                Interceptor { chain ->
                    gate.await()
                    chain.proceed(chain.request)
                },
        )

        wallpapers.value =
            mapOf(
                42L to
                    WallpaperOption(
                        id = 1L,
                        name = "InFlight",
                        isDark = false,
                        kind = WallpaperKind.WALLPAPER,
                        colors = listOf(0x445566),
                        documentPath = largeImagePath,
                    ),
            )

        dialogs.applyChatWallpaper(42L)
        val activeRequest = getActiveWallpaperRequest(dialogs)
        val refBefore = getLastPaintedListRef(dialogs)
        assertNotNull(activeRequest)
        assertNotNull(refBefore)
        assertEquals(rv, refBefore?.get())
        assertNotNull(rv.background)

        dialogs.clearWallpaperState()

        assertTrue("In-flight Coil request must be disposed", activeRequest!!.isDisposed)
        assertNull("Active request reference must be cleared", getActiveWallpaperRequest(dialogs))
        assertNull("WeakReference must be cleared", refBefore?.get())
        assertNull("lastPaintedList field must be nulled", getLastPaintedListRef(dialogs))
        assertNull("Retained RecyclerView background must be cleared", rv.background)

        gate.complete(Unit)
        ShadowLooper.idleMainLooper()
        assertNull("Background must stay null after clearWallpaperState", rv.background)

        // Re-applying the same chat repaints because lastPaintedKey was cleared.
        installMainDispatcherImageLoader()
        dialogs.applyChatWallpaper(42L)
        ShadowLooper.idleMainLooper()
        assertTrue(rv.background is BitmapDrawable)
    }

    private fun getActiveWallpaperRequest(target: ChatFolderAppearanceDialogs): Disposable? {
        val field = ChatFolderAppearanceDialogs::class.java.getDeclaredField("activeWallpaperRequest")
        field.isAccessible = true
        return field.get(target) as? Disposable
    }

    @Suppress("UNCHECKED_CAST")
    private fun getLastPaintedListRef(target: ChatFolderAppearanceDialogs): WeakReference<RecyclerView>? {
        val field = ChatFolderAppearanceDialogs::class.java.getDeclaredField("lastPaintedList")
        field.isAccessible = true
        return field.get(target) as? WeakReference<RecyclerView>
    }
}
