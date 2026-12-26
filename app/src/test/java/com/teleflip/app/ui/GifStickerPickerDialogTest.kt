package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Dimension
import coil.size.Size
import com.airbnb.lottie.LottieDrawable
import com.teleflip.app.R
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
@Suppress("LargeClass", "TooManyFunctions")
class GifStickerPickerDialogTest {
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

    private fun key(code: Int) = KeyEvent(KeyEvent.ACTION_DOWN, code)

    @Test
    fun testDialogInitializesWithGifPack() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, dialog.currentPackIndex)
        assertTrue(dialog.currentPack?.isGif == true)

        val tvTitle = dialog.findViewById<TextView>(R.id.tv_picker_title)
        assertNotNull(tvTitle)
        assertTrue(tvTitle.text.contains("1/${dialog.packCount}"))

        dialog.dismiss()
    }

    @Test
    fun testDialogInitializesWithStickerPackWhenInitialIsGifFalse() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(dialog.currentPack?.isGif == false)
        dialog.dismiss()
    }

    @Test
    fun testZeroKeyAndPoundCyclePacksWithWrapAround() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, dialog.currentPackIndex)

        // Keypad 0 advances forward
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        assertEquals(1, dialog.currentPackIndex)

        // # goes backward
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        assertEquals(0, dialog.currentPackIndex)

        // # at beginning wraps to last pack
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        assertEquals(dialog.packCount - 1, dialog.currentPackIndex)

        // Keypad 0 at last pack wraps to first pack
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        assertEquals(0, dialog.currentPackIndex)

        dialog.dismiss()
    }

    @Test
    fun testRightSoftkeyAndBackDismissPicker() {
        val dialogForRsk =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialogForRsk.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialogForRsk.isShowing)

        dialogForRsk.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_RIGHT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Right softkey must dismiss picker dialog", dialogForRsk.isShowing)

        val dialogForBack =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialogForBack.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialogForBack.isShowing)

        dialogForBack.dispatchKeyEvent(key(KeyEvent.KEYCODE_BACK))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Back button must dismiss picker dialog", dialogForBack.isShowing)
    }

    @Test
    fun testCenterKeyOpensGifPreviewAndSendsFromPreview() {
        telegramManager.saveGif(
            fileId = 1234,
            duration = 4,
            caption = "Test GIF",
            filePath = "/tmp/test.mp4",
        )

        var sentGif: SavedGifItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
                onSendGif = { sentGif = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val preview = ShadowDialog.getLatestDialog()
        assertTrue("Center key should open GifPreviewDialog", preview is GifPreviewDialog)
        assertTrue("Preview dialog should be showing", preview!!.isShowing)
        assertTrue("Picker should remain open while preview is showing", dialog.isShowing)
        assertEquals(null, sentGif)

        preview.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Center key in preview should send the GIF", sentGif)
        assertEquals(1234, sentGif?.fileId)
        assertFalse("Preview should be dismissed after sending", preview.isShowing)
        assertFalse("Picker should be dismissed after sending", dialog.isShowing)
    }

    @Test
    fun testCallKeyOpensGifPreviewAndRskOrBackDismissesOnlyPreview() {
        telegramManager.saveGif(
            fileId = 4321,
            duration = 2,
            caption = "Wave GIF",
            filePath = "/tmp/wave.mp4",
        )

        var sentGif: SavedGifItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
                onSendGif = { sentGif = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Call key opens preview; RSK dismisses only preview
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_CALL))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val previewRsk = ShadowDialog.getLatestDialog()
        assertTrue("Call key should open GifPreviewDialog", previewRsk is GifPreviewDialog)
        previewRsk!!.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_RIGHT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("RSK must dismiss preview", previewRsk.isShowing)
        assertTrue("Picker must stay open after preview RSK", dialog.isShowing)
        assertEquals(null, sentGif)

        // Reopen with Center; Back dismisses only preview
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val previewBack = ShadowDialog.getLatestDialog()
        assertTrue("Center key should reopen GifPreviewDialog", previewBack is GifPreviewDialog)
        previewBack!!.dispatchKeyEvent(key(KeyEvent.KEYCODE_BACK))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Back must dismiss preview", previewBack.isShowing)
        assertTrue("Picker must stay open after preview Back", dialog.isShowing)
        assertEquals(null, sentGif)

        dialog.dismiss()
    }

    @Test
    fun testReactionGifWithoutFilePathSendsImmediatelyWithoutPreview() {
        var sentGif: SavedGifItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
                onSendGif = { sentGif = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Advance from Saved GIFs to Reaction GIFs (items have null filePath)
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Reaction GIFs", dialog.currentPack?.title)
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Reaction GIF without filePath should send immediately", sentGif)
        assertFalse("Picker should be dismissed immediately", dialog.isShowing)
        assertFalse("GifPreviewDialog must not open for reaction GIFs", ShadowDialog.getLatestDialog() is GifPreviewDialog)
    }

    @Test
    fun testSoftkeyLabelsAndHintMatchRouting() {
        telegramManager.saveGif(
            fileId = 2468,
            duration = 3,
            caption = "Local GIF",
            filePath = "/tmp/local.mp4",
        )
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Options", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text)
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text)
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right)?.text)
        val hintText = dialog.findViewById<TextView>(R.id.tv_picker_hint)?.text?.toString().orEmpty()
        assertTrue("Hint should mention 0 Next", hintText.contains("0 Next"))
        assertTrue("Hint should mention * Search", hintText.contains("* Search"))
        assertTrue("Hint should mention # Prev", hintText.contains("# Prev"))

        dialog.dismiss()
    }

    @Test
    fun testOptionsMenuUninstallsInstalledPackAndRemovesSavedFavorites() {
        val mockClient = org.mockito.Mockito.mock(org.drinkless.tdlib.Client::class.java)
        var uninstalledSetId = 0L
        var removedStickerId = 0
        var removedGifId = 0
        org.mockito.Mockito.doAnswer { invocation ->
            val query = invocation.getArgument<org.drinkless.tdlib.TdApi.Function<*>>(0)
            val handler = invocation.getArgument<org.drinkless.tdlib.Client.ResultHandler>(1)
            when (query) {
                is org.drinkless.tdlib.TdApi.ChangeStickerSet -> {
                    if (!query.isInstalled) uninstalledSetId = query.setId
                    handler.onResult(org.drinkless.tdlib.TdApi.Ok())
                }
                is org.drinkless.tdlib.TdApi.RemoveFavoriteSticker -> {
                    removedStickerId = (query.sticker as org.drinkless.tdlib.TdApi.InputFileId).id
                    handler.onResult(org.drinkless.tdlib.TdApi.Ok())
                }
                is org.drinkless.tdlib.TdApi.RemoveSavedAnimation -> {
                    removedGifId = (query.animation as org.drinkless.tdlib.TdApi.InputFileId).id
                    handler.onResult(org.drinkless.tdlib.TdApi.Ok())
                }
            }
            null
        }.`when`(mockClient).send(org.mockito.Mockito.any(), org.mockito.Mockito.any())
        telegramManager.setTdClientForTesting(mockClient)
        telegramManager.addLocalSavedGif(SavedGifItem(fileId = 5501, durationSeconds = 2, caption = "Wave"))
        telegramManager.addLocalSavedSticker(StickerItem(fileId = 6601, emoji = "😺", setName = "Favs"))

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // LSK on Saved GIFs offers Remove Saved GIF
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val gifMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        gifMenu.dispatchKeyEvent(key(KeyEvent.KEYCODE_3))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val gifConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        gifConfirm.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(5501, removedGifId)
        assertTrue(dialog.currentPack?.items.orEmpty().isEmpty())

        // Navigate to Saved Stickers and remove saved sticker
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Saved Stickers", dialog.currentPack?.title)
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val stickerMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        stickerMenu.dispatchKeyEvent(key(KeyEvent.KEYCODE_3))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val stickerConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        stickerConfirm.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(6601, removedStickerId)
        assertTrue(dialog.currentPack?.items.orEmpty().isEmpty())

        // Load an installed sticker pack, move to it, and uninstall via Options
        dialog.onInstalledStickersLoaded(
            listOf(StickerSetModel(id = 88L, title = "Cats", stickers = listOf(StickerItem(7701, "🐱", null, "Cats")), isInstalled = true)),
        )
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(88L, dialog.currentPack?.setId)
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val packMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        packMenu.dispatchKeyEvent(key(KeyEvent.KEYCODE_3))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val packConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        packConfirm.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(88L, uninstalledSetId)
        assertTrue(dialog.packs.none { it.setId == 88L })

        dialog.dismiss()
    }

    @Test
    fun testNestedPreviewTracksDialogFocusFlowCount() {
        val controller = org.robolectric.Robolectric.buildActivity(com.teleflip.app.MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            telegramManager.saveGif(
                fileId = 9001,
                duration = 2,
                caption = "Focus GIF",
                filePath = "/tmp/focus.mp4",
            )
            var sentGif: SavedGifItem? = null
            val picker =
                GifStickerPickerDialog(
                    context = activity,
                    chat = testChat,
                    telegramManager = telegramManager,
                    initialIsGif = true,
                    onSendGif = { sentGif = it },
                )
            picker.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, activity.activeDialogCount)

            picker.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val preview = ShadowDialog.getLatestDialog() as? GifPreviewDialog
            assertNotNull("Preview dialog should open", preview)
            assertEquals(2, activity.activeDialogCount)

            // Dismissing preview keeps picker open with activeDialogCount == 1
            preview!!.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_RIGHT))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(picker.isShowing)
            assertEquals(1, activity.activeDialogCount)

            // Reopening preview and sending closes both dialogs -> activeDialogCount == 0
            picker.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val preview2 = ShadowDialog.getLatestDialog() as? GifPreviewDialog
            assertNotNull(preview2)
            assertEquals(2, activity.activeDialogCount)

            preview2!!.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(sentGif)
            assertFalse(preview2.isShowing)
            assertFalse(picker.isShowing)
            assertEquals(0, activity.activeDialogCount)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun testCenterKeySendsFocusedSticker() {
        telegramManager.saveSticker(
            fileId = 5678,
            emoji = "⭐",
            setName = "Stars",
            filePath = "/tmp/star.webp",
        )

        var sentSticker: StickerItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
                onSendSticker = { sentSticker = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text)

        // Center / Enter to select & send immediately without preview
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Center key should have sent a sticker", sentSticker)
        assertEquals(5678, sentSticker?.fileId)
        assertFalse("Dialog should be dismissed after sending", dialog.isShowing)
        assertFalse("Stickers must not open GifPreviewDialog", ShadowDialog.getLatestDialog() is GifPreviewDialog)
    }

    @Test
    fun testDpadNavigationInGrid() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_picker_grid)
        assertNotNull(rv)

        // D-pad down event should be accepted
        val consumed = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, key(KeyEvent.KEYCODE_DPAD_DOWN))
        // Standard D-pad returns false from onKeyDown so RecyclerView can handle it
        assertFalse(consumed)

        dialog.dismiss()
    }

    @Test
    fun testSaveStickerAndSaveGifInTelegramManager() {
        var stickerSaved = false
        telegramManager.saveSticker(
            fileId = 7711,
            emoji = "🎉",
            setName = "PartySet",
            filePath = "/path/to/sticker.webp",
        ) { success ->
            stickerSaved = success
        }
        assertTrue(stickerSaved)

        val localStickers = telegramManager.getLocalSavedStickers()
        val foundSticker = localStickers.find { it.fileId == 7711 }
        assertNotNull("Saved sticker should be in local list", foundSticker)
        assertEquals("🎉", foundSticker?.emoji)

        var gifSaved = false
        telegramManager.saveGif(
            fileId = 8822,
            duration = 3,
            caption = "Cool Loop",
            filePath = "/path/to/anim.mp4",
        ) { success ->
            gifSaved = success
        }
        assertTrue(gifSaved)

        val localGifs = telegramManager.getLocalSavedGifs()
        val foundGif = localGifs.find { it.fileId == 8822 }
        assertNotNull("Saved GIF should be in local list", foundGif)
        assertEquals("Cool Loop", foundGif?.caption)
    }

    @Test
    fun testAttachMenuContainsSendGifOptionAndOpensPicker() {
        val controller = org.robolectric.Robolectric.buildActivity(com.teleflip.app.MainActivity::class.java).setup()
        val activity = controller.get()
        val showAttachMenuMethod = com.teleflip.app.MainActivity::class.java.getDeclaredMethod("showAttachMenu", ChatModel::class.java)
        showAttachMenuMethod.isAccessible = true
        showAttachMenuMethod.invoke(activity, testChat)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val latestDialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog()
        assertNotNull(latestDialog)
        assertTrue(latestDialog is OptionsMenuDialog)

        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val options = optionsField.get(latestDialog) as List<MenuOption>

        // Attach menu consolidated GIF and Sticker entry into "Send Sticker / GIF".
        val openGifsOption = options.find { it.title.contains("Send Sticker / GIF", ignoreCase = true) }
        assertNotNull("Attach options menu must contain an option to open gifs", openGifsOption)

        openGifsOption?.action?.invoke()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val pickerDialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog()
        assertNotNull(pickerDialog)
        assertTrue("Picker dialog must be opened", pickerDialog is GifStickerPickerDialog)
    }

    @Test
    fun testGeneratePickerScreenshot() {
        telegramManager.saveGif(101, 3, "Party 🎉", null)
        telegramManager.saveSticker(202, "🔥", "Fire", null)
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rootView = dialog.findViewById<android.view.View>(R.id.layout_picker_dialog_root)
        assertNotNull(rootView)
        rootView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(533, android.view.View.MeasureSpec.EXACTLY),
        )
        rootView.layout(0, 0, 320, 533)

        val bitmap = android.graphics.Bitmap.createBitmap(320, 533, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        rootView.draw(canvas)

        val file = java.io.File("/tmp/picker_screenshot.png")
        java.io.FileOutputStream(file).use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(file.exists() && file.length() > 0)
        dialog.dismiss()
    }

    @Test
    fun testSearchAddsOneResultsPackAndReplacesIt() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val packsBefore = dialog.packCount

        // No TDLib client in the test, so the search lands empty —
        // the pack, its title, and the empty line are the contract.
        dialog.performSearch("  cat  ", isGif = true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(packsBefore + 1, dialog.packCount)
        assertEquals("🔎 GIFs: cat", dialog.currentPack?.title)
        assertEquals("cat", dialog.currentPack?.searchQuery)
        assertTrue(dialog.currentPack?.items?.isEmpty() == true)

        dialog.performSearch("dog", isGif = false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(packsBefore + 1, dialog.packCount)
        assertEquals("🔎 Stickers: dog", dialog.currentPack?.title)

        dialog.performSearch("   ", isGif = true)
        assertEquals("🔎 Stickers: dog", dialog.currentPack?.title)
        dialog.dismiss()
    }

    private fun layoutPicker(dialog: GifStickerPickerDialog): RecyclerView {
        val rootView = dialog.findViewById<View>(R.id.layout_picker_dialog_root)
        assertNotNull(rootView)
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(533, View.MeasureSpec.EXACTLY),
        )
        rootView.layout(0, 0, 320, 533)
        return dialog.findViewById(R.id.rv_picker_grid)
    }

    private fun writeSampleTgs(file: File) {
        val json = """{"v":"5.5.7","fr":30,"ip":0,"op":30,"w":512,"h":512,"nm":"PickerTgs","ddd":0,"assets":[],"layers":[]}"""
        GZIPOutputStream(FileOutputStream(file)).use { it.write(json.toByteArray()) }
    }

    @Test
    fun testPickerTgsLoadsBoundedStaticFrameAndDisposesOnRecycleAndStop() {
        val tgsFile = File(context.cacheDir, "picker_static_512.tgs")
        writeSampleTgs(tgsFile)

        val recordedRequests = mutableListOf<ImageRequest>()
        val recordedSizes = mutableListOf<Size>()
        val recordingLoader =
            ImageLoader.Builder(context)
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

        val previousLoader = Coil.imageLoader(context)
        Coil.setImageLoader(recordingLoader)
        try {
            telegramManager.saveSticker(
                fileId = 3101,
                emoji = "🎉",
                setName = "StaticTgs",
                filePath = tgsFile.absolutePath,
            )

            val dialog =
                GifStickerPickerDialog(
                    context = context,
                    chat = testChat,
                    telegramManager = telegramManager,
                    initialIsGif = false,
                )
            dialog.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val expectedPx = (48 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
            assertTrue("Expected at least one Coil request", recordedRequests.isNotEmpty())
            val req = recordedRequests.first()
            assertEquals(tgsFile, req.data)
            assertEquals(true, req.parameters.value<Boolean>(TgsDecoder.PARAM_STATIC_FRAME))
            assertTrue("Expected resolved decode size", recordedSizes.isNotEmpty())
            assertEquals(Dimension.Pixels(expectedPx), recordedSizes.first().width)
            assertEquals(Dimension.Pixels(expectedPx), recordedSizes.first().height)

            val holder = rv.findViewHolderForAdapterPosition(0)
            assertNotNull("Expected bound picker ViewHolder", holder)
            val ivThumb = holder!!.itemView.findViewById<ImageView>(R.id.iv_picker_thumb)
            val tvEmoji = holder.itemView.findViewById<TextView>(R.id.tv_picker_emoji)
            assertEquals(View.VISIBLE, ivThumb.visibility)
            assertEquals(View.GONE, tvEmoji.visibility)
            assertFalse("TGS picker cell must not hold an infinite LottieDrawable", ivThumb.drawable is LottieDrawable)
            assertTrue("TGS picker cell should render a static BitmapDrawable", ivThumb.drawable is BitmapDrawable)
            val bm = (ivThumb.drawable as BitmapDrawable).bitmap
            assertTrue("Decoded width (${bm.width}) must not exceed $expectedPx", bm.width <= expectedPx)
            assertTrue("Decoded height (${bm.height}) must not exceed $expectedPx", bm.height <= expectedPx)

            // Recycling clears the thumbnail drawable
            @Suppress("UNCHECKED_CAST")
            (rv.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>).onViewRecycled(holder)
            assertNull("onViewRecycled must clear ivThumb drawable", ivThumb.drawable)

            // Re-bind via pack display and verify onStop() / dismiss() clears attached children
            dialog.nextPack()
            dialog.prevPack()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val reboundHolder = rv.findViewHolderForAdapterPosition(0)
            assertNotNull(reboundHolder)
            val reboundThumb = reboundHolder!!.itemView.findViewById<ImageView>(R.id.iv_picker_thumb)
            assertNotNull("Rebound cell should load static thumbnail again", reboundThumb.drawable)

            dialog.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("onStop() must clear attached thumbnail drawables", reboundThumb.drawable)
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
            tgsFile.delete()
        }
    }

    @Test
    fun testPickerMissingFileTriggersCoilOnErrorFallbackAndBlankPathDisposes() {
        val missingPath = File(context.cacheDir, "does_not_exist_picker_item.webp").absolutePath
        var errorCount = 0
        val recordingLoader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .eventListener(
                    object : EventListener {
                        override fun onError(
                            request: ImageRequest,
                            result: ErrorResult,
                        ) {
                            errorCount++
                        }
                    },
                )
                .build()

        val previousLoader = Coil.imageLoader(context)
        Coil.setImageLoader(recordingLoader)
        try {
            telegramManager.saveSticker(
                fileId = 3102,
                emoji = "🔥",
                setName = "MissingFileSet",
                filePath = missingPath,
            )

            val dialog =
                GifStickerPickerDialog(
                    context = context,
                    chat = testChat,
                    telegramManager = telegramManager,
                    initialIsGif = false,
                )
            dialog.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertTrue("Missing file should be handed to Coil instead of skipped on main thread", errorCount >= 1)
            val holder = rv.findViewHolderForAdapterPosition(0)
            assertNotNull(holder)
            val ivThumb = holder!!.itemView.findViewById<ImageView>(R.id.iv_picker_thumb)
            val tvEmoji = holder.itemView.findViewById<TextView>(R.id.tv_picker_emoji)
            assertNull("onError must leave ivThumb drawable cleared", ivThumb.drawable)
            assertEquals(View.GONE, ivThumb.visibility)
            assertEquals(View.VISIBLE, tvEmoji.visibility)
            assertEquals("🔥", tvEmoji.text.toString())

            // Switching to Popular Stickers (blank filePath) must keep ivThumb disposed and hidden
            dialog.nextPack()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val blankHolder = rv.findViewHolderForAdapterPosition(0)
            assertNotNull(blankHolder)
            val blankThumb = blankHolder!!.itemView.findViewById<ImageView>(R.id.iv_picker_thumb)
            val blankEmoji = blankHolder.itemView.findViewById<TextView>(R.id.tv_picker_emoji)
            assertNull(blankThumb.drawable)
            assertEquals(View.GONE, blankThumb.visibility)
            assertEquals(View.VISIBLE, blankEmoji.visibility)

            dialog.dismiss()
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
        }
    }

    @Test
    fun testGifPreviewDialogBoundsDecodeSizeAndDisposesOnStop() {
        val sampleFile = File(context.cacheDir, "preview_sample.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        FileOutputStream(sampleFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        val recordedSizes = mutableListOf<Size>()
        var successCount = 0
        val recordingLoader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .eventListener(
                    object : EventListener {
                        override fun resolveSizeEnd(
                            request: ImageRequest,
                            size: Size,
                        ) {
                            recordedSizes.add(size)
                        }

                        override fun onSuccess(
                            request: ImageRequest,
                            result: SuccessResult,
                        ) {
                            successCount++
                        }
                    },
                )
                .build()

        val previousLoader = Coil.imageLoader(context)
        Coil.setImageLoader(recordingLoader)
        try {
            val preview =
                GifPreviewDialog(
                    context = context,
                    title = "Preview GIF",
                    filePath = sampleFile.absolutePath,
                    onSend = {},
                )
            preview.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val expectedWidth = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val expectedHeight = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            assertTrue("GifPreviewDialog should issue a bounded Coil request", recordedSizes.isNotEmpty())
            assertEquals(Dimension.Pixels(expectedWidth), recordedSizes.first().width)
            assertEquals(Dimension.Pixels(expectedHeight), recordedSizes.first().height)
            assertEquals(1, successCount)

            val ivPreview = preview.findViewById<ImageView>(R.id.iv_gif_preview)
            assertNotNull(ivPreview)
            assertNotNull("Preview ImageView should have a loaded drawable", ivPreview.drawable)

            preview.dismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("GifPreviewDialog.onStop() must clear iv_gif_preview drawable", ivPreview.drawable)
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
            sampleFile.delete()
        }
    }

    private fun focusedAdapterPosition(rv: RecyclerView): Int {
        val focused = rv.findFocus() ?: return RecyclerView.NO_POSITION
        return rv.findContainingViewHolder(focused)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
    }

    @Test
    fun testInstalledStickersLoadedWhileViewingPopularStickersPreservesPackAndFocus() {
        var sentSticker: StickerItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
                onSendSticker = { sentSticker = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Advance from Saved Stickers (index 2) to Popular Stickers (index 3)
        dialog.nextPack()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Popular Stickers", dialog.currentPack?.title)
        assertEquals(3, dialog.currentPackIndex)

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val targetHolder = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(targetHolder)
        assertTrue(targetHolder!!.itemView.requestFocus())
        assertEquals(2, focusedAdapterPosition(rv))

        val sets =
            listOf(
                StickerSetModel(10L, "Cats", listOf(StickerItem(901, "🐱", null, "Cats"))),
                StickerSetModel(20L, "Dogs", listOf(StickerItem(902, "🐶", null, "Dogs"))),
            )
        dialog.onInstalledStickersLoaded(sets)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Popular Stickers", dialog.currentPack?.title)
        assertEquals(5, dialog.currentPackIndex)
        assertEquals(6, dialog.packCount)
        assertEquals("Pack 6/6", dialog.findViewById<TextView>(R.id.tv_picker_title)?.text?.toString())
        assertEquals(2, focusedAdapterPosition(rv))

        dialog.activateFocusedItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("😂", sentSticker?.emoji)
    }

    @Test
    fun testInstalledStickersLoadedWhileViewingEarlierPackUpdatesHeaderOnly() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Advance from Saved GIFs (index 0) to Reaction GIFs (index 1)
        dialog.nextPack()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Reaction GIFs", dialog.currentPack?.title)
        assertEquals(1, dialog.currentPackIndex)

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val holder = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(holder)
        assertTrue(holder!!.itemView.requestFocus())

        dialog.onInstalledStickersLoaded(
            listOf(StickerSetModel(30L, "Birds", listOf(StickerItem(903, "🐦", null, "Birds")))),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, dialog.currentPackIndex)
        assertEquals("Reaction GIFs", dialog.currentPack?.title)
        assertEquals("Pack 2/5", dialog.findViewById<TextView>(R.id.tv_picker_title)?.text?.toString())
        assertEquals(2, focusedAdapterPosition(rv))
        dialog.dismiss()
    }

    @Test
    fun testSavedGifsLoadedPrependingRemoteItemsPreservesFocusedFileIdAndSoftkey() {
        telegramManager.saveGif(fileId = 101, duration = 2, caption = "Local 1", filePath = null)
        telegramManager.saveGif(fileId = 102, duration = 3, caption = "Local 2", filePath = "/tmp/local2.mp4")

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val localHolder = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(localHolder)
        assertTrue(localHolder!!.itemView.requestFocus())
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())

        val mergedRemote =
            listOf(
                SavedGifItem(fileId = 201, filePath = null, durationSeconds = 1, caption = "Remote 1"),
                SavedGifItem(fileId = 202, filePath = null, durationSeconds = 1, caption = "Remote 2"),
                SavedGifItem(fileId = 101, filePath = null, durationSeconds = 2, caption = "Local 1"),
                SavedGifItem(fileId = 102, filePath = "/tmp/local2.mp4", durationSeconds = 3, caption = "Local 2"),
            )
        dialog.onSavedGifsLoaded(mergedRemote)
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(3, focusedAdapterPosition(rv))
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        dialog.dismiss()
    }

    @Test
    fun testSavedStickersLoadedPrependingRemoteItemsPreservesFocusedFileId() {
        telegramManager.saveSticker(fileId = 301, emoji = "😀", setName = "Local", filePath = null)
        telegramManager.saveSticker(fileId = 302, emoji = "🎯", setName = "Local", filePath = null)

        var sentSticker: StickerItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
                onSendSticker = { sentSticker = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val localHolder = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(localHolder)
        assertTrue(localHolder!!.itemView.requestFocus())

        val mergedRemote =
            listOf(
                StickerItem(fileId = 401, emoji = "🌟", filePath = null, setName = "Favorites"),
                StickerItem(fileId = 301, emoji = "😀", filePath = null, setName = "Local"),
                StickerItem(fileId = 302, emoji = "🎯", filePath = null, setName = "Local"),
            )
        dialog.onSavedStickersLoaded(mergedRemote)
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, focusedAdapterPosition(rv))
        dialog.activateFocusedItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(302, sentSticker?.fileId)
    }

    @Test
    fun testSavedGifsLoadedWhenFocusedItemRemovedClampsToNearestValidIndex() {
        telegramManager.saveGif(fileId = 501, duration = 2, caption = "One", filePath = null)
        telegramManager.saveGif(fileId = 502, duration = 2, caption = "Two", filePath = null)
        telegramManager.saveGif(fileId = 503, duration = 2, caption = "Three", filePath = null)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val holder = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(holder)
        assertTrue(holder!!.itemView.requestFocus())

        val shorterRemote =
            listOf(
                SavedGifItem(fileId = 601, filePath = null, durationSeconds = 1, caption = "New 1"),
                SavedGifItem(fileId = 602, filePath = "/tmp/new2.mp4", durationSeconds = 1, caption = "New 2"),
            )
        dialog.onSavedGifsLoaded(shorterRemote)
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, focusedAdapterPosition(rv))
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        dialog.dismiss()
    }

    @Test
    fun testSavedGifsLoadedWhenStartingEmptyMovesFocusToZeroAndUpdatesSoftkey() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val emptyView = dialog.findViewById<TextView>(R.id.tv_picker_empty)
        assertEquals(View.VISIBLE, emptyView?.visibility)
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())

        dialog.onSavedGifsLoaded(
            listOf(SavedGifItem(fileId = 701, filePath = "/tmp/g701.mp4", durationSeconds = 2, caption = "First")),
        )
        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, emptyView?.visibility)
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        assertEquals(0, focusedAdapterPosition(rv))
        dialog.dismiss()
    }

    @Test
    fun testSavedGifsLoadedWithUnchangedItemsSkipsGridRefresh() {
        telegramManager.saveGif(fileId = 801, duration = 2, caption = "Same 1", filePath = null)
        telegramManager.saveGif(fileId = 802, duration = 2, caption = "Same 2", filePath = null)

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val holder = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(holder)
        assertTrue(holder!!.itemView.requestFocus())

        dialog.onSavedGifsLoaded(telegramManager.getLocalSavedGifs())
        assertEquals(1, focusedAdapterPosition(rv))
        dialog.dismiss()
    }

    @Test
    fun testLateRemoteCallbacksIgnoredAfterDismiss() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        dialog.onSavedGifsLoaded(listOf(SavedGifItem(910, "/tmp/late.mp4", 2, "Late GIF")))
        dialog.onSavedStickersLoaded(listOf(StickerItem(911, "🎉", null, "Late")))
        dialog.onInstalledStickersLoaded(
            listOf(StickerSetModel(99L, "LateSet", listOf(StickerItem(912, "🔥", null, "LateSet")))),
        )

        assertEquals(0, dialog.packCount)
        assertTrue(dialog.packs.isEmpty())
    }

    @Test
    fun testOnStopClearsPacksAndDetachesGridAdapter() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_picker_grid)
        assertNotNull(rv.adapter)
        assertTrue(dialog.packs.isNotEmpty())

        dialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("onStop() must clear packs", dialog.packs.isEmpty())
        assertNull("onStop() must detach RecyclerView adapter", rv.adapter)
    }

    @Test
    fun testPickerSendClosuresDoNotCaptureDialogInstance() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).create().get()
        val coordinator =
            PaidMessageSendCoordinator(
                activity = activity,
                telegramManager = { telegramManager },
                starsTopUpRecovery = { mock(StarsTopUpRecoveryCoordinator::class.java) },
                notify = { _, _ -> },
                layoutPaidMessageBanner = { null },
                tvPaidMessageBannerText = { null },
                btnSendMessage = { null },
                activeChat = { testChat },
                isEditing = { false },
            )

        telegramManager.saveGif(
            fileId = 2233,
            duration = 3,
            caption = "Leak Check GIF",
            filePath = "/tmp/leak_check.mp4",
        )
        val gifDialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
                paidMessageSendCoordinator = coordinator,
            )
        gifDialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val sendGifMethod =
            GifStickerPickerDialog::class.java.getDeclaredMethod("sendGifItem", PickerItem::class.java).apply {
                isAccessible = true
            }
        sendGifMethod.invoke(
            gifDialog,
            PickerItem(
                id = "gif_2233",
                title = "Leak Check GIF",
                emoji = "",
                isGif = true,
                fileId = 2233,
                filePath = "/tmp/leak_check.mp4",
                rawGif = SavedGifItem(2233, "/tmp/leak_check.mp4", 3, "Leak Check GIF"),
            ),
        )
        gifDialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val gifAction = coordinator.pendingSendActionForTesting(testChat.id)
        assertNotNull("GIF send must record a pending send action", gifAction)
        assertNoDialogReference(gifAction!!)

        val stickerChat = testChat.copy(id = 1002L)
        val stickerDialog =
            GifStickerPickerDialog(
                context = context,
                chat = stickerChat,
                telegramManager = telegramManager,
                initialIsGif = false,
                paidMessageSendCoordinator = coordinator,
            )
        stickerDialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val sendStickerMethod =
            GifStickerPickerDialog::class.java.getDeclaredMethod("sendStickerItem", PickerItem::class.java).apply {
                isAccessible = true
            }
        sendStickerMethod.invoke(
            stickerDialog,
            PickerItem(
                id = "sticker_4455",
                title = "Sticker",
                emoji = "🔥",
                isGif = false,
                fileId = 4455,
            ),
        )
        stickerDialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val stickerAction = coordinator.pendingSendActionForTesting(stickerChat.id)
        assertNotNull("Sticker send must record a pending send action", stickerAction)
        assertNoDialogReference(stickerAction!!)
    }

    private fun assertNoDialogReference(action: Any) {
        val fields = action.javaClass.declaredFields
        for (field in fields) {
            field.isAccessible = true
            val value = field.get(action)
            assertFalse(
                "Closure field ${field.name} must not capture GifStickerPickerDialog",
                value is GifStickerPickerDialog,
            )
        }
    }

    @Test
    fun testAsyncThumbnailUpdatePreservesNonZeroGridFocusInPlace() {
        val sampleFile = File(context.cacheDir, "picker_thumb_953.png")
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        FileOutputStream(sampleFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        try {
            telegramManager.saveSticker(fileId = 951, emoji = "😀", setName = "Focus", filePath = null)
            telegramManager.saveSticker(fileId = 952, emoji = "🔥", setName = "Focus", filePath = null)
            telegramManager.saveSticker(fileId = 953, emoji = "🎯", setName = "Focus", filePath = null)

            var sentSticker: StickerItem? = null
            val dialog =
                GifStickerPickerDialog(
                    context = context,
                    chat = testChat,
                    telegramManager = telegramManager,
                    initialIsGif = false,
                    onSendSticker = { sentSticker = it },
                )
            dialog.show()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val rv = layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNull("Picker grid must disable RecyclerView itemAnimator", rv.itemAnimator)

            val holderBefore = rv.findViewHolderForAdapterPosition(2)
            assertNotNull("Cell 2 ViewHolder should be bound", holderBefore)
            assertTrue(holderBefore!!.itemView.requestFocus())
            assertEquals(2, focusedAdapterPosition(rv))

            telegramManager.onResult(
                TdApi.UpdateFile(
                    TdApi.File().apply {
                        id = 953
                        local =
                            TdApi.LocalFile().apply {
                                isDownloadingCompleted = true
                                path = sampleFile.absolutePath
                            }
                    },
                ),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            layoutPicker(dialog)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Focus must stay on cell 2 after thumbnail update", 2, focusedAdapterPosition(rv))
            assertSame(
                "Payload binding must reuse existing ViewHolder without swapping it",
                holderBefore,
                rv.findViewHolderForAdapterPosition(2),
            )

            dialog.activateFocusedItem()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(953, sentSticker?.fileId)
            assertEquals(sampleFile.absolutePath, sentSticker?.filePath)
        } finally {
            sampleFile.delete()
        }
    }

    private fun repeatKey(
        code: Int,
        repeatCount: Int = 1,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, repeatCount)

    private fun moveFocusOutsideGrid(dialog: GifStickerPickerDialog) {
        val titleView = dialog.findViewById<View>(R.id.tv_picker_title)
        assertNotNull(titleView)
        titleView.isFocusable = true
        titleView.isFocusableInTouchMode = true
        assertTrue(titleView.requestFocus())
    }

    @Test
    fun testRepeatedShortcutKeyDownEventsAreConsumedAndIgnored() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, dialog.currentPackIndex)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_0, repeatKey(KeyEvent.KEYCODE_0)))
        assertEquals("Repeated 0 must not advance pack", 0, dialog.currentPackIndex)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, repeatKey(KeyEvent.KEYCODE_POUND)))
        assertEquals("Repeated # must not rewind pack", 0, dialog.currentPackIndex)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, repeatKey(KeyEvent.KEYCODE_STAR)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Repeated * must not open search dialog", ShadowDialog.getLatestDialog() is KeypadTextDialog)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_SEARCH, repeatKey(KeyEvent.KEYCODE_SEARCH)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Repeated Search must not open search dialog", ShadowDialog.getLatestDialog() is KeypadTextDialog)

        dialog.dismiss()
    }

    @Test
    fun testSearchDialogDoesNotStackWhileAlreadyShowing() {
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, key(KeyEvent.KEYCODE_STAR)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val firstSearch = ShadowDialog.getLatestDialog()
        assertTrue("Initial * must open KeypadTextDialog", firstSearch is KeypadTextDialog)
        assertTrue(firstSearch!!.isShowing)
        val showingBefore = ShadowDialog.getShownDialogs().count { it is KeypadTextDialog && it.isShowing }
        assertEquals(1, showingBefore)

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, key(KeyEvent.KEYCODE_STAR)))
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_SEARCH, key(KeyEvent.KEYCODE_SEARCH)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val showingAfter = ShadowDialog.getShownDialogs().count { it is KeypadTextDialog && it.isShowing }
        assertEquals("Duplicate search dialogs must not stack", 1, showingAfter)
        assertSame(firstSearch, ShadowDialog.getLatestDialog())

        firstSearch.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_SEARCH, key(KeyEvent.KEYCODE_SEARCH)))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val secondSearch = ShadowDialog.getLatestDialog()
        assertTrue("Search should reopen after previous search dialog dismisses", secondSearch is KeypadTextDialog)
        assertTrue(secondSearch!!.isShowing)
        assertFalse(secondSearch == firstSearch)

        secondSearch.dismiss()
        dialog.dismiss()
    }

    @Test
    fun testDismissingChildDialogsAndRegainingWindowFocusRestoresNonZeroTile() {
        telegramManager.saveGif(fileId = 1101, duration = 2, caption = "One", filePath = "/tmp/g1.mp4")
        telegramManager.saveGif(fileId = 1102, duration = 2, caption = "Two", filePath = "/tmp/g2.mp4")
        telegramManager.saveGif(fileId = 1103, duration = 2, caption = "Three", filePath = "/tmp/g3.mp4")

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val tile2 = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(tile2)
        assertTrue(tile2!!.itemView.requestFocus())
        assertEquals(2, focusedAdapterPosition(rv))

        // 1. KeypadTextDialog dismiss restores focus to tile 2
        dialog.onKeyDown(KeyEvent.KEYCODE_STAR, key(KeyEvent.KEYCODE_STAR))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val searchDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))
        searchDialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Search dismiss must restore focus to tile 2", 2, focusedAdapterPosition(rv))

        // 2. OptionsMenuDialog dismiss restores focus to tile 2
        dialog.showOptionsMenu()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))
        optionsDialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Options dismiss must restore focus to tile 2", 2, focusedAdapterPosition(rv))

        // 3. GifPreviewDialog dismiss restores focus to tile 2
        dialog.activateFocusedItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val previewDialog = ShadowDialog.getLatestDialog() as GifPreviewDialog
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))
        previewDialog.dismiss()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Preview dismiss must restore focus to tile 2", 2, focusedAdapterPosition(rv))

        // 4. Regaining window focus restores focus to tile 2
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))
        dialog.onWindowFocusChanged(true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Window focus regain must restore focus to tile 2", 2, focusedAdapterPosition(rv))

        dialog.dismiss()
    }

    @Test
    fun testAsyncSavedGifsRefreshPreservesTrackedItemWhenGridFocusIsAbsent() {
        telegramManager.saveGif(fileId = 1201, duration = 2, caption = "Local 1", filePath = null)
        telegramManager.saveGif(fileId = 1202, duration = 2, caption = "Local 2", filePath = "/tmp/local1202.mp4")

        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = true,
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val tile1 = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(tile1)
        assertTrue(tile1!!.itemView.requestFocus())
        assertEquals(1, focusedAdapterPosition(rv))

        // Simulate grid losing focus before async refresh completes
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))

        val refreshed =
            listOf(
                SavedGifItem(fileId = 1299, filePath = null, durationSeconds = 1, caption = "Remote 1"),
                SavedGifItem(fileId = 1201, filePath = null, durationSeconds = 2, caption = "Local 1"),
                SavedGifItem(fileId = 1202, filePath = "/tmp/local1202.mp4", durationSeconds = 2, caption = "Local 2"),
            )
        dialog.onSavedGifsLoaded(refreshed)
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Tracked GIF 1202 must remain focused at its new index", 2, focusedAdapterPosition(rv))
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        dialog.dismiss()
    }

    @Test
    fun testAsyncSavedStickersRefreshPreservesTrackedItemWhenGridFocusIsAbsent() {
        telegramManager.saveSticker(fileId = 1301, emoji = "😀", setName = "Local", filePath = null)
        telegramManager.saveSticker(fileId = 1302, emoji = "🎯", setName = "Local", filePath = null)

        var sentSticker: StickerItem? = null
        val dialog =
            GifStickerPickerDialog(
                context = context,
                chat = testChat,
                telegramManager = telegramManager,
                initialIsGif = false,
                onSendSticker = { sentSticker = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val rv = layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val tile1 = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(tile1)
        assertTrue(tile1!!.itemView.requestFocus())
        assertEquals(1, focusedAdapterPosition(rv))

        // Simulate grid losing focus before async refresh completes
        moveFocusOutsideGrid(dialog)
        assertEquals(RecyclerView.NO_POSITION, focusedAdapterPosition(rv))

        val refreshed =
            listOf(
                StickerItem(fileId = 1398, emoji = "🌟", filePath = null, setName = "Fav"),
                StickerItem(fileId = 1399, emoji = "🔥", filePath = null, setName = "Fav"),
                StickerItem(fileId = 1301, emoji = "😀", filePath = null, setName = "Local"),
                StickerItem(fileId = 1302, emoji = "🎯", filePath = null, setName = "Local"),
            )
        dialog.onSavedStickersLoaded(refreshed)
        layoutPicker(dialog)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Tracked sticker 1302 must remain focused at its new index", 3, focusedAdapterPosition(rv))
        dialog.activateFocusedItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1302, sentSticker?.fileId)
    }
}
