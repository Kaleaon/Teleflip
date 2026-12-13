package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.report.AdbReporter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DiagnosticsDialogTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        AdbReporter.resetForTest()
    }

    @After
    fun tearDown() {
        AdbReporter.resetForTest()
    }

    @Test
    fun diagnosticsDialog_loadsLogsAsynchronouslyOnIoDispatcher() {
        val ioDispatcher = StandardTestDispatcher()
        var loadCalled = false
        var requestedMaxLines = -1

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = ioDispatcher,
                loadLogs = { maxLines ->
                    loadCalled = true
                    requestedMaxLines = maxLines
                    listOf("line 1", "line 2", "line 3")
                },
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)
        assertFalse("Log fetching should be offloaded to the IO dispatcher, not run synchronously", loadCalled)
        assertEquals("Loading logs...", tvLogs!!.text.toString())

        ioDispatcher.scheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Expected log loader to execute on IO dispatcher", loadCalled)
        assertEquals(30, requestedMaxLines)
        assertEquals("line 1\nline 2\nline 3", tvLogs.text.toString())
        dialog.dismiss()
    }

    @Test
    fun diagnosticsDialog_cancelsLogLoadOnDismiss() {
        val ioDispatcher = StandardTestDispatcher()
        var loadCalled = false

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = ioDispatcher,
                loadLogs = {
                    loadCalled = true
                    listOf("should not be rendered")
                },
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)

        dialog.dismiss()
        ioDispatcher.scheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Dismissing before IO starts should cancel log loading", loadCalled)
        assertEquals("Loading logs...", tvLogs!!.text.toString())
    }

    @Test
    fun diagnosticsDialog_rendersAdbReporterTailLogs() {
        val logFile = tempFolder.newFile("diag_test.log")
        AdbReporter.setLogFile(logFile)
        AdbReporter.reportInfo("DiagTest", "First diagnostic entry")
        AdbReporter.reportWarning("DiagTest", "Second diagnostic entry")

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)
        val rendered = tvLogs!!.text.toString()
        assertTrue("Expected first entry in tvLogs, got: $rendered", rendered.contains("First diagnostic entry"))
        assertTrue("Expected second entry in tvLogs, got: $rendered", rendered.contains("Second diagnostic entry"))
        dialog.dismiss()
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
        val dialog = DiagnosticsDialog(context, ioDispatcher = UnconfinedTestDispatcher())
        dialog.show()
        ShadowLooper.idleMainLooper()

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

        val dialog = DiagnosticsDialog(context, ioDispatcher = UnconfinedTestDispatcher())
        dialog.show()
        ShadowLooper.idleMainLooper()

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
        val dialog = DiagnosticsDialog(context, ioDispatcher = UnconfinedTestDispatcher())
        dialog.show()
        ShadowLooper.idleMainLooper()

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
