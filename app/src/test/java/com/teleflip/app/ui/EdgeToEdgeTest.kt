// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.teleflip.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * TT9 indicator-bar overlap (u/robiroki, Dec 9, 2026): with a system
 * keyboard open, the compose box must sit above the keyboard window,
 * which the IME inset covers. When no system keyboard is open the IME
 * inset is zero and the bottom padding is exactly the system-bars
 * inset, as before.
 */
@RunWith(RobolectricTestRunner::class)
class EdgeToEdgeTest {
    @Test
    fun bottomPaddingIsSystemBarsWhenKeyboardClosed() {
        assertEquals(48, EdgeToEdge.bottomPaddingFor(48, 0))
    }

    @Test
    fun bottomPaddingIsImeWhenKeyboardOpen() {
        assertEquals(300, EdgeToEdge.bottomPaddingFor(48, 300))
    }

    @Test
    fun bottomPaddingIsMaxNotSum() {
        assertEquals(300, EdgeToEdge.bottomPaddingFor(200, 300))
        assertEquals(200, EdgeToEdge.bottomPaddingFor(200, 100))
    }

    @Test
    fun bottomPaddingIsZeroWithNoBarsAndNoKeyboard() {
        assertEquals(0, EdgeToEdge.bottomPaddingFor(0, 0))
    }

    private lateinit var activity: MainActivity
    private lateinit var content: View

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        content = activity.findViewById(android.R.id.content)
    }

    private fun dispatchInsets(
        systemBarsBottom: Int,
        imeBottom: Int,
    ) {
        val insets =
            WindowInsetsCompat
                .Builder()
                .setInsets(
                    WindowInsetsCompat.Type.systemBars(),
                    Insets.of(0, 0, 0, systemBarsBottom),
                ).setInsets(
                    WindowInsetsCompat.Type.ime(),
                    Insets.of(0, 0, 0, imeBottom),
                ).build()
        ViewCompat.dispatchApplyWindowInsets(content, insets)
    }

    @Test
    fun contentPadsByImeWhenKeyboardOpens() {
        dispatchInsets(systemBarsBottom = 48, imeBottom = 300)
        assertEquals(300, content.paddingBottom)
    }

    @Test
    fun contentPadsBySystemBarsWhenKeyboardClosed() {
        dispatchInsets(systemBarsBottom = 48, imeBottom = 0)
        assertEquals(48, content.paddingBottom)
    }

    @Test
    fun contentPaddingDoesNotDoubleCount() {
        dispatchInsets(systemBarsBottom = 200, imeBottom = 300)
        assertEquals(300, content.paddingBottom)
    }
}
