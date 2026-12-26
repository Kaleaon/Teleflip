package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h480dp-mdpi", application = Application::class)
class GifStickerPickerLoadingStateTest {
    private lateinit var context: Application
    private lateinit var telegramManager: TelegramManager
    private val testChat = ChatModel(1001L, "Alice", "Hello", "10:00", 0, ChatType.DIRECT, "A")

    @Before
    fun setUp() {
        context =
            ApplicationProvider.getApplicationContext<Application>().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        telegramManager = TelegramManager(context)
    }

    private fun layoutAtViewport(
        dialog: GifStickerPickerDialog,
        width: Int,
        height: Int,
    ): View {
        val rootView = dialog.findViewById<View>(R.id.layout_picker_dialog_root)
        assertNotNull(rootView)
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        rootView.layout(0, 0, width, height)
        return rootView
    }

    @Test
    fun testEmptyGifCacheShowsLoadingThenTransitionsToEmptyOn240x320And320x480() {
        val client = mock(Client::class.java)
        var savedAnimationsHandler: Client.ResultHandler? = null
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.GetSavedAnimations) {
                savedAnimationsHandler = handler
            }
            null
        }.`when`(client).send(any(), any())
        telegramManager.setTdClientForTesting(client)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Expected GetSavedAnimations request to be dispatched", savedAnimationsHandler)
        val loadingView = dialog.findViewById<ProgressBar>(R.id.pb_picker_loading)
        val emptyView = dialog.findViewById<TextView>(R.id.tv_picker_empty)
        assertEquals(View.VISIBLE, loadingView?.visibility)
        assertEquals(View.VISIBLE, emptyView?.visibility)
        assertEquals("Loading saved GIFs…", emptyView?.text?.toString())
        assertTrue(dialog.currentPack?.isLoading == true)

        // Verify layout fits cleanly on both 240x320 and 320x480 viewports
        layoutAtViewport(dialog, 240, 320)
        assertTrue(loadingView!!.width > 0 && loadingView.height > 0)
        assertTrue(emptyView!!.width > 0 && emptyView.height > 0)

        layoutAtViewport(dialog, 320, 480)
        assertTrue(loadingView.width > 0 && loadingView.height > 0)
        assertTrue(emptyView.width > 0 && emptyView.height > 0)

        // Remote returns empty list -> spinner hides and true empty copy appears
        savedAnimationsHandler?.onResult(TdApi.Animations().apply { animations = emptyArray() })
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, loadingView.visibility)
        assertEquals(View.VISIBLE, emptyView.visibility)
        assertEquals("No GIFs saved yet", emptyView.text.toString())
        assertFalse(dialog.currentPack?.isLoading == true)

        dialog.dismiss()
    }

    @Test
    fun testEmptyGifCacheShowsLoadingThenTransitionsToGridAndFocusesItemZero() {
        val client = mock(Client::class.java)
        var savedAnimationsHandler: Client.ResultHandler? = null
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.GetSavedAnimations) {
                savedAnimationsHandler = handler
            }
            null
        }.`when`(client).send(any(), any())
        telegramManager.setTdClientForTesting(client)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val loadingView = dialog.findViewById<ProgressBar>(R.id.pb_picker_loading)
        val emptyView = dialog.findViewById<TextView>(R.id.tv_picker_empty)
        assertEquals(View.VISIBLE, loadingView?.visibility)
        assertEquals("Loading saved GIFs…", emptyView?.text?.toString())

        val anim1 =
            TdApi.Animation().apply {
                duration = 2
                fileName = "wave.mp4"
                animation =
                    TdApi.File().apply {
                        id = 401
                        local = TdApi.LocalFile().apply { path = "" }
                    }
            }
        val anim2 =
            TdApi.Animation().apply {
                duration = 3
                fileName = "clap.mp4"
                animation =
                    TdApi.File().apply {
                        id = 402
                        local = TdApi.LocalFile().apply { path = "" }
                    }
            }
        savedAnimationsHandler?.onResult(TdApi.Animations().apply { animations = arrayOf(anim1, anim2) })
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutAtViewport(dialog, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_picker_grid)
        assertEquals(View.GONE, loadingView?.visibility)
        assertEquals(View.GONE, emptyView?.visibility)
        assertFalse(dialog.currentPack?.isLoading == true)
        assertEquals(2, rv?.adapter?.itemCount)
        val focused = rv?.findFocus()
        assertNotNull("First grid tile should receive focus after remote load", focused)
        assertEquals(0, rv?.findContainingViewHolder(focused!!)?.bindingAdapterPosition)

        dialog.dismiss()
    }

    @Test
    fun testEmptyStickerCacheShowsLoadingThenTransitionsToEmpty() {
        val client = mock(Client::class.java)
        var favoriteStickersHandler: Client.ResultHandler? = null
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.GetFavoriteStickers) {
                favoriteStickersHandler = handler
            }
            null
        }.`when`(client).send(any(), any())
        telegramManager.setTdClientForTesting(client)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Expected GetFavoriteStickers request to be dispatched", favoriteStickersHandler)
        val loadingView = dialog.findViewById<ProgressBar>(R.id.pb_picker_loading)
        val emptyView = dialog.findViewById<TextView>(R.id.tv_picker_empty)
        assertEquals(View.VISIBLE, loadingView?.visibility)
        assertEquals(View.VISIBLE, emptyView?.visibility)
        assertEquals("Loading saved stickers…", emptyView?.text?.toString())

        favoriteStickersHandler?.onResult(TdApi.Stickers().apply { stickers = emptyArray() })
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, loadingView?.visibility)
        assertEquals(View.VISIBLE, emptyView?.visibility)
        assertEquals("No stickers saved yet", emptyView?.text?.toString())
        assertFalse(dialog.currentPack?.isLoading == true)

        dialog.dismiss()
    }
}
