// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class BrowserFileChooserTest {
    @Test
    fun `no accept restriction picks any file`() {
        val spec = BrowserFileChooser.pickerSpec(emptyList(), allowMultiple = false)
        assertEquals("*/*", spec.intentType)
        assertEquals(emptyList<String>(), spec.mimeTypes)
    }

    @Test
    fun `star accept is no restriction`() {
        val spec = BrowserFileChooser.pickerSpec(listOf("*/*"), allowMultiple = false)
        assertEquals("*/*", spec.intentType)
        assertEquals(emptyList<String>(), spec.mimeTypes)
    }

    @Test
    fun `single mime type is the picker type`() {
        val spec = BrowserFileChooser.pickerSpec(listOf("application/pdf"), allowMultiple = false)
        assertEquals("application/pdf", spec.intentType)
        assertEquals(listOf("application/pdf"), spec.mimeTypes)
    }

    @Test
    fun `extensions become mime types`() {
        val spec = BrowserFileChooser.pickerSpec(listOf(".jpg", ".PNG"), allowMultiple = false)
        assertEquals("image/*", spec.intentType)
        assertEquals(listOf("image/jpeg", "image/png"), spec.mimeTypes)
    }

    @Test
    fun `comma joined accept entries split and dedupe`() {
        val spec = BrowserFileChooser.pickerSpec(listOf("image/png, .jpg, image/png"), allowMultiple = true)
        assertEquals(listOf("image/png", "image/jpeg"), spec.mimeTypes)
        assertEquals(true, spec.allowMultiple)
    }

    @Test
    fun `mixed families fall back to any type with the list kept`() {
        val spec = BrowserFileChooser.pickerSpec(listOf("image/*", "application/pdf"), allowMultiple = false)
        assertEquals("*/*", spec.intentType)
        assertEquals(listOf("image/*", "application/pdf"), spec.mimeTypes)
    }

    @Test
    fun `unusable accept entries are dropped`() {
        val spec = BrowserFileChooser.pickerSpec(listOf("", "not a type", ".unknown"), allowMultiple = false)
        assertEquals("*/*", spec.intentType)
        assertEquals(emptyList<String>(), spec.mimeTypes)
    }

    @Test
    fun `single choice delivers only the first picked file`() {
        assertEquals(listOf("a"), BrowserFileChooser.resultFiles(listOf("a", "b"), allowMultiple = false))
    }

    @Test
    fun `multiple choice delivers every distinct picked file`() {
        assertEquals(listOf("a", "b"), BrowserFileChooser.resultFiles(listOf("a", "b", "a", ""), allowMultiple = true))
    }

    @Test
    fun `nothing picked stays empty so the upload cancels`() {
        assertEquals(emptyList<String>(), BrowserFileChooser.resultFiles(emptyList(), allowMultiple = true))
    }

    @Test
    fun `only an actual pick delivers`() {
        assertTrue(BrowserFileChooser.delivers(BrowserFileChooser.Choice.DELIVER))
        assertFalse(BrowserFileChooser.delivers(BrowserFileChooser.Choice.CANCEL))
    }

    @Test
    fun `picker opens only while browser is there`() {
        assertTrue(BrowserFileChooser.shouldAsk(activityGone = false))
        assertFalse(BrowserFileChooser.shouldAsk(activityGone = true))
    }

    @Test
    fun `pick delivers while browser is there`() {
        assertTrue(
            BrowserFileChooser.shouldDeliver(
                activityGone = false,
                BrowserFileChooser.Choice.DELIVER,
            ),
        )
    }

    @Test
    fun `cancel never delivers`() {
        assertFalse(
            BrowserFileChooser.shouldDeliver(
                activityGone = false,
                BrowserFileChooser.Choice.CANCEL,
            ),
        )
        assertFalse(
            BrowserFileChooser.shouldDeliver(
                activityGone = true,
                BrowserFileChooser.Choice.CANCEL,
            ),
        )
    }

    @Test
    fun `late pick after leaving delivers nothing`() {
        assertFalse(
            BrowserFileChooser.shouldDeliver(
                activityGone = true,
                BrowserFileChooser.Choice.DELIVER,
            ),
        )
    }

    @Test
    fun `destroy cancels pending ValueCallback silently once and clears state`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val announcements = mutableListOf<String>()
        val launched = mutableListOf<Intent>()
        val controller = BrowserFileChooserController(activity, announcements::add, launched::add)
        val received = mutableListOf<Array<Uri>?>()
        val callback = ValueCallback<Array<Uri>> { value -> received.add(value) }
        val params = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(params.acceptTypes).thenReturn(arrayOf("image/png"))
        `when`(params.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)

        assertTrue(controller.onShowFileChooser(callback, params))
        assertEquals(1, launched.size)

        controller.destroy()
        controller.destroy()

        assertEquals(1, received.size)
        assertNull(received.single())
        assertTrue(announcements.isEmpty())
        val lateIntent = Intent().setData(Uri.parse("content://com.example/late.png"))
        assertFalse(controller.onActivityResult(Activity.RESULT_OK, lateIntent))
        assertFalse(controller.onActivityResult(Activity.RESULT_CANCELED, null))
        assertEquals(1, received.size)
        assertTrue(announcements.isEmpty())
    }

    @Test
    fun `successful single and multiple URI delivery invokes callback and announces`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val announcements = mutableListOf<String>()
        val launched = mutableListOf<Intent>()
        val controller = BrowserFileChooserController(activity, announcements::add, launched::add)

        val singleReceived = mutableListOf<Array<Uri>?>()
        val singleParams = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(singleParams.acceptTypes).thenReturn(arrayOf("image/png"))
        `when`(singleParams.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)

        assertTrue(controller.onShowFileChooser({ singleReceived.add(it) }, singleParams))
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, launched.last().action)
        assertEquals("image/png", launched.last().type)
        assertFalse(launched.last().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))

        val singleUri = Uri.parse("content://com.example/one.png")
        assertTrue(controller.onActivityResult(Activity.RESULT_OK, Intent().setData(singleUri)))
        assertEquals(1, singleReceived.size)
        assertArrayEquals(arrayOf(singleUri), singleReceived.single())
        assertEquals(listOf(activity.getString(R.string.browser_file_chooser_chosen)), announcements)

        announcements.clear()
        val multiReceived = mutableListOf<Array<Uri>?>()
        val multiParams = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(multiParams.acceptTypes).thenReturn(arrayOf("image/png", "application/pdf"))
        `when`(multiParams.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)

        assertTrue(controller.onShowFileChooser({ multiReceived.add(it) }, multiParams))
        assertTrue(launched.last().getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))

        val uriA = Uri.parse("content://com.example/a.png")
        val uriB = Uri.parse("content://com.example/b.pdf")
        val clipData =
            ClipData.newRawUri("files", uriA).apply {
                addItem(ClipData.Item(uriB))
            }
        assertTrue(controller.onActivityResult(Activity.RESULT_OK, Intent().apply { this.clipData = clipData }))
        assertEquals(1, multiReceived.size)
        assertArrayEquals(arrayOf(uriA, uriB), multiReceived.single())
        assertEquals(listOf(activity.getString(R.string.browser_file_chooser_chosen)), announcements)
    }

    @Test
    fun `canceled result delivers null without announcing`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val announcements = mutableListOf<String>()
        val controller = BrowserFileChooserController(activity, announcements::add) {}
        val received = mutableListOf<Array<Uri>?>()
        val params = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(params.acceptTypes).thenReturn(emptyArray())
        `when`(params.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)

        assertTrue(controller.onShowFileChooser({ received.add(it) }, params))
        assertTrue(controller.onActivityResult(Activity.RESULT_CANCELED, null))

        assertEquals(1, received.size)
        assertNull(received.single())
        assertTrue(announcements.isEmpty())
    }

    @Test
    fun `ActivityNotFoundException cancels callback and shows error status`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val announcements = mutableListOf<String>()
        val controller =
            BrowserFileChooserController(activity, announcements::add) {
                throw ActivityNotFoundException("No picker")
            }
        val received = mutableListOf<Array<Uri>?>()
        val params = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(params.acceptTypes).thenReturn(emptyArray())
        `when`(params.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)

        assertTrue(controller.onShowFileChooser({ received.add(it) }, params))
        ShadowLooper.idleMainLooper()

        assertEquals(1, received.size)
        assertNull(received.single())
        assertTrue(announcements.isEmpty())
        val statusText =
            activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()
                ?: ShadowToast.getTextOfLatestToast()
        assertEquals(
            activity.getString(R.string.browser_file_chooser_unavailable),
            statusText,
        )
        assertFalse(controller.onActivityResult(Activity.RESULT_CANCELED, null))
    }

    @Test
    fun `late result while activity is finishing delivers null without announcing`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val announcements = mutableListOf<String>()
        val controller = BrowserFileChooserController(activity, announcements::add) {}
        val received = mutableListOf<Array<Uri>?>()
        val params = mock(WebChromeClient.FileChooserParams::class.java)
        `when`(params.acceptTypes).thenReturn(emptyArray())
        `when`(params.mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)

        assertTrue(controller.onShowFileChooser({ received.add(it) }, params))
        activity.finish()

        val uri = Uri.parse("content://com.example/late.png")
        assertTrue(controller.onActivityResult(Activity.RESULT_OK, Intent().setData(uri)))
        assertEquals(1, received.size)
        assertNull(received.single())
        assertTrue(announcements.isEmpty())
    }
}
