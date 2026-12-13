package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.report.AdbReporter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DiagnosticsDialogTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.setTheme(R.style.Theme_TeleFlip)
        AdbReporter.resetForTest()
    }

    @After
    fun tearDown() {
        AdbReporter.resetForTest()
    }

    @Test
    fun initialFocus_restsOnScrollViewAndInnerTextDelegatesFocus() {
        val dialog = DiagnosticsDialog(context)
        dialog.show()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_diag)

        assertNotNull(scrollView)
        assertNotNull(tvLogs)
        assertNotNull(btnClose)
        assertTrue(scrollView.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertFalse(tvLogs.isFocusable)
        assertFalse(btnClose.isFocused)

        dialog.dismiss()
    }

    @Test
    fun shortLogs_dpadDownTransfersFocusDirectlyToCloseAndUpReturnsFocus() {
        val dialog = DiagnosticsDialog(context)
        dialog.show()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_diag)

        layoutScrollAndChild(scrollView, tvLogs, viewportHeight = 220, contentHeight = 60)
        assertTrue(scrollView.isFocused)

        val downHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(downHandled)
        assertTrue("Expected focus to transfer to Close button for short logs", btnClose.isFocused)

        val upHandled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(upHandled)
        assertTrue("Expected D-Pad UP to return focus to ScrollView", scrollView.isFocused)

        dialog.dismiss()
    }

    @Test
    fun longLogs_dpadDownScrollsThenTransfersFocusAtBottom() {
        val logFile = File(context.cacheDir, "diag_scroll_test.log")
        logFile.writeText((1..30).joinToString("\n") { "Log line $it with diagnostic details" })
        AdbReporter.setLogFile(logFile)

        val dialog = DiagnosticsDialog(context)
        dialog.show()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_diag)

        layoutScrollAndChild(scrollView, tvLogs, viewportHeight = 220, contentHeight = 600)
        assertTrue(scrollView.isFocused)
        assertEquals(0, scrollView.scrollY)

        // Rapid D-Pad DOWN presses scroll down while keeping focus on the ScrollView.
        val firstDown = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        val secondDown = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()

        assertTrue(firstDown)
        assertTrue(secondDown)
        assertTrue("Expected ScrollView to scroll down on D-Pad DOWN", scrollView.scrollY > 0)
        assertTrue("Expected focus to remain on ScrollView while scrolling", scrollView.isFocused)

        // Scroll to the bottom, then press D-Pad DOWN to move focus to btnClose.
        val maxScroll = tvLogs.height - (scrollView.height - scrollView.paddingTop - scrollView.paddingBottom)
        scrollView.scrollTo(0, maxScroll)
        val atBottomDown = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))

        assertTrue(atBottomDown)
        assertTrue("Expected focus to move to Close button at bottom", btnClose.isFocused)

        dialog.dismiss()
        logFile.delete()
    }

    @Test
    fun longLogs_dpadUpScrollsUpward() {
        val dialog = DiagnosticsDialog(context)
        dialog.show()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)

        layoutScrollAndChild(scrollView, tvLogs, viewportHeight = 220, contentHeight = 600)
        scrollView.scrollTo(0, 200)
        assertEquals(200, scrollView.scrollY)

        // Two rapid presses ensure immediate scroll update even under Robolectric animation clock.
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        ShadowLooper.idleMainLooper()

        assertTrue("Expected ScrollView to scroll up on D-Pad UP", scrollView.scrollY < 200)
        assertTrue(scrollView.isFocused)

        dialog.dismiss()
    }

    @Test
    fun backAndSoftRightKeys_stillDismissDialog() {
        val dialogBack = DiagnosticsDialog(context)
        dialogBack.show()
        assertTrue(dialogBack.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(dialogBack.isShowing)

        val dialogRsk = DiagnosticsDialog(context)
        dialogRsk.show()
        assertTrue(dialogRsk.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialogRsk.isShowing)
    }

    private fun layoutScrollAndChild(
        scrollView: ScrollView,
        child: TextView,
        viewportHeight: Int,
        contentHeight: Int,
    ) {
        scrollView.layout(0, 0, 240, viewportHeight)
        child.layout(0, 0, 240, contentHeight)
    }
}
