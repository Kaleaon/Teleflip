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
 * had under fitsSystemWindows. Only the system bars are accounted for,
 * never the IME: text entry here is the in-app T9 engine, not the system
 * keyboard. On Joe's API 27 SC3218 the status-bar inset is the same height
 * fitsSystemWindows reserved and the navigation inset is zero (hardware
 * keys), so the call is a visual no-op there.
 */
object EdgeToEdge {
    fun apply(activity: Activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val content = activity.findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }
}
