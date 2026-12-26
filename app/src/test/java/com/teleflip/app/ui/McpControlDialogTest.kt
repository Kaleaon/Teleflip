package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.mcp.control.McpControl
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class McpControlDialogTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        McpControl.resetForTesting()
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        McpControl.initialBackoffMs = 5_000L
        McpControl.socketConnector = { _, _, _ -> throw IOException("offline test") }
    }

    @After
    fun tearDown() {
        McpControl.resetForTesting()
        TelegramManager.resetInstanceForTesting()
    }

    private fun showDialog(activity: MainActivity): McpControlDialog {
        val dialog = McpControlDialog(activity)
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return dialog
    }

    private fun pressKey(
        dialog: McpControlDialog,
        keyCode: Int,
    ) {
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun dpadCenterActivatesFocusedToggleCopyClearAndCloseButtons() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.clearPrimaryClip()

        val dialog = showDialog(activity)

        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnClear = dialog.findViewById<Button>(R.id.btn_mcp_control_clear)
        val btnClose = dialog.findViewById<Button>(R.id.btn_mcp_control_close)

        // 1. DPAD_CENTER on btnToggle turns MCP controls ON without copying.
        assertTrue(btnToggle.hasFocus())
        assertFalse(McpControl.enabled)
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("DPAD_CENTER on toggle should enable MCP controls", McpControl.enabled)
        assertNull("DPAD_CENTER on toggle must not copy the connection block", clipboard.primaryClip)

        // 2. DPAD_CENTER on btnCopy copies the connection block.
        assertTrue(btnCopy.isEnabled)
        assertTrue(btnCopy.requestFocus())
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull("DPAD_CENTER on copy should populate clipboard", copied)
        assertEquals(McpControl.connectionBlock(), copied)
        assertTrue(
            "Event log should record copy event",
            McpControl.events(activity).any { it.contains("connection block copied") },
        )

        // 3. DPAD_CENTER on btnClear clears the event log without copying.
        clipboard.clearPrimaryClip()
        assertTrue(btnClear.requestFocus())
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(
            "DPAD_CENTER on clear should clear previous event log entries",
            McpControl.events(activity).any { it.contains("connection block copied") },
        )
        assertNull("DPAD_CENTER on clear must not copy the connection block", clipboard.primaryClip)

        // 4. DPAD_CENTER on btnClose dismisses the dialog without copying.
        assertTrue(btnClose.requestFocus())
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse("DPAD_CENTER on close should dismiss dialog", dialog.isShowing)
        assertNull("DPAD_CENTER on close must not copy the connection block", clipboard.primaryClip)
    }

    @Test
    fun centerSoftkeyLabelUpdatesOnFocusChangesAndToggleState() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val dialog = showDialog(activity)

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnAutoRefresh = dialog.findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val btnClear = dialog.findViewById<Button>(R.id.btn_mcp_control_clear)
        val btnClose = dialog.findViewById<Button>(R.id.btn_mcp_control_close)

        assertTrue(btnToggle.hasFocus())
        assertEquals("Turn On", tvCenter.text.toString())

        // Flipping McpControl.enabled while btnToggle stays focused updates the center label.
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(McpControl.enabled)
        assertTrue(btnToggle.hasFocus())
        assertEquals("Turn Off", tvCenter.text.toString())

        assertTrue(btnCopy.requestFocus())
        assertEquals("Copy", tvCenter.text.toString())

        assertTrue(btnAutoRefresh.requestFocus())
        assertEquals("Pause", tvCenter.text.toString())
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("Resume", tvCenter.text.toString())
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("Pause", tvCenter.text.toString())

        assertTrue(btnClear.requestFocus())
        assertEquals("Clear", tvCenter.text.toString())

        assertTrue(btnClose.requestFocus())
        assertEquals("Close", tvCenter.text.toString())

        assertTrue(btnToggle.requestFocus())
        assertEquals("Turn Off", tvCenter.text.toString())

        // Turning off while btnToggle is focused flips center label back to Turn On.
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(McpControl.enabled)
        assertEquals("Turn On", tvCenter.text.toString())

        dialog.dismiss()
    }

    @Test
    fun disablingViaLeftSoftkeyWhileCopyFocusedMovesFocusToToggle() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        McpControl.enable(activity)

        val dialog = showDialog(activity)

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)

        assertTrue(btnCopy.requestFocus())
        assertTrue(btnCopy.hasFocus())
        assertEquals("Copy", tvCenter.text.toString())

        pressKey(dialog, KeyEvent.KEYCODE_SOFT_LEFT)

        assertFalse("Left softkey should disable MCP controls", McpControl.enabled)
        assertFalse("Disabled copy button must not keep focus", btnCopy.hasFocus())
        assertFalse("Disabled copy button must not be focusable", btnCopy.isFocusable)
        assertTrue("Focus must move to toggle button when copy becomes disabled", btnToggle.hasFocus())
        assertEquals("Turn On", tvCenter.text.toString())

        dialog.dismiss()
    }

    @Test
    fun verticalFocusSkipsDisabledCopyButtonAndWrapsTopToBottom() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val dialog = showDialog(activity)

        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnAutoRefresh = dialog.findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val btnClear = dialog.findViewById<Button>(R.id.btn_mcp_control_clear)
        val btnClose = dialog.findViewById<Button>(R.id.btn_mcp_control_close)

        // When disabled, btnCopy is non-focusable and skipped between btnToggle and btnAutoRefresh.
        assertFalse(btnCopy.isEnabled)
        assertFalse(btnCopy.isFocusable)
        assertFalse(btnCopy.isFocusableInTouchMode)
        assertEquals(R.id.btn_mcp_control_auto_refresh, btnToggle.nextFocusDownId)
        assertEquals(R.id.btn_mcp_control_toggle, btnAutoRefresh.nextFocusUpId)
        assertEquals(btnAutoRefresh, btnToggle.focusSearch(View.FOCUS_DOWN))
        assertEquals(btnToggle, btnAutoRefresh.focusSearch(View.FOCUS_UP))
        assertEquals(btnClear, btnAutoRefresh.focusSearch(View.FOCUS_DOWN))
        assertEquals(btnAutoRefresh, btnClear.focusSearch(View.FOCUS_UP))

        // Top-to-bottom and bottom-to-top focus wrapping.
        assertEquals(R.id.btn_mcp_control_close, btnToggle.nextFocusUpId)
        assertEquals(R.id.btn_mcp_control_toggle, btnClose.nextFocusDownId)
        assertEquals(btnClose, btnToggle.focusSearch(View.FOCUS_UP))
        assertEquals(btnToggle, btnClose.focusSearch(View.FOCUS_DOWN))

        // When enabled, btnCopy becomes focusable and re-enters the vertical focus chain.
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(McpControl.enabled)
        assertTrue(btnCopy.isEnabled)
        assertTrue(btnCopy.isFocusable)
        assertTrue(btnCopy.isFocusableInTouchMode)
        assertEquals(R.id.btn_mcp_control_copy, btnToggle.nextFocusDownId)
        assertEquals(R.id.btn_mcp_control_copy, btnAutoRefresh.nextFocusUpId)
        assertEquals(btnCopy, btnToggle.focusSearch(View.FOCUS_DOWN))
        assertEquals(btnCopy, btnAutoRefresh.focusSearch(View.FOCUS_UP))
        assertEquals(btnAutoRefresh, btnCopy.focusSearch(View.FOCUS_DOWN))
        assertEquals(btnToggle, btnCopy.focusSearch(View.FOCUS_UP))

        // Wrap still works when enabled.
        assertEquals(btnClose, btnToggle.focusSearch(View.FOCUS_UP))
        assertEquals(btnToggle, btnClose.focusSearch(View.FOCUS_DOWN))

        dialog.dismiss()
    }
}
