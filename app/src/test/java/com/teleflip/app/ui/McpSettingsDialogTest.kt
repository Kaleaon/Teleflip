package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.storage.McpStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class McpSettingsDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        McpStorage.clearCache()
        val prefs = context.getSharedPreferences("teleflip_mcp_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        McpStorage.clearCache()
    }

    @Test
    fun testDialogPrefillsStoredConfig() {
        McpStorage.saveConfig(context, McpConfig("https://example.com", "tok", true))
        val dialog = McpSettingsDialog(context)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_server).editText
        val etToken = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_token).editText
        assertEquals("https://example.com", etServer.text.toString())
        assertEquals("tok", etToken.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testInvalidUrlRejectedOnSave() {
        val dialog = McpSettingsDialog(context)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_server).editText
        etServer.setText("not a url at all")
        dialog.findViewById<Button>(R.id.btn_mcp_save).performClick()

        val error = dialog.findViewById<TextView>(R.id.tv_mcp_error)
        assertEquals(View.VISIBLE, error.visibility)
        assertFalse(McpStorage.getConfig(context).enabled)
        dialog.dismiss()
    }

    @Test
    fun testValidUrlSavedAndEnabled() {
        var changed = false
        val dialog = McpSettingsDialog(context, onChanged = { changed = true })
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_server).editText
        val etToken = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_token).editText
        etServer.setText("example.com")
        etToken.setText("tok")
        dialog.findViewById<Button>(R.id.btn_mcp_save).performClick()

        val config = McpStorage.getConfig(context)
        assertEquals("https://example.com", config.serverUrl)
        assertEquals("tok", config.bearerToken)
        assertTrue(config.enabled)
        assertTrue(changed)
        dialog.dismiss()
    }

    @Test
    fun testDisableKeepsUrlAndToken() {
        McpStorage.saveConfig(context, McpConfig("https://example.com", "tok", true))
        val dialog = McpSettingsDialog(context)
        dialog.show()

        dialog.findViewById<Button>(R.id.btn_mcp_disable).performClick()

        val config = McpStorage.getConfig(context)
        assertFalse(config.enabled)
        assertEquals("https://example.com", config.serverUrl)
        assertEquals("tok", config.bearerToken)
        dialog.dismiss()
    }

    @Test
    fun testInputKeysConsumedWhenEditTextFocused() {
        val dialog = McpSettingsDialog(context)
        dialog.show()

        val livServer = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_server)
        val livToken = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_token)
        val btnSave = dialog.findViewById<Button>(R.id.btn_mcp_save)
        val etServer = livServer.editText
        etServer.requestFocus()

        assertEquals(View.VISIBLE, livServer.modeView.visibility)
        assertEquals("[#] Abc", livServer.modeView.text.toString())
        assertEquals(View.GONE, livToken.modeView.visibility)

        assertTrue(
            "KEYCODE_2 ACTION_DOWN should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
        )
        assertTrue(
            "KEYCODE_2 ACTION_UP should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)),
        )
        assertEquals("A", etServer.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", livServer.modeView.text.toString())
        assertEquals(View.GONE, livToken.modeView.visibility)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)))
        assertEquals("", etServer.text.toString())

        // Moving to token switches visible badge; moving to button hides all badges
        livToken.editText.requestFocus()
        assertEquals(View.GONE, livServer.modeView.visibility)
        assertEquals(View.VISIBLE, livToken.modeView.visibility)
        assertEquals("[#] Abc", livToken.modeView.text.toString())

        btnSave.requestFocus()
        assertEquals(View.GONE, livToken.modeView.visibility)
        dialog.dismiss()
    }

    @Test
    fun testFocusFinderTraversesServerTokenAndButtonsBidirectionally() {
        val dialog = McpSettingsDialog(context)
        dialog.show()

        val root = dialog.window!!.decorView as android.view.ViewGroup
        val finder = android.view.FocusFinder.getInstance()
        val livServer = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_server)
        val livToken = dialog.findViewById<LabeledInputView>(R.id.liv_mcp_token)
        val btnTtsSource = dialog.findViewById<Button>(R.id.btn_mcp_tts_source)
        val btnSave = dialog.findViewById<Button>(R.id.btn_mcp_save)
        val btnDisable = dialog.findViewById<Button>(R.id.btn_mcp_disable)
        val btnClose = dialog.findViewById<Button>(R.id.btn_mcp_close)

        // Only the focused field shows its per-field modeView badge
        assertEquals(View.GONE, livToken.modeView.visibility)
        livServer.requestFocus()
        assertEquals(View.VISIBLE, livServer.modeView.visibility)
        assertEquals(View.GONE, livToken.modeView.visibility)

        fun stepFocus(
            from: View,
            direction: Int,
        ): View? {
            val next = finder.findNextFocus(root, from, direction)
            next?.requestFocus(direction)
            return root.findFocus()
        }

        // Forward (DPAD_DOWN)
        livServer.requestFocus()
        assertEquals(livToken.editText, stepFocus(livServer.editText, View.FOCUS_DOWN))
        assertEquals(btnTtsSource, stepFocus(livToken.editText, View.FOCUS_DOWN))
        assertEquals(btnSave, stepFocus(btnTtsSource, View.FOCUS_DOWN))
        assertEquals(btnDisable, stepFocus(btnSave, View.FOCUS_DOWN))
        assertEquals(btnClose, stepFocus(btnDisable, View.FOCUS_DOWN))

        // Backward (DPAD_UP) — must reach token and server without looping only in buttons
        assertEquals(btnDisable, stepFocus(btnClose, View.FOCUS_UP))
        assertEquals(btnSave, stepFocus(btnDisable, View.FOCUS_UP))
        assertEquals(btnTtsSource, stepFocus(btnSave, View.FOCUS_UP))
        assertEquals(livToken.editText, stepFocus(btnTtsSource, View.FOCUS_UP))
        assertEquals(livServer.editText, stepFocus(livToken.editText, View.FOCUS_UP))
        assertEquals(btnClose, stepFocus(livServer.editText, View.FOCUS_UP))

        dialog.dismiss()
    }

    @Test
    fun testSpeechTestButtonShownInFocusChainAndInvokesCallback() {
        var speechTestOpened = false
        val dialog = McpSettingsDialog(context, onOpenSpeechTest = { speechTestOpened = true })
        dialog.show()

        val root = dialog.window!!.decorView as android.view.ViewGroup
        val finder = android.view.FocusFinder.getInstance()
        val btnDisable = dialog.findViewById<Button>(R.id.btn_mcp_disable)
        val btnSpeechTest = dialog.findViewById<Button>(R.id.btn_mcp_speech_test)
        val btnClose = dialog.findViewById<Button>(R.id.btn_mcp_close)

        assertEquals(View.VISIBLE, btnSpeechTest.visibility)

        fun stepFocus(
            from: View,
            direction: Int,
        ): View? {
            val next = finder.findNextFocus(root, from, direction)
            next?.requestFocus(direction)
            return root.findFocus()
        }

        btnDisable.requestFocus()
        assertEquals(btnSpeechTest, stepFocus(btnDisable, View.FOCUS_DOWN))
        assertEquals(btnClose, stepFocus(btnSpeechTest, View.FOCUS_DOWN))
        assertEquals(btnSpeechTest, stepFocus(btnClose, View.FOCUS_UP))
        assertEquals(btnDisable, stepFocus(btnSpeechTest, View.FOCUS_UP))

        btnSpeechTest.performClick()
        assertTrue("Clicking MCP Speech Test must invoke callback", speechTestOpened)
        assertFalse("McpSettingsDialog should dismiss when launching speech test", dialog.isShowing)
    }
}
