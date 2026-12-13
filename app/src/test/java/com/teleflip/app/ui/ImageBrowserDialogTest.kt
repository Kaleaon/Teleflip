// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.ImageBrowserHelper.ImageEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ImageBrowserDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    private fun entries(count: Int): List<ImageEntry> = (1..count).map { ImageEntry("pic$it.jpg", "/sdcard/pic$it.jpg", 1000L * it, 2048L) }

    private fun showDialog(
        initialEntries: List<ImageEntry> = entries(3),
        onOpenImage: (ImageEntry, List<ImageEntry>, Int) -> Unit = { _, _, _ -> },
    ): ImageBrowserDialog {
        val dialog = ImageBrowserDialog(context, onOpenImage, initialEntries = initialEntries)
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull("dialog must carry the options RecyclerView", rv)
        rv!!.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 480, 800)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return dialog
    }

    private fun rowView(
        dialog: ImageBrowserDialog,
        position: Int,
    ): View {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        val holder = rv.findViewHolderForAdapterPosition(position)
        assertNotNull("row $position must be laid out", holder)
        return holder!!.itemView
    }

    @Test
    fun titleNamesSdCardSource() {
        val dialog = showDialog()
        val title = dialog.findViewById<TextView>(R.id.tv_menu_title)
        assertEquals("🖼 Pictures — SD card", title?.text?.toString())
    }

    @Test
    fun showsImageRowsForInitialEntries() {
        val dialog = showDialog()
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        assertEquals(3, rv.adapter?.itemCount)
        val name = rowView(dialog, 0).findViewById<TextView>(R.id.tv_image_name)
        assertEquals("pic1.jpg", name?.text?.toString())
        val meta = rowView(dialog, 0).findViewById<TextView>(R.id.tv_image_meta)
        assertTrue("meta must carry the size: ${meta?.text}", meta?.text?.toString()?.contains("2.0 KB") == true)
    }

    @Test
    fun centerOnImageRowOpensIt() {
        var opened: ImageEntry? = null
        var openedPosition = -1
        var openedList: List<ImageEntry>? = null
        val dialog =
            showDialog(onOpenImage = { entry, entries, position ->
                opened = entry
                openedList = entries
                openedPosition = position
            })
        rowView(dialog, 1).performClick()
        assertEquals("pic2.jpg", opened?.name)
        assertEquals(1, openedPosition)
        assertEquals(3, openedList?.size)
        assertEquals("pic1.jpg", openedList?.get(0)?.name)
    }

    @Test
    fun centerKeyOnFocusedRowOpensItWithListAndPosition() {
        var opened: ImageEntry? = null
        var openedPosition = -1
        val dialog =
            showDialog(onOpenImage = { entry, _, position ->
                opened = entry
                openedPosition = position
            })
        rowView(dialog, 2).requestFocus()
        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Center key must be consumed by the dialog", handled)
        assertEquals("pic3.jpg", opened?.name)
        assertEquals(2, openedPosition)
    }

    @Test
    fun showsMoreRowPastOnePageAndExpandsOnCenter() {
        val dialog = showDialog(initialEntries = entries(55))
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        assertEquals(51, rv.adapter?.itemCount)
        rv.scrollToPosition(50)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val moreLabel = rowView(dialog, 50).findViewById<TextView>(R.id.tv_option_label)
        assertEquals("More… (5 more)", moreLabel?.text?.toString())
        rowView(dialog, 50).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(55, rv.adapter?.itemCount)
    }

    @Test
    fun pickModeSendsChosenPictureAndDismisses() {
        // Joe, Dec 12 2026: send-photo must show pictures, not just
        // names — pick mode reuses these thumbnail rows and Center
        // hands the chosen entry to the sender.
        var picked: ImageEntry? = null
        var opened = false
        val dialog =
            ImageBrowserDialog(
                context,
                onOpenImage = { _, _, _ -> opened = true },
                initialEntries = entries(3),
                onPickImage = { picked = it },
            )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val title = dialog.findViewById<TextView>(R.id.tv_menu_title)
        assertEquals("📷 Send Photo", title?.text?.toString())
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 480, 800)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        rowView(dialog, 1).requestFocus()
        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Center key must be consumed by the dialog", handled)
        assertEquals("pic2.jpg", picked?.name)
        assertFalse("pick mode must not open the viewer", opened)
        assertFalse("pick mode dismisses after choosing", dialog.isShowing)
    }

    @Test
    fun emptyEntriesShowSdCardMessage() {
        val dialog = showDialog(initialEntries = emptyList())
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)!!
        assertEquals(1, rv.adapter?.itemCount)
        val label = rowView(dialog, 0).findViewById<TextView>(R.id.tv_option_label)
        assertEquals("Can't read the SD card — check it is inserted", label?.text?.toString())
    }
}
