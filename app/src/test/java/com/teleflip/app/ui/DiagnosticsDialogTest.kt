package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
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
    fun windowLayout_usesMatchParentAndWeightedScrollFitsSmallViewports() {
        val dialog = DiagnosticsDialog(context, ioDispatcher = UnconfinedTestDispatcher())
        dialog.show()
        ShadowLooper.idleMainLooper()

        val attrs = dialog.window?.attributes
        assertNotNull(attrs)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs!!.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs.height)

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_diag)
        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        assertNotNull(scrollView)
        assertNotNull(btnClose)
        assertNotNull(softkeyBar)

        val scrollParams = scrollView.layoutParams as LinearLayout.LayoutParams
        assertEquals(0, scrollParams.height)
        assertEquals(1f, scrollParams.weight)

        val root = softkeyBar.parent as ViewGroup
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, root.layoutParams.height)

        // Verify both 240x320dp portrait and 320x240dp landscape leave positive height for scroll_diag_logs
        // and keep btn_close_diag and softkey_bar within the viewport bounds.
        val density = context.resources.displayMetrics.density
        for ((widthDp, heightDp) in listOf(240 to 320, 320 to 240)) {
            val width = (widthDp * density).toInt()
            val height = (heightDp * density).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)

            val contentContainer = scrollView.parent as ViewGroup
            val childHeights =
                (0 until contentContainer.childCount).joinToString { idx ->
                    val child = contentContainer.getChildAt(idx)
                    "${child.javaClass.simpleName}=${child.height}"
                }
            assertTrue(
                "Expected positive scroll_diag_logs height at ${widthDp}x${heightDp}dp (density=$density), " +
                    "got ${scrollView.height}; content=${contentContainer.height} [$childHeights], softkeys=${softkeyBar.height}",
                scrollView.height > 0,
            )
            assertTrue(
                "Expected btn_close_diag to have positive height at ${widthDp}x${heightDp}dp",
                btnClose.height > 0,
            )
            assertEquals(
                "Expected softkey_bar to span full width at ${widthDp}x${heightDp}dp",
                width,
                softkeyBar.width,
            )
            assertTrue(
                "Expected softkey_bar bottom (${softkeyBar.bottom}) within viewport height $height",
                softkeyBar.bottom <= height,
            )
            assertTrue(
                "Expected softkey_bar to have positive height at ${widthDp}x${heightDp}dp",
                softkeyBar.height > 0,
            )
        }

        dialog.dismiss()
    }

    @Test
    fun centerSoftkey_showsCloseOnlyWhenCloseButtonFocusedAndDismissesOnCenterKey() {
        val dialog = DiagnosticsDialog(context, ioDispatcher = UnconfinedTestDispatcher())
        dialog.show()
        ShadowLooper.idleMainLooper()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_diag_logs)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_diag)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertTrue(scrollView.isFocused)
        assertEquals("", tvCenter.text.toString())
        assertEquals("Close", tvRight.text.toString())

        // Pressing Center while ScrollView is focused should not dismiss.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Dialog should remain open when Center is pressed while ScrollView is focused", dialog.isShowing)

        // Moving focus to Close button updates Center softkey to "Close".
        btnClose.requestFocus()
        assertTrue(btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())

        // Returning focus to ScrollView clears the Center softkey.
        scrollView.requestFocus()
        assertTrue(scrollView.isFocused)
        assertEquals("", tvCenter.text.toString())

        // Focusing Close button again and pressing Center dismisses the dialog.
        btnClose.requestFocus()
        assertEquals("Close", tvCenter.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse("Expected Center softkey to dismiss dialog when Close button is focused", dialog.isShowing)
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

        val downHandled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(downHandled)
        assertTrue("Expected focus to transfer to Close button for short logs", btnClose.isFocused)

        // When logs do not overflow scroll_diag_logs, BaseDialog.handleDpadScrollUp delegates to
        // super.dispatchKeyEvent so android:nextFocusUp returns focus from btn_close_diag to scroll_diag_logs.
        val upHandled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(upHandled)
        assertEquals(R.id.scroll_diag_logs, btnClose.nextFocusUpId)
        assertEquals(scrollView, btnClose.focusSearch(View.FOCUS_UP))

        dialog.dismiss()
    }

    @Test
    fun longLogs_dpadDownScrollsThenTransfersFocusAtBottomAndUpReturnsToScrollView() {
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
        val firstDown = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        val secondDown = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()

        assertTrue(firstDown)
        assertTrue(secondDown)
        assertTrue("Expected ScrollView to scroll down on D-Pad DOWN", scrollView.scrollY > 0)
        assertTrue("Expected focus to remain on ScrollView while scrolling", scrollView.isFocused)

        // Scroll to the bottom, then press D-Pad DOWN to move focus to btnClose.
        val maxScroll = tvLogs.height - (scrollView.height - scrollView.paddingTop - scrollView.paddingBottom)
        scrollView.scrollTo(0, maxScroll)
        val atBottomDown = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))

        assertTrue(atBottomDown)
        assertTrue("Expected focus to move to Close button at bottom", btnClose.isFocused)

        // Pressing D-Pad UP from btnClose returns focus to ScrollView via BaseDialog.registerDpadScroll.
        val backUp = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(backUp)
        assertTrue("Expected D-Pad UP from Close button to return focus to ScrollView", scrollView.isFocused)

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
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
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
