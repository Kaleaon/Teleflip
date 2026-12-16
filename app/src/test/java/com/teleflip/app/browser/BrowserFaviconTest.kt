// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.TypedValue
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserFaviconTest {
    @Test
    fun `host is normalised for comparison`() {
        assertEquals("example.com", BrowserFavicon.hostOf("https://www.Example.com:8443/page?x=1"))
        assertEquals("example.com", BrowserFavicon.hostOf("https://user@example.com/"))
        assertEquals("sub.example.co.uk", BrowserFavicon.hostOf("http://sub.example.co.uk"))
    }

    @Test
    fun `hostless urls have no host`() {
        assertNull(BrowserFavicon.hostOf(null))
        assertNull(BrowserFavicon.hostOf(""))
        assertNull(BrowserFavicon.hostOf("about:blank"))
        assertNull(BrowserFavicon.hostOf("data:text/html,hi"))
    }

    @Test
    fun `only sane icon sizes show`() {
        assertTrue(BrowserFavicon.shouldShow(16, 16))
        assertTrue(BrowserFavicon.shouldShow(BrowserFavicon.MAX_ICON_PX, 1))
        assertFalse(BrowserFavicon.shouldShow(0, 16))
        assertFalse(BrowserFavicon.shouldShow(16, -1))
        assertFalse(BrowserFavicon.shouldShow(BrowserFavicon.MAX_ICON_PX + 1, 16))
    }

    @Test
    fun `icon fits the title box keeping aspect`() {
        assertEquals(BrowserFavicon.Size(24, 24), BrowserFavicon.displaySize(16, 16, 24))
        assertEquals(BrowserFavicon.Size(24, 12), BrowserFavicon.displaySize(64, 32, 24))
        assertEquals(BrowserFavicon.Size(12, 24), BrowserFavicon.displaySize(32, 64, 24))
        assertNull(BrowserFavicon.displaySize(0, 16, 24))
        assertNull(BrowserFavicon.displaySize(16, 16, 0))
    }

    @Test
    fun `gap scales with the box and stays bounded`() {
        assertEquals(6, BrowserFavicon.gapPx(24))
        assertEquals(2, BrowserFavicon.gapPx(4))
        assertEquals(16, BrowserFavicon.gapPx(200))
    }

    @Test
    fun `same host keeps the icon, a new host clears it`() {
        assertFalse(BrowserFavicon.shouldClear(true, "example.com", "https://www.example.com/other"))
        assertTrue(BrowserFavicon.shouldClear(true, "example.com", "https://other.example/"))
        assertTrue(BrowserFavicon.shouldClear(true, "example.com", "about:blank"))
        assertFalse(BrowserFavicon.shouldClear(false, null, "https://other.example/"))
    }

    @Test
    fun `clear detaches drawable and recycles owned scaled bitmap without recycling source`() {
        val titleView =
            TextView(ApplicationProvider.getApplicationContext()).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
            }
        val controller = BrowserFaviconController(titleView)
        val source = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        controller.onReceivedIcon("https://example.com/", source)
        val shownDrawable = titleView.compoundDrawablesRelative[0] as? BitmapDrawable
        assertNotNull(shownDrawable)
        val scaledBitmap = shownDrawable!!.bitmap
        assertNotSame(source, scaledBitmap)
        assertFalse(scaledBitmap.isRecycled)

        controller.clear()
        controller.clear()

        assertNull(titleView.compoundDrawablesRelative[0])
        assertTrue(scaledBitmap.isRecycled)
        assertFalse(source.isRecycled)
    }

    @Test
    fun `replacing scaled icon recycles previous owned bitmap`() {
        val titleView =
            TextView(ApplicationProvider.getApplicationContext()).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
            }
        val controller = BrowserFaviconController(titleView)
        val firstSource = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val secondSource = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)

        controller.onReceivedIcon("https://one.example/", firstSource)
        val firstScaled = (titleView.compoundDrawablesRelative[0] as BitmapDrawable).bitmap

        controller.onReceivedIcon("https://two.example/", secondSource)
        val secondScaled = (titleView.compoundDrawablesRelative[0] as BitmapDrawable).bitmap

        assertTrue(firstScaled.isRecycled)
        assertFalse(firstSource.isRecycled)
        assertFalse(secondScaled.isRecycled)
        assertFalse(secondSource.isRecycled)
    }

    @Test
    fun `clear never recycles unscaled platform source bitmap`() {
        val titleView =
            TextView(ApplicationProvider.getApplicationContext()).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
            }
        val controller = BrowserFaviconController(titleView)
        val exactSource = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)

        controller.onReceivedIcon("https://example.com/", exactSource)
        val shownDrawable = titleView.compoundDrawablesRelative[0] as BitmapDrawable
        assertSame(exactSource, shownDrawable.bitmap)

        controller.clear()

        assertNull(titleView.compoundDrawablesRelative[0])
        assertFalse(exactSource.isRecycled)
    }
}
