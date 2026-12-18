package com.teleflip.app.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.MediaPlayer
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.VideoView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.teleflip.app.R
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallOutcome
import com.teleflip.app.media.ImageBrowserHelper.ImageEntry
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CoilImageCleanupRegressionTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var activity: Activity
    private lateinit var previousImageLoader: ImageLoader
    private lateinit var sampleImageFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        previousImageLoader = Coil.imageLoader(context)

        sampleImageFile = tempFolder.newFile("sample.png")
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        FileOutputStream(sampleImageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @After
    fun tearDown() {
        Coil.setImageLoader(previousImageLoader)
    }

    private data class PendingCoilHarness(
        val loader: ImageLoader,
        val gate: CompletableDeferred<Unit>,
        val started: AtomicInteger,
        val cancelled: AtomicInteger,
    )

    private fun installPendingCoilLoader(): PendingCoilHarness {
        val gate = CompletableDeferred<Unit>()
        val started = AtomicInteger(0)
        val cancelled = AtomicInteger(0)
        val loader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Main)
                .interceptorDispatcher(Dispatchers.Main)
                .fetcherDispatcher(Dispatchers.Main)
                .decoderDispatcher(Dispatchers.Main)
                .components {
                    add(
                        Interceptor { chain ->
                            started.incrementAndGet()
                            gate.await()
                            SuccessResult(
                                drawable = ColorDrawable(Color.BLUE),
                                request = chain.request,
                                dataSource = DataSource.MEMORY,
                            )
                        },
                    )
                }
                .eventListener(
                    object : EventListener {
                        override fun onCancel(request: ImageRequest) {
                            cancelled.incrementAndGet()
                        }
                    },
                )
                .build()
        Coil.setImageLoader(loader)
        return PendingCoilHarness(loader, gate, started, cancelled)
    }

    @Test
    fun mediaViewerDialog_clearsDrawableOnMediaSwitchAndStop_andNullsMediaPlayer() {
        val harness = installPendingCoilLoader()
        try {
            val photo1 =
                MessageModel(
                    id = 1L,
                    chatId = 10L,
                    senderName = "Alice",
                    text = "Photo 1",
                    time = "10:00",
                    isOutbound = false,
                    mediaType = MediaType.PHOTO,
                    mediaFilePath = sampleImageFile.absolutePath,
                )
            val photo2 =
                photo1.copy(
                    id = 2L,
                    text = "Photo 2",
                    mediaFilePath = null,
                )

            val dialog =
                MediaViewerDialog(
                    context = context,
                    message = photo1,
                    onSaveMedia = {},
                    onRequestDownload = {},
                    playlist = listOf(photo1, photo2),
                    playlistPosition = 0,
                )
            dialog.show()
            ShadowLooper.idleMainLooper()

            val ivPhoto = dialog.findViewById<ImageView>(R.id.iv_viewer_photo)!!
            ivPhoto.setImageDrawable(ColorDrawable(Color.RED))
            assertNotNull(ivPhoto.drawable)

            // Stepping to a photo without a local file must clear the previous drawable immediately.
            assertTrue(dialog.stepPicture(1))
            ShadowLooper.idleMainLooper()
            assertNull("renderMedia() must clear ivPhoto.drawable on media switch", ivPhoto.drawable)

            // Set drawable and mediaPlayer again, then stop the dialog.
            ivPhoto.setImageDrawable(ColorDrawable(Color.GREEN))
            dialog.mediaPlayer = mock(MediaPlayer::class.java)
            dialog.dismiss()
            ShadowLooper.idleMainLooper()

            assertNull("onStop() must clear ivPhoto.drawable", ivPhoto.drawable)
            assertNull("onStop() must null mediaPlayer", dialog.mediaPlayer)
        } finally {
            harness.gate.complete(Unit)
            harness.loader.shutdown()
        }
    }

    @Test
    fun mediaViewerDialog_onVideoError_nullsMediaPlayer() {
        val videoFile = tempFolder.newFile("clip.mp4")
        videoFile.writeBytes(byteArrayOf(0, 1, 2, 3))
        val videoMessage =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "Alice",
                text = "Clip",
                time = "10:01",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                mediaFilePath = videoFile.absolutePath,
            )

        val dialog = MediaViewerDialog(context, videoMessage, {}, {})
        dialog.show()
        // Wait for Dispatchers.IO file existence check and main looper to attach video listeners.
        val vvVideo = dialog.findViewById<VideoView>(R.id.vv_viewer_video)!!
        val deadline = System.currentTimeMillis() + 3000L
        while (shadowOf(vvVideo).onErrorListener == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
        val errorListener = shadowOf(vvVideo).onErrorListener
        assertNotNull("VideoView error listener must be registered", errorListener)

        val mockPlayer = mock(MediaPlayer::class.java)
        dialog.mediaPlayer = mockPlayer
        errorListener!!.onError(mockPlayer, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)

        assertNull("setOnErrorListener must null mediaPlayer on playback error", dialog.mediaPlayer)
        dialog.dismiss()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun imageBrowserDialog_recyclesThumbnails_detachesAdapterOnStop_andPaginatesIncrementally() {
        val harness = installPendingCoilLoader()
        try {
            val entries =
                (1..55).map { idx ->
                    ImageEntry("pic$idx.jpg", sampleImageFile.absolutePath + "?$idx", 1000L * idx, 2048L)
                }
            val dialog = ImageBrowserDialog(context, onOpenImage = { _, _, _ -> }, initialEntries = entries)
            dialog.show()
            ShadowLooper.idleMainLooper()

            val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
            rv.measure(
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            rv.layout(0, 0, 480, 800)
            ShadowLooper.idleMainLooper()

            // Verify onViewRecycled cancels pending Coil load and clears thumb drawable.
            val firstHolder = rv.findViewHolderForAdapterPosition(0)!!
            val thumb = firstHolder.itemView.findViewById<ImageView>(R.id.iv_image_thumb)!!
            thumb.setImageDrawable(ColorDrawable(Color.RED))
            val cancelledBefore = harness.cancelled.get()
            @Suppress("UNCHECKED_CAST")
            (rv.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>).onViewRecycled(firstHolder)
            ShadowLooper.idleMainLooper()

            assertNull("ImageAdapter.onViewRecycled() must clear thumb drawable", thumb.drawable)
            assertTrue(
                "ImageAdapter.onViewRecycled() must cancel active Coil request",
                harness.cancelled.get() > cancelledBefore,
            )

            // Scroll so the More row at position 50 and preceding ImageRow at 49 are visible,
            // and verify incremental pagination does NOT re-bind already visible ImageRow holders
            // and restores focus to oldMoreIndex (50).
            rv.scrollToPosition(50)
            ShadowLooper.idleMainLooper()

            val existingHolder49 = rv.findViewHolderForAdapterPosition(49)!!
            val existingThumb49 = existingHolder49.itemView.findViewById<ImageView>(R.id.iv_image_thumb)!!
            val sentinelDrawable = ColorDrawable(Color.MAGENTA)
            existingThumb49.setImageDrawable(sentinelDrawable)

            val moreRowView = rv.findViewHolderForAdapterPosition(50)!!.itemView
            moreRowView.performClick()
            ShadowLooper.idleMainLooper()

            assertEquals(55, rv.adapter?.itemCount)
            assertEquals(
                "showMore() must not re-bind already visible ImageRow holder at position 49",
                sentinelDrawable,
                existingThumb49.drawable,
            )
            val newRow50 = rv.findViewHolderForAdapterPosition(50)?.itemView
            assertNotNull("Newly inserted row at oldMoreIndex (50) must be laid out", newRow50)
            assertTrue(
                "showMore() must restore D-pad focus to oldMoreIndex (50)",
                newRow50!!.isFocused || dialog.currentFocus === newRow50,
            )

            // Closing the dialog must detach rv.adapter.
            dialog.dismiss()
            ShadowLooper.idleMainLooper()
            assertNull("ImageBrowserDialog.onStop() must detach rv.adapter", rv.adapter)
        } finally {
            harness.gate.complete(Unit)
            harness.loader.shutdown()
        }
    }

    @Test
    fun chatListAdapter_onViewRecycled_cancelsPendingCoilRequestAndClearsAvatarDrawable() {
        val harness = installPendingCoilLoader()
        try {
            val adapter = ChatListAdapter()
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val holder = adapter.onCreateViewHolder(parent, 0)
            parent.addView(holder.itemView)
            val chat =
                ChatModel(
                    id = 101L,
                    title = "Alice",
                    lastMessage = "Hi",
                    time = "10:00",
                    unreadCount = 0,
                    chatType = ChatType.DIRECT,
                    avatarLetters = "AL",
                    avatarPath = sampleImageFile.absolutePath,
                )
            adapter.submitList(listOf(chat))
            ShadowLooper.idleMainLooper()
            adapter.onBindViewHolder(holder, 0)
            ShadowLooper.idleMainLooper()

            val ivAvatar = holder.itemView.findViewById<ImageView>(R.id.iv_avatar)!!
            ivAvatar.setImageDrawable(ColorDrawable(Color.RED))
            assertTrue("Expected avatar Coil request to start", harness.started.get() >= 1)

            adapter.onViewRecycled(holder)
            ShadowLooper.idleMainLooper()

            assertNull("ChatListAdapter.onViewRecycled() must clear ivAvatar.drawable", ivAvatar.drawable)
            assertTrue("ChatListAdapter.onViewRecycled() must cancel active Coil request", harness.cancelled.get() >= 1)

            harness.gate.complete(Unit)
            ShadowLooper.idleMainLooper()
            assertNull("Cancelled Coil request must not write drawable back to recycled chat holder", ivAvatar.drawable)
        } finally {
            harness.gate.complete(Unit)
            harness.loader.shutdown()
        }
    }

    @Test
    fun callLogAdapter_onViewRecycled_cancelsPendingCoilRequestAndClearsAvatarDrawable() {
        val harness = installPendingCoilLoader()
        try {
            val adapter = CallLogAdapter()
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val holder = adapter.onCreateViewHolder(parent, 0)
            parent.addView(holder.itemView)
            val entry =
                CallLogEntry(
                    messageId = 500L,
                    chatId = 10L,
                    userId = 20L,
                    peerName = "Bob",
                    avatarLetters = "BO",
                    avatarFilePath = sampleImageFile.absolutePath,
                    isOutgoing = true,
                    isVideo = false,
                    outcome = CallOutcome.COMPLETED,
                    durationSec = 42,
                    dateSec = 1_700_000_000,
                    timeLabel = "10:05",
                )
            adapter.submitList(listOf(entry))
            ShadowLooper.idleMainLooper()
            adapter.onBindViewHolder(holder, 0)
            ShadowLooper.idleMainLooper()

            val ivAvatar = holder.itemView.findViewById<ImageView>(R.id.iv_call_log_avatar)!!
            ivAvatar.setImageDrawable(ColorDrawable(Color.RED))
            assertTrue("Expected call log avatar Coil request to start", harness.started.get() >= 1)

            adapter.onViewRecycled(holder)
            ShadowLooper.idleMainLooper()

            assertNull("CallLogAdapter.onViewRecycled() must clear ivAvatar.drawable", ivAvatar.drawable)
            assertTrue("CallLogAdapter.onViewRecycled() must cancel active Coil request", harness.cancelled.get() >= 1)

            harness.gate.complete(Unit)
            ShadowLooper.idleMainLooper()
            assertNull("Cancelled Coil request must not write drawable back to recycled call log holder", ivAvatar.drawable)
        } finally {
            harness.gate.complete(Unit)
            harness.loader.shutdown()
        }
    }

    @Test
    fun conversationAndProfileBindings_unbind_cancelsPendingCoilRequestsAndClearsDrawables() {
        val harness = installPendingCoilLoader()
        try {
            val inflater = LayoutInflater.from(activity)

            val convRoot = inflater.inflate(R.layout.view_chat_conversation, null)
            activity.setContentView(convRoot)
            val convBinding = ConversationBinding(rootView = convRoot, chatId = 1L)
            val ivConvAvatar = convBinding.ivConvAvatar!!
            ivConvAvatar.loadCircularAvatarOrFallback(sampleImageFile.absolutePath, "AL", null)
            ShadowLooper.idleMainLooper()
            ivConvAvatar.setImageDrawable(ColorDrawable(Color.RED))
            assertEquals(1, harness.started.get())

            convBinding.unbind()
            ShadowLooper.idleMainLooper()
            assertNull("ConversationBinding.unbind() must clear ivConvAvatar.drawable", ivConvAvatar.drawable)
            assertEquals("ConversationBinding.unbind() must cancel active Coil request", 1, harness.cancelled.get())

            val profileRoot = inflater.inflate(R.layout.view_profile, null)
            activity.setContentView(profileRoot)
            val profileBinding = ProfileBinding(rootView = profileRoot)
            val ivProfileAvatar = profileBinding.ivAvatar!!
            ivProfileAvatar.loadCircularAvatarOrFallback(sampleImageFile.absolutePath, "AL", null)
            ShadowLooper.idleMainLooper()
            ivProfileAvatar.setImageDrawable(ColorDrawable(Color.RED))
            assertEquals(2, harness.started.get())

            profileBinding.unbind()
            ShadowLooper.idleMainLooper()
            assertNull("ProfileBinding.unbind() must clear ivAvatar.drawable", ivProfileAvatar.drawable)
            assertEquals("ProfileBinding.unbind() must cancel active Coil request", 2, harness.cancelled.get())

            harness.gate.complete(Unit)
            ShadowLooper.idleMainLooper()
            assertNull(ivConvAvatar.drawable)
            assertNull(ivProfileAvatar.drawable)
        } finally {
            harness.gate.complete(Unit)
            harness.loader.shutdown()
        }
    }

    @Test
    fun searchDialog_detachesAdapterOnStopAndDismiss_andHandlesEarlyDismissSafely() {
        val mockCtx = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putInt(anyString(), anyInt())).thenReturn(editor)
        `when`(editor.putString(anyString(), anyString())).thenReturn(editor)
        `when`(mockCtx.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        val tm = TelegramManager(mockCtx)

        // 1. Early dismiss before show()/onCreate() must not throw UninitializedPropertyAccessException.
        val earlyDialog = SearchDialog(context, tm, onChatSelected = {}, onMessageSelected = { _, _ -> })
        earlyDialog.dismiss()

        // 2. Shown dialog detaches rvResults.adapter on dismiss().
        val shownDialog = SearchDialog(context, tm, onChatSelected = {}, onMessageSelected = { _, _ -> })
        shownDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("SearchDialog must attach an adapter to rvResults", shownDialog.rvResults.adapter)

        shownDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("SearchDialog.dismiss() must detach rvResults.adapter", shownDialog.rvResults.adapter)

        // 3. onStop() also detaches rvResults.adapter directly.
        val stoppedDialog = SearchDialog(context, tm, onChatSelected = {}, onMessageSelected = { _, _ -> })
        stoppedDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        stoppedDialog.rvResults.layoutManager = LinearLayoutManager(context)
        assertNotNull(stoppedDialog.rvResults.adapter)

        val onStopMethod = android.app.Dialog::class.java.getDeclaredMethod("onStop").apply { isAccessible = true }
        onStopMethod.invoke(stoppedDialog)
        assertNull("SearchDialog.onStop() must detach rvResults.adapter", stoppedDialog.rvResults.adapter)
        stoppedDialog.dismiss()
    }
}
