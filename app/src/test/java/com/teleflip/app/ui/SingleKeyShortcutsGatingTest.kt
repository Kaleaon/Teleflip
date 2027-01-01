// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.browser.BrowserFullscreenVideo
import com.teleflip.app.browser.BrowserMode
import com.teleflip.app.browser.isBrowserOwnedKey
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class SingleKeyShortcutsGatingTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KeypadShortcutPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        TelegramManager.getInstance(context).singleKeyShortcutsEnabled = true
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        TelegramManager.getInstance(context).singleKeyShortcutsEnabled = true
    }

    private fun buildThemedActivity(): AppCompatActivity =
        Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }

    private fun keyDown(keyCode: Int): KeyEvent = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0)

    private fun dispatchKey(
        activity: MainActivity,
        keyCode: Int,
    ) {
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun appearanceSettingsTogglePersistsStateAndUpdatesTalkBackSwitchSemantics() {
        val intent = Intent(context, MainActivity::class.java)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible().get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        dispatchKey(activity, KeyEvent.KEYCODE_0)
        assertEquals(Screen.SETTINGS, activity.currentScreen)

        // Open Appearance & Keypad via D-pad / click
        activity.findViewById<android.view.View>(R.id.row_settings_cat_appearance).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val btn = activity.findViewById<Button>(R.id.btn_single_key_shortcuts)
        assertNotNull(btn)
        assertTrue(btn.isFocusable)
        assertEquals("⌨️ Single-Key Shortcuts: On", btn.text.toString())

        val onNode = AccessibilityNodeInfoCompat.wrap(AccessibilityNodeInfo.obtain())
        ViewCompat.getAccessibilityDelegate(btn)?.onInitializeAccessibilityNodeInfo(btn, onNode)
        assertTrue(onNode.isCheckable)
        assertTrue(onNode.isChecked)

        // Toggle Off
        btn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(activity.telegramManager.singleKeyShortcutsEnabled)
        assertEquals("⌨️ Single-Key Shortcuts: Off", btn.text.toString())

        val offNode = AccessibilityNodeInfoCompat.wrap(AccessibilityNodeInfo.obtain())
        ViewCompat.getAccessibilityDelegate(btn)?.onInitializeAccessibilityNodeInfo(btn, offNode)
        assertTrue(offNode.isCheckable)
        assertFalse(offNode.isChecked)

        // With shortcuts Off, pressing digit 1 in Settings must not trigger category item click
        val beforeThemeText = activity.findViewById<Button>(R.id.btn_theme).text.toString()
        dispatchKey(activity, KeyEvent.KEYCODE_1)
        assertEquals(beforeThemeText, activity.findViewById<Button>(R.id.btn_theme).text.toString())
    }

    @Test
    fun browserOwnedKeysAndFullscreenVideoGateCharacterShortcuts() {
        // Native text input active: STAR must not be captured even when shortcuts are On
        assertFalse(
            isBrowserOwnedKey(
                keyCode = KeyEvent.KEYCODE_STAR,
                mode = BrowserMode.NATIVE_FOCUS,
                nativeTextInputActive = true,
                shortcutsEnabled = true,
            ),
        )
        assertFalse(
            isBrowserOwnedKey(
                keyCode = KeyEvent.KEYCODE_STAR,
                mode = BrowserMode.SCROLL,
                nativeTextInputActive = true,
                shortcutsEnabled = true,
            ),
        )

        // Shortcuts disabled: 0-9, *, # are not owned, while D-pad remains owned
        val characterKeys =
            (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9).toList() +
                listOf(KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND)
        for (key in characterKeys) {
            assertFalse(
                "Expected browser not to capture $key when shortcuts are Off",
                isBrowserOwnedKey(key, BrowserMode.SCROLL, nativeTextInputActive = false, isFullscreen = false, shortcutsEnabled = false),
            )
            assertFalse(
                "Expected fullscreen browser not to capture $key when shortcuts are Off",
                isBrowserOwnedKey(key, BrowserMode.SCROLL, nativeTextInputActive = false, isFullscreen = true, shortcutsEnabled = false),
            )
        }
        assertTrue(
            isBrowserOwnedKey(KeyEvent.KEYCODE_DPAD_DOWN, BrowserMode.SCROLL, shortcutsEnabled = false),
        )

        // BrowserFullscreenVideo.keyAction gates 0, 3, 4, 5, 6 when Off, keeps D-pad/Center/LSK
        assertNull(BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_0, shortcutsEnabled = false))
        assertNull(BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_3, shortcutsEnabled = false))
        assertNull(BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_4, shortcutsEnabled = false))
        assertNull(BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_5, shortcutsEnabled = false))
        assertNull(BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_6, shortcutsEnabled = false))

        assertEquals(
            BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE,
            BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_CENTER, shortcutsEnabled = false),
        )
        assertEquals(
            BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD,
            BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_LEFT, shortcutsEnabled = false),
        )
        assertEquals(
            BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD,
            BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_RIGHT, shortcutsEnabled = false),
        )
        assertEquals(
            BrowserFullscreenVideo.PlaybackAction.VOLUME_UP,
            BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_UP, shortcutsEnabled = false),
        )
        assertEquals(
            BrowserFullscreenVideo.PlaybackAction.RESTART,
            BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_MENU, shortcutsEnabled = false),
        )
    }

    @Test
    fun mediaViewerHelpersAndOptionsMenuButtonModeFallbackWorkWhenShortcutsDisabled() {
        assertEquals(-1, playlistStepDelta(KeyEvent.KEYCODE_7, shortcutsEnabled = true))
        assertEquals(1, playlistStepDelta(KeyEvent.KEYCODE_9, shortcutsEnabled = true))
        assertEquals(0, playlistStepDelta(KeyEvent.KEYCODE_7, shortcutsEnabled = false))
        assertEquals(0, playlistStepDelta(KeyEvent.KEYCODE_9, shortcutsEnabled = false))

        var videoActionsFired = 0
        val videoActions =
            MediaViewerVideoKeyActions(
                togglePlayback = { videoActionsFired++ },
                cycleSpeed = { videoActionsFired++ },
                toggleMute = { videoActionsFired++ },
                restart = { videoActionsFired++ },
                adjustVolume = { videoActionsFired++ },
                seekBy = { videoActionsFired++ },
            )
        for (key in listOf(KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6)) {
            assertFalse(handleMediaViewerVideoKey(key, isInitialDown = true, videoActions, shortcutsEnabled = false))
        }
        assertEquals(0, videoActionsFired)
        assertTrue(handleMediaViewerVideoKey(KeyEvent.KEYCODE_DPAD_CENTER, isInitialDown = true, videoActions, shortcutsEnabled = false))
        assertTrue(handleMediaViewerVideoKey(KeyEvent.KEYCODE_DPAD_RIGHT, isInitialDown = true, videoActions, shortcutsEnabled = false))
        assertEquals(2, videoActionsFired)

        var photoActionsFired = 0
        val photoActions =
            MediaViewerPhotoKeyActions(
                zoomIn = { photoActionsFired++ },
                zoomOut = { photoActionsFired++ },
                reset = { photoActionsFired++ },
                panBy = { _, _ -> photoActionsFired++ },
                panStepPx = 24f,
            )
        for (key in listOf(KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_8)) {
            assertFalse(handleMediaViewerPhotoKey(key, isInitialDown = true, photoActions, shortcutsEnabled = false))
        }
        assertEquals(0, photoActionsFired)
        assertTrue(handleMediaViewerPhotoKey(KeyEvent.KEYCODE_DPAD_CENTER, isInitialDown = true, photoActions, shortcutsEnabled = false))
        assertEquals(1, photoActionsFired)

        // MediaViewerDialog with shortcuts Off: '*' does not toggle button mode, LSK opens Options menu with Button Mode
        KeypadShortcutPolicy.setEnabled(context, false)
        val activity = buildThemedActivity()
        val msg =
            MessageModel(
                id = 100L,
                chatId = 1L,
                senderName = "Alice",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = null,
            )
        val dialog =
            MediaViewerDialog(
                context = activity,
                message = msg,
                onSaveMedia = {},
                onRequestDownload = {},
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val initialMode = dialog.isButtonMode
        assertFalse(dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_STAR)))
        assertEquals(initialMode, dialog.isButtonMode)

        // Open Options menu via Left Softkey (MENU) and select Button Mode
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_MENU, keyDown(KeyEvent.KEYCODE_MENU)))
        shadowOf(Looper.getMainLooper()).idle()
        val optionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected OptionsMenuDialog fallback when shortcuts are Off", optionsDialog)

        // Toggle via MediaViewerActionsMenu helper directly as well
        var toggled = false
        val host =
            MediaViewerChatActionsHost(
                startReply = {},
                showForwardDialog = {},
                showReactionPicker = {},
                isCaptionableMedia = { false },
                startEditing = {},
                saveMediaToDevice = {},
                deleteMessage = {},
                copyCaption = {},
            )
        val actionsOptions =
            MediaViewerActionsMenu.buildOptions(
                msg = msg,
                dismissViewer = {},
                host = host,
                isButtonMode = true,
                onToggleButtonMode = { toggled = true },
            )
        val buttonModeOpt = actionsOptions.firstOrNull { it.title.contains("Button Mode") }
        assertNotNull(buttonModeOpt)
        buttonModeOpt!!.action()
        assertTrue(toggled)

        optionsDialog?.dismiss()
        dialog.dismiss()
    }

    @Test
    fun modalDialogsGateDigitAndSymbolShortcutsWhenDisabled() {
        KeypadShortcutPolicy.setEnabled(context, false)
        val activity = buildThemedActivity()

        // OptionsMenuDialog: digit 1 and #/* pagination are gated, D-pad Right still paginates
        var optionFired = 0
        val menuOptions = (1..12).map { idx -> MenuOption(idx, "Option $idx") { optionFired++ } }
        val optionsDialog = OptionsMenuDialog(activity, "Test Menu", menuOptions)
        optionsDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(optionsDialog.onKeyDown(KeyEvent.KEYCODE_1, keyDown(KeyEvent.KEYCODE_1)))
        assertEquals(0, optionFired)
        assertFalse(optionsDialog.onKeyDown(KeyEvent.KEYCODE_POUND, keyDown(KeyEvent.KEYCODE_POUND)))
        assertTrue(optionsDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)))
        optionsDialog.dismiss()

        // TelegramFaqDialog: digits and */# are gated, D-pad Right still advances category
        val faqDialog = TelegramFaqDialog(activity)
        faqDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, faqDialog.currentCategoryIndex)
        faqDialog.onKeyDown(KeyEvent.KEYCODE_2, keyDown(KeyEvent.KEYCODE_2))
        assertEquals(0, faqDialog.currentCategoryIndex)
        faqDialog.onKeyDown(KeyEvent.KEYCODE_POUND, keyDown(KeyEvent.KEYCODE_POUND))
        assertEquals(0, faqDialog.currentCategoryIndex)
        assertTrue(faqDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, faqDialog.currentCategoryIndex)
        faqDialog.dismiss()

        // BotControlsDialog: digit 1 is gated
        var botSelected = false
        val botDialog =
            BotControlsDialog(
                context = activity,
                title = "Bot",
                rows = listOf(listOf(MenuOption(1, "Run") { botSelected = true })),
            )
        botDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(botDialog.onKeyDown(KeyEvent.KEYCODE_1, keyDown(KeyEvent.KEYCODE_1)))
        assertFalse(botSelected)
        botDialog.dismiss()

        // SymbolsDialog: digit 1 and */# are gated
        var symbolPicked: String? = null
        val symbolsDialog = SymbolsDialog(activity) { symbolPicked = it }
        symbolsDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(symbolsDialog.onKeyDown(KeyEvent.KEYCODE_1, keyDown(KeyEvent.KEYCODE_1)))
        assertNull(symbolPicked)
        assertFalse(symbolsDialog.onKeyDown(KeyEvent.KEYCODE_STAR, keyDown(KeyEvent.KEYCODE_STAR)))
        assertFalse(symbolsDialog.onKeyDown(KeyEvent.KEYCODE_POUND, keyDown(KeyEvent.KEYCODE_POUND)))
        symbolsDialog.dismiss()

        // SavedMessagesHubDialog: digit 1 is gated
        var hubFired = false
        val hubDialog =
            SavedMessagesHubDialog(
                context = activity,
                items = listOf(SavedHubRow("1", "All Saved") { hubFired = true }),
                totalCountLabel = "1",
            )
        hubDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(hubDialog.onKeyDown(KeyEvent.KEYCODE_1, keyDown(KeyEvent.KEYCODE_1)))
        assertFalse(hubFired)
        hubDialog.dismiss()
    }

    @Test
    fun textInputAndPasscodeEntryRemainActiveWhenShortcutsDisabled() {
        KeypadShortcutPolicy.setEnabled(context, false)
        val activity = buildThemedActivity()

        // KeypadInputEngine still accepts digit typing
        val editText = EditText(activity)
        val engine = KeypadInputEngine(editText = editText, timeoutMs = 500L)
        engine.setMode(InputMode.NUMERIC)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, keyDown(KeyEvent.KEYCODE_2)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_5, keyDown(KeyEvent.KEYCODE_5)))
        assertEquals("25", editText.text.toString())

        // PasscodeDialog still accepts PIN digits
        var enteredPin: String? = null
        val passcodeDialog =
            PasscodeDialog(
                context = activity,
                title = "Enter Passcode",
                subtitle = "PIN",
                onConfirmed = { enteredPin = it },
            )
        passcodeDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        for (digitKey in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            assertTrue(passcodeDialog.dispatchKeyEvent(keyDown(digitKey)))
        }
        passcodeDialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("1234", enteredPin)
        passcodeDialog.dismiss()
    }

    @Test
    fun symbolsDialogComposerModeRemainsPageableWhenShortcutsDisabled() {
        KeypadShortcutPolicy.setEnabled(context, false)
        val activity = buildThemedActivity()

        var symbolPicked: String? = null
        val dialog =
            SymbolsDialog(
                context = activity,
                onOpenEmojiPicker = {},
                onSymbolSelected = { symbolPicked = it },
            )
        dialog.show()
        val rvGrid = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)
        rvGrid.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST),
        )
        rvGrid.layout(0, 0, rvGrid.measuredWidth, rvGrid.measuredHeight)
        shadowOf(Looper.getMainLooper()).idle()

        // Single-key shortcuts remain gated
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_1, keyDown(KeyEvent.KEYCODE_1)))
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, keyDown(KeyEvent.KEYCODE_POUND)))
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, keyDown(KeyEvent.KEYCODE_STAR)))
        assertNull(symbolPicked)
        assertEquals(0, dialog.currentPage)
        assertEquals("Page 1/4", dialog.findViewById<TextView>(R.id.tv_symbols_header).text.toString())

        // Page buttons reach page 2
        val btnNext = dialog.findViewById<TextView>(R.id.btn_symbols_next_page)
        val btnPrev = dialog.findViewById<TextView>(R.id.btn_symbols_prev_page)
        btnNext.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, dialog.currentPage)
        assertEquals("Page 2/4", dialog.findViewById<TextView>(R.id.tv_symbols_header).text.toString())

        // D-pad edge keys reach pages 3 and 4
        rvGrid.layout(0, 0, rvGrid.measuredWidth, rvGrid.measuredHeight)
        rvGrid.findViewHolderForAdapterPosition(2)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, dialog.currentPage)

        rvGrid.layout(0, 0, rvGrid.measuredWidth, rvGrid.measuredHeight)
        rvGrid.findViewHolderForAdapterPosition(2)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, dialog.currentPage)
        assertEquals("Page 4/4", dialog.findViewById<TextView>(R.id.tv_symbols_header).text.toString())

        // Previous page button steps back to page 3
        btnPrev.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, dialog.currentPage)
        dialog.dismiss()
    }
}
