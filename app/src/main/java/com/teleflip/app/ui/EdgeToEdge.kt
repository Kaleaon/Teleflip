// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Edge-to-edge system-bar insets (PLAT-01 follow-up, standards gap list).
 *
 * targetSdk 35 makes edge-to-edge the default on Android 15: the system
 * draws content behind the status and navigation bars unless the app
 * handles WindowInsets. TeleFlip had zero insets handling anywhere, so on
 * an API 35 handset the title row would sit under the status bar and the
 * in-app softkey bar under the gesture bar.
 *
 * apply() opts the activity into edge-to-edge and pads the decor content
 * view by the system-bars insets, so the layout keeps exactly the room it
 * had under fitsSystemWindows. The bottom padding is the larger of the
 * system-bars bottom inset and the IME bottom inset: when a system
 * keyboard is open (for example TT9 on another dumbphone), its window —
 * including its typing-type indicator bar — sits inside the IME inset,
 * so padding by it lifts the compose box above the keyboard instead of
 * letting the keyboard cover it. When no system keyboard is open the IME
 * inset is zero and this is exactly the old system-bars padding, so the
 * in-app T9 engine on Joe's API 27 SC3218 (no system IME, no software
 * navigation bar) is unaffected. The insets are returned unchanged: the
 * app owns the bottom padding, nothing else consumes them.
 *
 * (Fixes the Dec 9, 2026 report from u/robiroki: after 1.1.4 the message
 * input box was overlapped by TT9's indicator bar and never moved up.
 * The compose row's own height did not change in 1.1.4 — the overlap
 * came from this helper opting the activity out of decorFitsSystemWindows
 * while never applying the IME inset, so the layout stayed put when the
 * keyboard opened.)
 */
object EdgeToEdge {
    /**
     * Bottom padding for the decor content view: the IME inset wins when
     * the keyboard is open, the system-bars inset when it is not. The two
     * never add: on gesture-navigation devices the IME inset already
     * covers the navigation-bar area.
     */
    fun bottomPaddingFor(
        systemBarsBottom: Int,
        imeBottom: Int,
    ): Int = maxOf(systemBarsBottom, imeBottom)

    fun apply(activity: Activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val content = activity.findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                bars.left,
                bars.top,
                bars.right,
                bottomPaddingFor(bars.bottom, ime.bottom),
            )
            insets
        }
    }
}
