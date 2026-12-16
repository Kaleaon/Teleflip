package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class McpImageDescriptionDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun testDescriptionIsShown() {
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house under a yellow sun", { _, _, _ -> }, {})
        dialog.show()

        val tvDescription = dialog.findViewById<TextView>(R.id.tv_mcp_image_description)
        assertEquals("a red house under a yellow sun", tvDescription.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testReadAloudFiresOnSoftLeftAndLabelToggles() {
        var readText: String? = null
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house", { text, _, _ -> readText = text }, {})
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals("a red house", readText)
        assertEquals("Stop", lsk.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testDismissStopsReading() {
        var stopped = false
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house", { _, _, _ -> }, { stopped = true })
        dialog.show()

        dialog.dismiss()
        assertTrue(stopped)
    }

    @Test
    fun testOverflowingDescriptionFocusesScrollViewScrollsWithDpadAndKeepsSoftkeys() {
        var readText: String? = null
        val longDescription = (1..25).joinToString("\n") { "Image detail line $it for scrolling." }
        val dialog =
            McpImageDescriptionDialog(appContext(), longDescription, { text, _, _ -> readText = text }, {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_mcp_image_description)
        assertNotNull(scrollView)
        assertTrue(scrollView.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertNotNull(scrollView.background)

        scrollView.layout(0, 0, 240, 180)
        scrollView.getChildAt(0).layout(0, 0, 240, 600)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected image description ScrollView to scroll down", scrollView.scrollY > 0)

        scrollView.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected image description ScrollView to scroll up", scrollView.scrollY < 220)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(longDescription, readText)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.isShowing)
    }
}
