package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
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
    fun testLskAndPoundCyclePacksWithWrapAround() {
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

        // LSK advances forward
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(1, dialog.currentPackIndex)

        // # goes backward
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        assertEquals(0, dialog.currentPackIndex)

        // # at beginning wraps to last pack
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        assertEquals(dialog.packCount - 1, dialog.currentPackIndex)

        // LSK at last pack wraps to first pack
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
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
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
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

        assertEquals("Next", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text)
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text)
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right)?.text)
        val hintText = dialog.findViewById<TextView>(R.id.tv_picker_hint)?.text?.toString().orEmpty()
        assertTrue("Hint should mention * Search", hintText.contains("* Search"))
        assertTrue("Hint should mention # Prev", hintText.contains("# Prev"))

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

        // Attach menu renamed the entry from "Open GIFs" to "Send GIF".
        val openGifsOption = options.find { it.title.contains("Send GIF", ignoreCase = true) }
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
}
