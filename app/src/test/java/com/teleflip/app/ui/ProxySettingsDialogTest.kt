package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Suppress("LargeClass")
class ProxySettingsDialogTest {
    private lateinit var context: Application
    private lateinit var mockTelegramManager: TelegramManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        mockTelegramManager = mock(TelegramManager::class.java)
    }

    @Test
    fun testOnKeyDown_inputKeysConsumedWhenEditTextFocused() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        assertTrue(
            "KEYCODE_2 ACTION_DOWN should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
        )
        assertTrue(
            "KEYCODE_2 ACTION_UP should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)),
        )
        assertEquals("a", etServer.text.toString())
    }

    @Test
    fun testOnKeyDown_dpadRightNotConsumedAsInputKey() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))

        assertFalse("KEYCODE_DPAD_RIGHT should not be consumed when no multi-tap char is pending", handled)
    }

    @Test
    fun testInputKeysNotConsumedWhenNoEditTextFocused() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        dialog.currentFocus?.clearFocus()

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))

        assertFalse("KEYCODE_2 should not be consumed when no EditText is focused", handled)
    }

    @Test
    fun testBackNavigationCommitsPendingCharacter() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))

        assertTrue("KEYCODE_BACK should be handled by dispatchKeyEvent", handled)
        assertEquals("a", etServer.text.toString())
        assertFalse("Dialog should be dismissed after back key", dialog.isShowing)
    }

    @Test
    fun testSoftRightKeyCommitsAndDismissesDialog() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        assertTrue(dialog.isShowing)

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))

        assertTrue("Soft Right key should be handled in dispatchKeyEvent", handled)
        assertFalse("Dialog should be dismissed after Soft Right key", dialog.isShowing)
        assertEquals("a", etServer.text.toString())
    }

    @Test
    fun testFocusChangeCommitsCharacterAndUpdatesModeIndicator() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val livServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server)
        val livPort = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_port)
        val livUsername = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_username)
        val livPassword = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_password)
        val livSecret = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_secret)
        val btnSave = dialog.findViewById<Button>(R.id.btn_proxy_save_enable)
        val etServer = livServer.editText
        val etPort = livPort.editText

        // On open, button has focus so all per-field badges start hidden
        listOf(livServer, livPort, livUsername, livPassword, livSecret).forEach { liv ->
            assertEquals(View.GONE, liv.modeView.visibility)
        }

        etServer.requestFocus()
        assertEquals(View.VISIBLE, livServer.modeView.visibility)
        assertEquals("[#] abc", livServer.modeView.text.toString())
        assertEquals(View.GONE, livPort.modeView.visibility)
        assertEquals(View.GONE, livUsername.modeView.visibility)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("a", etServer.text.toString())

        // Pressing '#' updates only the focused field's badge (LOWER -> UPPER)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] ABC", livServer.modeView.text.toString())
        assertEquals(View.GONE, livUsername.modeView.visibility)

        // Move focus to etPort (locked to NUMERIC mode, hiding all mode badges)
        etPort.requestFocus()
        assertEquals("a", etServer.text.toString())
        assertEquals(View.GONE, livServer.modeView.visibility)
        assertEquals(View.GONE, livPort.modeView.visibility)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_8)))
        assertEquals("8", etPort.text.toString())

        // Focusing a text field restores its mode badge with its preserved mode; moving to a button hides it
        etServer.requestFocus()
        assertEquals(View.VISIBLE, livServer.modeView.visibility)
        assertEquals("[#] ABC", livServer.modeView.text.toString())
        btnSave.requestFocus()
        assertEquals(View.GONE, livServer.modeView.visibility)
    }

    @Test
    fun testSoftLeftKeyClearsEditText() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))

        assertTrue("Soft Left Key should be handled when EditText is focused", handled)
        assertEquals("", etServer.text.toString())
    }

    @Test
    fun testOnBackPressedCommitsCharacterAndDismisses() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        dialog.onBackPressedDispatcher.onBackPressed()

        assertEquals("a", etServer.text.toString())
        assertFalse("Dialog should be dismissed after onBackPressed", dialog.isShowing)
    }

    @Test
    fun testEmptyServerSubmission_showsInlineErrorAndFocusesServerField() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val btnSaveEnable = dialog.findViewById<Button>(R.id.btn_proxy_save_enable)
        val tvError = dialog.findViewById<TextView>(R.id.tv_proxy_error)
        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText

        btnSaveEnable.performClick()

        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Please enter a valid server address", tvError.text.toString())
        assertTrue("etServer should have focus when server is empty", etServer.hasFocus())
    }

    @Test
    fun testSoftkeyBarBoundAndVisible() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Softkey bar should be present in layout", softkeyBar)
        assertNotNull("Left softkey text should be present", tvLeft)
        assertNotNull("Center softkey text should be present", tvCenter)
        assertNotNull("Right softkey text should be present", tvRight)
        assertEquals("Softkey bar should be visible", View.VISIBLE, softkeyBar.visibility)
    }

    @Test
    fun testSoftkeysUpdatedOnEditTextFocus() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        etServer.requestFocus()

        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Save", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
    }

    @Test
    fun testSoftkeysUpdatedOnButtonFocus() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val btnSaveEnable = dialog.findViewById<Button>(R.id.btn_proxy_save_enable)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        btnSaveEnable.requestFocus()

        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
    }

    @Test
    fun testDpadDirectionalNavigationCommitsCharacter() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText

        val dpadKeys =
            listOf(
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
            )

        for (dpadKey in dpadKeys) {
            etServer.setText("")
            etServer.requestFocus()

            assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

            // Multi-tap has pending "a"
            assertEquals("a", etServer.text.toString())

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, dpadKey))

            // Character must be committed
            assertEquals("D-pad key $dpadKey should commit character", "a", etServer.text.toString())
        }
    }

    @Test
    fun testSoftkeyCenterTriggersSaveWhenEditTextFocused() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        etServer.requestFocus()

        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)

        assertTrue("Center key should be handled by SoftkeyManager", handled)
    }

    @Test
    fun testSoftkeyCenterTriggersButtonClickWhenButtonFocused() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val btnClose = dialog.findViewById<Button>(R.id.btn_proxy_close)
        btnClose.requestFocus()

        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)

        assertTrue("Center key should be handled by SoftkeyManager", handled)
        assertFalse("Dialog should be dismissed after clicking Close button", dialog.isShowing)
    }

    @Test
    fun testFocusTraversalChainsSocks5AndMtproto() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        val etPort = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_port).editText
        val etUsername = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_username).editText
        val etPassword = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_password).editText
        val etSecret = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_secret).editText
        val btnSaveEnable = dialog.findViewById<Button>(R.id.btn_proxy_save_enable)
        val btnMtproto = dialog.findViewById<Button>(R.id.btn_proxy_type_mtproto)
        val btnSocks5 = dialog.findViewById<Button>(R.id.btn_proxy_type_socks5)

        // SOCKS5 default
        assertEquals(R.id.liv_proxy_port, etServer.nextFocusDownId)
        assertEquals(R.id.liv_proxy_username, etPort.nextFocusDownId)
        assertEquals(R.id.liv_proxy_password, etUsername.nextFocusDownId)
        assertEquals(R.id.btn_proxy_save_enable, etPassword.nextFocusDownId)
        assertEquals(R.id.liv_proxy_password, btnSaveEnable.nextFocusUpId)

        // Switch to MTProto
        btnMtproto.performClick()
        assertEquals(R.id.liv_proxy_secret, etPort.nextFocusDownId)
        assertEquals(R.id.btn_proxy_save_enable, etSecret.nextFocusDownId)
        assertEquals(R.id.liv_proxy_port, etSecret.nextFocusUpId)
        assertEquals(R.id.liv_proxy_secret, btnSaveEnable.nextFocusUpId)

        // Switch back to SOCKS5
        btnSocks5.performClick()
        assertEquals(R.id.liv_proxy_username, etPort.nextFocusDownId)
        assertEquals(R.id.liv_proxy_password, btnSaveEnable.nextFocusUpId)
    }

    @Test
    fun testSavedProxiesFocusTraversal() {
        val savedProxies =
            listOf(
                ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = true),
                ProxyItem(id = 2, server = "2.2.2.2", port = 8080, type = ProxyType.MTPROTO, isEnabled = false),
            )
        `when`(mockTelegramManager.getProxies()).thenReturn(savedProxies)
        `when`(mockTelegramManager.getEnabledProxy()).thenReturn(savedProxies[0])

        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val btnDisable = dialog.findViewById<Button>(R.id.btn_proxy_disable)
        val btnClose = dialog.findViewById<Button>(R.id.btn_proxy_close)

        assertTrue("Disable button should navigate down to first saved proxy", btnDisable.nextFocusDownId != View.NO_ID)
        assertTrue("Close button should navigate up to last saved proxy", btnClose.nextFocusUpId != View.NO_ID)
        assertTrue(
            "Disable nextFocusDown and Close nextFocusUp should not be each other when proxies exist",
            btnDisable.nextFocusDownId != R.id.btn_proxy_close,
        )
    }

    @Test
    fun testRenderProxySettingsScreenshot() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val view = dialog.window?.decorView ?: return
        view.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 320, 480)

        val bitmap = android.graphics.Bitmap.createBitmap(320, 480, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        view.draw(canvas)

        java.io.File("/tmp/proxy_settings_dialog.png").outputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue(java.io.File("/tmp/proxy_settings_dialog.png").exists())
    }

    @Test
    fun testFocusFinderTraversesEveryVisibleInputBidirectionally() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val root = dialog.window!!.decorView as android.view.ViewGroup
        val finder = FocusFinder.getInstance()
        val btnSocks5 = dialog.findViewById<Button>(R.id.btn_proxy_type_socks5)
        val btnMtproto = dialog.findViewById<Button>(R.id.btn_proxy_type_mtproto)
        val livServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server)
        val livPort = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_port)
        val livUsername = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_username)
        val livPassword = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_password)
        val livSecret = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_secret)
        val btnSaveEnable = dialog.findViewById<Button>(R.id.btn_proxy_save_enable)

        fun stepFocus(
            from: View,
            direction: Int,
        ): View? {
            val next = finder.findNextFocus(root, from, direction)
            next?.requestFocus(direction)
            return root.findFocus()
        }

        // Unfocused LabeledInputView modeView badges must remain View.GONE
        listOf(livServer, livPort, livUsername, livPassword, livSecret).forEach { liv ->
            assertEquals(View.GONE, liv.modeView.visibility)
        }

        // SOCKS5 forward (DPAD_DOWN)
        btnSocks5.requestFocus()
        assertEquals(livServer.editText, stepFocus(btnSocks5, View.FOCUS_DOWN))
        assertEquals(livPort.editText, stepFocus(livServer.editText, View.FOCUS_DOWN))
        assertEquals(livUsername.editText, stepFocus(livPort.editText, View.FOCUS_DOWN))
        assertEquals(livPassword.editText, stepFocus(livUsername.editText, View.FOCUS_DOWN))
        assertEquals(btnSaveEnable, stepFocus(livPassword.editText, View.FOCUS_DOWN))

        // SOCKS5 backward (DPAD_UP)
        assertEquals(livPassword.editText, stepFocus(btnSaveEnable, View.FOCUS_UP))
        assertEquals(livUsername.editText, stepFocus(livPassword.editText, View.FOCUS_UP))
        assertEquals(livPort.editText, stepFocus(livUsername.editText, View.FOCUS_UP))
        assertEquals(livServer.editText, stepFocus(livPort.editText, View.FOCUS_UP))
        assertEquals(btnSocks5, stepFocus(livServer.editText, View.FOCUS_UP))

        // Switch to MTProto and verify bidirectional traversal
        btnMtproto.performClick()
        btnMtproto.requestFocus()
        assertEquals(livServer.editText, stepFocus(btnMtproto, View.FOCUS_DOWN))
        assertEquals(livPort.editText, stepFocus(livServer.editText, View.FOCUS_DOWN))
        assertEquals(livSecret.editText, stepFocus(livPort.editText, View.FOCUS_DOWN))
        assertEquals(btnSaveEnable, stepFocus(livSecret.editText, View.FOCUS_DOWN))

        assertEquals(livSecret.editText, stepFocus(btnSaveEnable, View.FOCUS_UP))
        assertEquals(livPort.editText, stepFocus(livSecret.editText, View.FOCUS_UP))
        assertEquals(livServer.editText, stepFocus(livPort.editText, View.FOCUS_UP))

        dialog.dismiss()
    }

    private fun wireStatefulProxies(initialProxies: List<ProxyItem>): MutableList<ProxyItem> {
        val state = initialProxies.toMutableList()
        `when`(mockTelegramManager.getProxies()).thenAnswer { state.toList() }
        `when`(mockTelegramManager.getEnabledProxy()).thenAnswer { state.firstOrNull { it.isEnabled } }
        doAnswer { invocation ->
            val proxyId = invocation.getArgument<Int>(0)

            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument<((Boolean, String?) -> Unit)?>(1)
            for (i in state.indices) {
                state[i] = state[i].copy(isEnabled = state[i].id == proxyId)
            }
            callback?.invoke(true, null)
            null
        }.`when`(mockTelegramManager).enableProxy(anyInt(), any())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument<((Boolean, String?) -> Unit)?>(0)
            for (i in state.indices) {
                state[i] = state[i].copy(isEnabled = false)
            }
            callback?.invoke(true, null)
            null
        }.`when`(mockTelegramManager).disableProxy(any())
        doAnswer { invocation ->
            val proxyId = invocation.getArgument<Int>(0)

            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument<((Boolean, String?) -> Unit)?>(1)
            state.removeAll { it.id == proxyId }
            callback?.invoke(true, null)
            null
        }.`when`(mockTelegramManager).deleteProxy(anyInt(), any())
        return state
    }

    private fun savedProxyRowButtons(
        dialog: ProxySettingsDialog,
        rowIndex: Int,
    ): Pair<Button, Button> {
        val container = dialog.findViewById<LinearLayout>(R.id.layout_saved_proxies_container)
        val row = container.getChildAt(rowIndex) as LinearLayout
        val buttonLayout = row.getChildAt(1) as LinearLayout
        return (buttonLayout.getChildAt(0) as Button) to (buttonLayout.getChildAt(1) as Button)
    }

    @Test
    fun testRow0DeleteButtonNextFocusUpMatchesHeaderControl() {
        wireStatefulProxies(
            listOf(
                ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
            ),
        )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val (btnToggle, btnDel) = savedProxyRowButtons(dialog, 0)
        assertEquals(R.id.btn_auto_failover_toggle, btnToggle.nextFocusUpId)
        assertEquals(R.id.btn_auto_failover_toggle, btnDel.nextFocusUpId)
        dialog.dismiss()
    }

    @Test
    fun testToggleProxyRestoresFocusToRebuiltToggleAndCenterSoftkeyWorks() {
        val state =
            wireStatefulProxies(
                listOf(
                    ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
                    ProxyItem(id = 2, server = "2.2.2.2", port = 8080, type = ProxyType.MTPROTO, isEnabled = false),
                ),
            )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val (initialToggle, _) = savedProxyRowButtons(dialog, 1)
        initialToggle.requestFocus()
        initialToggle.performClick()

        val (rebuiltToggle, _) = savedProxyRowButtons(dialog, 1)
        assertTrue("Proxy 2 should be enabled", state[1].isEnabled)
        assertEquals("Focus should stay on proxy 2's rebuilt toggle button", rebuiltToggle, dialog.currentFocus)
        assertEquals("Disable", rebuiltToggle.text.toString())

        // Center softkey should click the focused Disable button rather than btn_proxy_save_enable
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(handled)
        assertFalse("Center softkey should disable proxy 2", state[1].isEnabled)
        val (disabledToggle, _) = savedProxyRowButtons(dialog, 1)
        assertEquals(disabledToggle, dialog.currentFocus)
        assertEquals("Enable", disabledToggle.text.toString())
        assertEquals(View.GONE, dialog.findViewById<TextView>(R.id.tv_proxy_error).visibility)
        dialog.dismiss()
    }

    private fun confirmLatestDestructivePrompt() {
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Expected destructive PromptDialog before deleting proxy", confirmDialog)
        assertTrue(
            "Destructive proxy prompt must focus Cancel first",
            confirmDialog!!.findViewById<Button>(R.id.btn_prompt_negative).hasFocus(),
        )
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    @Test
    fun testDeleteProxyShowsDestructiveConfirmationAndCancelPreservesProxyAndFocus() {
        val state =
            wireStatefulProxies(
                listOf(
                    ProxyItem(id = 1, server = "10.0.0.5", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
                ),
            )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val (_, btnDel) = savedProxyRowButtons(dialog, 0)
        btnDel.requestFocus()
        btnDel.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Clicking Delete must open PromptDialog", confirmDialog)
        val message = confirmDialog!!.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue("Prompt message must name proxy host and port", message.contains("10.0.0.5:1080"))
        assertTrue(
            "Initial focus must land on Cancel",
            confirmDialog.findViewById<Button>(R.id.btn_prompt_negative).hasFocus(),
        )
        assertEquals(listOf(1), state.map { it.id })
        verify(mockTelegramManager, never()).deleteProxy(anyInt(), any())

        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(confirmDialog.isShowing)
        assertEquals(listOf(1), state.map { it.id })
        verify(mockTelegramManager, never()).deleteProxy(anyInt(), any())
        assertTrue("Focus must return to Delete button after cancel", btnDel.isFocused)
        dialog.dismiss()
    }

    @Test
    fun testDeleteMiddleLastAndFinalProxyRestoresFocusAndCenterSoftkeyWorks() {
        val state =
            wireStatefulProxies(
                listOf(
                    ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
                    ProxyItem(id = 2, server = "2.2.2.2", port = 8080, type = ProxyType.SOCKS5, isEnabled = false),
                    ProxyItem(id = 3, server = "3.3.3.3", port = 9090, type = ProxyType.MTPROTO, isEnabled = false),
                ),
            )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        // Delete middle row (index 1 -> proxy 2); replacement row at index 1 is proxy 3
        val (_, middleDel) = savedProxyRowButtons(dialog, 1)
        middleDel.requestFocus()
        middleDel.performClick()
        confirmLatestDestructivePrompt()

        assertEquals(listOf(1, 3), state.map { it.id })
        val (replacementToggle, lastDel) = savedProxyRowButtons(dialog, 1)
        assertEquals("Focus should land on replacement row at index 1", replacementToggle, dialog.currentFocus)

        // Post-delete Center softkey should toggle the newly focused proxy 3 (not save form)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue("Center softkey should enable replacement proxy 3", state[1].isEnabled)
        assertEquals(View.GONE, dialog.findViewById<TextView>(R.id.tv_proxy_error).visibility)

        // Delete last row (index 1 -> proxy 3); focus should clamp to new lastIndex (0 -> proxy 1)
        val (_, refreshedLastDel) = savedProxyRowButtons(dialog, 1)
        refreshedLastDel.requestFocus()
        refreshedLastDel.performClick()
        confirmLatestDestructivePrompt()

        assertEquals(listOf(1), state.map { it.id })
        val (onlyToggle, onlyDel) = savedProxyRowButtons(dialog, 0)
        assertEquals("Focus should clamp to last remaining row", onlyToggle, dialog.currentFocus)
        assertEquals(R.id.btn_auto_failover_toggle, onlyDel.nextFocusUpId)

        // Delete final row (index 0 -> proxy 1); empty list should fall back to btn_auto_failover_toggle
        onlyDel.requestFocus()
        onlyDel.performClick()
        confirmLatestDestructivePrompt()

        assertTrue(state.isEmpty())
        val btnAutoFailover = dialog.findViewById<Button>(R.id.btn_auto_failover_toggle)
        assertEquals("Empty proxy list should focus auto-failover toggle", btnAutoFailover, dialog.currentFocus)
        assertEquals(View.GONE, dialog.findViewById<TextView>(R.id.tv_proxy_error).visibility)

        // Center softkey should click btn_auto_failover_toggle rather than btn_proxy_save_enable
        val beforeText = btnAutoFailover.text.toString()
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue("Auto-failover label should change when Center softkey clicks it", btnAutoFailover.text.toString() != beforeText)
        assertEquals(View.GONE, dialog.findViewById<TextView>(R.id.tv_proxy_error).visibility)
        dialog.dismiss()
    }

    @Test
    fun testProxySettingsDialogDefaultsToSavedKeypadTimeoutAndRespectsOverride() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

        prefs.edit().clear().commit()
        val defaultDialog = ProxySettingsDialog(context, mockTelegramManager)
        defaultDialog.show()
        assertEquals(5, defaultDialog.engines.size)
        assertTrue(defaultDialog.engines.values.all { it.timeoutMs == 500L })
        defaultDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val slowDialog = ProxySettingsDialog(context, mockTelegramManager)
        slowDialog.show()
        assertTrue(slowDialog.engines.values.all { it.timeoutMs == 900L })
        slowDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        val fastDialog = ProxySettingsDialog(context, mockTelegramManager)
        fastDialog.show()
        assertTrue(fastDialog.engines.values.all { it.timeoutMs == 300L })
        fastDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 9999L).commit()
        val invalidDialog = ProxySettingsDialog(context, mockTelegramManager)
        invalidDialog.show()
        assertTrue(invalidDialog.engines.values.all { it.timeoutMs == 500L })
        invalidDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val overrideDialog = ProxySettingsDialog(context, mockTelegramManager, timeoutMs = 300L)
        overrideDialog.show()
        assertTrue(overrideDialog.engines.values.all { it.timeoutMs == 300L })
        overrideDialog.dismiss()

        prefs.edit().clear().commit()
    }

    @Test
    fun testCredentialFieldsStartInLowercaseWhilePortStaysNumeric() {
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val etServer = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText
        val etPort = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_port).editText
        val etUsername = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_username).editText
        val etPassword = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_password).editText
        val etSecret = dialog.findViewById<LabeledInputView>(R.id.liv_proxy_secret).editText

        assertEquals(InputMode.LOWER, dialog.engines[etServer.id]?.currentMode)
        assertEquals(InputMode.LOWER, dialog.engines[etUsername.id]?.currentMode)
        assertEquals(InputMode.LOWER, dialog.engines[etPassword.id]?.currentMode)
        assertEquals(InputMode.LOWER, dialog.engines[etSecret.id]?.currentMode)
        assertEquals(InputMode.NUMERIC, dialog.engines[etPort.id]?.currentMode)
        assertFalse(dialog.engines[etPort.id]!!.isModeSwitchingEnabled)
        assertTrue(dialog.engines[etPassword.id]!!.isModeSwitchingEnabled)
        dialog.dismiss()
    }

    @Test
    fun testSavedProxyRowButtonsExposeDistinctContentDescriptionsStartingWithVisibleText() {
        wireStatefulProxies(
            listOf(
                ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = true),
                ProxyItem(id = 2, server = "1.1.1.1", port = 1080, type = ProxyType.MTPROTO, isEnabled = false),
                ProxyItem(id = 3, server = "2.2.2.2", port = 8080, type = ProxyType.MTPROTO, isEnabled = false),
            ),
        )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val row0 = savedProxyRowButtons(dialog, 0)
        val row1 = savedProxyRowButtons(dialog, 1)
        val row2 = savedProxyRowButtons(dialog, 2)

        assertEquals("Disable SOCKS5 1.1.1.1:1080", row0.first.contentDescription?.toString())
        assertEquals("Delete SOCKS5 1.1.1.1:1080", row0.second.contentDescription?.toString())
        assertEquals("Enable MTPROTO 1.1.1.1:1080", row1.first.contentDescription?.toString())
        assertEquals("Delete MTPROTO 1.1.1.1:1080", row1.second.contentDescription?.toString())
        assertEquals("Enable MTPROTO 2.2.2.2:8080", row2.first.contentDescription?.toString())
        assertEquals("Delete MTPROTO 2.2.2.2:8080", row2.second.contentDescription?.toString())

        val allButtons = listOf(row0.first, row0.second, row1.first, row1.second, row2.first, row2.second)
        val descriptions = allButtons.map { it.contentDescription?.toString() }
        assertEquals("All saved proxy row buttons should have unique content descriptions", allButtons.size, descriptions.toSet().size)
        allButtons.forEach { button ->
            val desc = button.contentDescription?.toString().orEmpty()
            val visibleLabel = button.text.toString()
            assertTrue(
                "contentDescription '$desc' should start with visible text '$visibleLabel'",
                desc.startsWith(visibleLabel),
            )
        }
        dialog.dismiss()
    }

    @Test
    fun testSavedProxyRowButtonContentDescriptionsUpdateOnToggle() {
        wireStatefulProxies(
            listOf(
                ProxyItem(id = 1, server = "1.1.1.1", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
                ProxyItem(id = 2, server = "2.2.2.2", port = 8080, type = ProxyType.MTPROTO, isEnabled = false),
            ),
        )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val (initialToggle, initialDelete) = savedProxyRowButtons(dialog, 1)
        assertEquals("Enable MTPROTO 2.2.2.2:8080", initialToggle.contentDescription?.toString())
        assertEquals("Delete MTPROTO 2.2.2.2:8080", initialDelete.contentDescription?.toString())

        initialToggle.performClick()

        val (enabledToggle, enabledDelete) = savedProxyRowButtons(dialog, 1)
        assertEquals("Disable", enabledToggle.text.toString())
        assertEquals("Disable MTPROTO 2.2.2.2:8080", enabledToggle.contentDescription?.toString())
        assertEquals("Delete MTPROTO 2.2.2.2:8080", enabledDelete.contentDescription?.toString())

        enabledToggle.performClick()

        val (disabledToggle, disabledDelete) = savedProxyRowButtons(dialog, 1)
        assertEquals("Enable", disabledToggle.text.toString())
        assertEquals("Enable MTPROTO 2.2.2.2:8080", disabledToggle.contentDescription?.toString())
        assertEquals("Delete MTPROTO 2.2.2.2:8080", disabledDelete.contentDescription?.toString())
        dialog.dismiss()
    }

    @Test
    fun testSavedProxyRowButtonContentDescriptionsFallbackWhenServerIsBlank() {
        wireStatefulProxies(
            listOf(
                ProxyItem(id = 1, server = "", port = 1080, type = ProxyType.SOCKS5, isEnabled = false),
                ProxyItem(id = 2, server = "   ", port = 8080, type = ProxyType.MTPROTO, isEnabled = true),
            ),
        )
        val dialog = ProxySettingsDialog(context, mockTelegramManager)
        dialog.show()

        val (row0Toggle, row0Delete) = savedProxyRowButtons(dialog, 0)
        val (row1Toggle, row1Delete) = savedProxyRowButtons(dialog, 1)

        assertEquals("Enable SOCKS5 proxy 1", row0Toggle.contentDescription?.toString())
        assertEquals("Delete SOCKS5 proxy 1", row0Delete.contentDescription?.toString())
        assertEquals("Disable MTPROTO proxy 2", row1Toggle.contentDescription?.toString())
        assertEquals("Delete MTPROTO proxy 2", row1Delete.contentDescription?.toString())
        dialog.dismiss()
    }
}
