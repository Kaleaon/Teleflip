package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.ImageLoader
import com.teleflip.app.R
import com.teleflip.app.media.addTeleFlipMediaResolver
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class MediaBindBenchmarkTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var activity: Activity
    private lateinit var imageView: ImageView
    private lateinit var textView: TextView

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        StorageManager.invalidateCache()
        FallbackMediaResolver.applicationContext = context
        FallbackMediaResolver.onResolvePathInvoked = null
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val layout = LinearLayout(activity)
        imageView = ImageView(activity)
        textView = TextView(activity)
        layout.addView(imageView)
        layout.addView(textView)
        activity.setContentView(layout)

        val imageLoader =
            ImageLoader.Builder(activity)
                .components {
                    addTeleFlipMediaResolver()
                }
                .dispatcher(Dispatchers.IO)
                .build()
        Coil.setImageLoader(imageLoader)
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.onResolvePathInvoked = null
    }

    @Test
    fun benchmark200MixedMediaPathsMainThreadBindAndZeroMainThreadResolves() {
        val activeDir = StorageManager.getFilesDirectory(context)
        val photosDir = File(activeDir, "photos").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

        val cachedPaths = mutableListOf<String>()
        val uncachedPaths = mutableListOf<String>()
        val missingPaths = mutableListOf<String>()

        // 70 cached existing paths
        for (i in 0 until 70) {
            val f = File(photosDir, "bench_cached_$i.png")
            FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 80, it) }
            cachedPaths.add(f.absolutePath)
            FallbackMediaResolver.resolvePath(context, f.absolutePath)
        }

        // 70 uncached existing paths
        for (i in 0 until 70) {
            val f = File(photosDir, "bench_uncached_$i.png")
            FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 80, it) }
            uncachedPaths.add(f.absolutePath)
        }

        // 60 missing paths
        for (i in 0 until 60) {
            val f = File(photosDir, "bench_missing_$i.png")
            if (f.exists()) f.delete()
            missingPaths.add(f.absolutePath)
        }

        val allPaths = cachedPaths + uncachedPaths + missingPaths

        val mainThread = Thread.currentThread()
        val mainThreadResolveCount = AtomicInteger(0)
        FallbackMediaResolver.onResolvePathInvoked = {
            if (Thread.currentThread() === mainThread) {
                mainThreadResolveCount.incrementAndGet()
            }
        }

        // Warmup a few binds
        imageView.loadMediaFromFile(cachedPaths.first(), textView)
        imageView.loadCircularAvatarOrFallback(cachedPaths.first(), "AB", textView)

        val startNs = System.nanoTime()
        for (i in allPaths.indices) {
            val path = allPaths[i]
            if (i % 2 == 0) {
                imageView.loadMediaFromFile(path, textView)
            } else {
                imageView.loadCircularAvatarOrFallback(path, "AB", textView)
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val avgMs = elapsedMs / allPaths.size
        println("BENCHMARK_RESULT: 200 mixed paths bind total=${"%.2f".format(elapsedMs)}ms avg=${"%.3f".format(avgMs)}ms")

        assertEquals(
            "Expected zero FallbackMediaResolver.resolvePath calls on main thread during 200 binds",
            0,
            mainThreadResolveCount.get(),
        )

        // Cleanup
        cachedPaths.forEach { File(it).delete() }
        uncachedPaths.forEach { File(it).delete() }
    }

    @Test
    fun adaptersInvokeZeroFallbackMediaResolverCallsOnMainThread() {
        val mainThread = Thread.currentThread()
        val mainThreadResolveCount = AtomicInteger(0)
        FallbackMediaResolver.onResolvePathInvoked = {
            if (Thread.currentThread() === mainThread) {
                mainThreadResolveCount.incrementAndGet()
            }
        }

        val parent = FrameLayout(activity)

        // 1. ChatListAdapter bind with avatar path
        val chatAdapter = ChatListAdapter()
        val chatHolder = chatAdapter.onCreateViewHolder(parent, 0)
        chatHolder.bind(
            ChatModel(
                id = 1L,
                title = "Alice",
                avatarLetters = "AL",
                avatarPath = "/tmp/fake_avatar.png",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
            ),
            position = 0,
        )

        // 2. MessageAdapter bind with photo, link preview photo, and custom emoji reaction
        val msgAdapter =
            MessageAdapter(
                customEmojiResolver = { "/tmp/fake_custom_emoji.png" },
            )
        val msgHolder = msgAdapter.onCreateViewHolder(parent, 0)
        msgHolder.bind(
            MessageModel(
                id = 1L,
                chatId = 1L,
                senderName = "Alice",
                text = "Photo",
                time = "12:00",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.PHOTO,
                mediaFilePath = "/tmp/fake_photo.jpg",
                reactions = listOf(MessageReactionSummary("custom_emoji_1", totalCount = 1)),
            ),
        )
        msgHolder.bind(
            MessageModel(
                id = 2L,
                chatId = 1L,
                senderName = "Alice",
                text = "Link",
                time = "12:01",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.NONE,
                linkPreview =
                    LinkPreviewSummary(
                        url = "https://example.com",
                        title = "Example",
                        photoFileId = 42,
                        photoFilePath = "/tmp/fake_preview.jpg",
                    ),
            ),
        )

        assertEquals(
            "Adapters must not invoke FallbackMediaResolver.resolvePath on main thread",
            0,
            mainThreadResolveCount.get(),
        )
    }
}
