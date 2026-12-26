// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.input

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.telegram.ManagerSettingsFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class KeypadShortcutPolicyTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KeypadShortcutPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun defaultsToEnabledAndPersistsInTeleflipPrefs() {
        assertTrue(KeypadShortcutPolicy.isEnabled(context))

        KeypadShortcutPolicy.setEnabled(context, false)
        assertFalse(KeypadShortcutPolicy.isEnabled(context))

        val prefs = context.getSharedPreferences(KeypadShortcutPolicy.PREFS_NAME, Context.MODE_PRIVATE)
        assertFalse(prefs.getBoolean(KeypadShortcutPolicy.PREF_KEY, true))
        assertFalse(KeypadShortcutPolicy.isEnabled(prefs))

        KeypadShortcutPolicy.setEnabled(context, true)
        assertTrue(KeypadShortcutPolicy.isEnabled(context))
        assertTrue(prefs.getBoolean(KeypadShortcutPolicy.PREF_KEY, false))
    }

    @Test
    fun managerSettingsFlowExposesSingleKeyShortcutsPreference() {
        val prefs = context.getSharedPreferences(KeypadShortcutPolicy.PREFS_NAME, Context.MODE_PRIVATE)
        val flow = ManagerSettingsFlow(context, prefs)

        assertTrue(flow.singleKeyShortcutsEnabled)

        flow.singleKeyShortcutsEnabled = false
        assertFalse(flow.singleKeyShortcutsEnabled)
        assertFalse(KeypadShortcutPolicy.isEnabled(context))

        flow.singleKeyShortcutsEnabled = true
        assertTrue(flow.singleKeyShortcutsEnabled)
        assertTrue(KeypadShortcutPolicy.isEnabled(context))
    }

    @Test
    fun classifiesSingleKeyShortcutKeysAndGatesCorrectly() {
        val shortcutKeys =
            (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9).toList() +
                listOf(KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND)
        val nonShortcutKeys =
            listOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SEARCH,
            )

        for (key in shortcutKeys) {
            assertTrue("Expected $key to be classified as shortcut key", KeypadShortcutPolicy.isSingleKeyShortcutKey(key))
            assertTrue(KeypadShortcutPolicy.allowsShortcutKey(key, shortcutsEnabled = true))
            assertFalse(KeypadShortcutPolicy.allowsShortcutKey(key, shortcutsEnabled = false))
        }

        for (key in nonShortcutKeys) {
            assertFalse("Expected $key not to be classified as shortcut key", KeypadShortcutPolicy.isSingleKeyShortcutKey(key))
            assertTrue(KeypadShortcutPolicy.allowsShortcutKey(key, shortcutsEnabled = true))
            assertTrue(KeypadShortcutPolicy.allowsShortcutKey(key, shortcutsEnabled = false))
        }
    }

    @Test
    fun formatsSettingsAndAccessibilityLabels() {
        assertEquals("⌨️ Single-Key Shortcuts: On", KeypadShortcutPolicy.settingsLabel(true))
        assertEquals("⌨️ Single-Key Shortcuts: Off", KeypadShortcutPolicy.settingsLabel(false))
        assertEquals("Single-Key Shortcuts", KeypadShortcutPolicy.accessibilityLabel())
    }
}
