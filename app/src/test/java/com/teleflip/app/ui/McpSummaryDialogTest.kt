package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.SummaryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class McpSummaryDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun testSummaryIsShownAndScrollsWithDpadAndPreservesSoftkeys() {
        var readText: String? = null
        var stopped = false
        val longSummary = (1..25).joinToString("\n") { "Summary line $it with extra detail for scrolling." }
        val dialog =
            McpSummaryDialog(
                appContext(),
                SummaryResult(longSummary, false, null),
                { text, _, _ -> readText = text },
                { stopped = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_mcp_summary)
        val tvSummary = dialog.findViewById<TextView>(R.id.tv_mcp_summary)
        assertNotNull(scrollView)
        assertEquals(longSummary, tvSummary.text.toString())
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
        assertTrue("Expected summary ScrollView to scroll down", scrollView.scrollY > 0)
        assertTrue(scrollView.isFocused)

        scrollView.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected summary ScrollView to scroll up", scrollView.scrollY < 220)

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(longSummary, readText)
        assertEquals("Stop", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.isShowing)
        assertTrue(stopped)
    }
}
