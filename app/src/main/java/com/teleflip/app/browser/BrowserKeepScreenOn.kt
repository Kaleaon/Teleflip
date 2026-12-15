package com.teleflip.app.browser

/**
 * Keep-screen-on rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Reading a long page on the flip should not fight the
 * phone's screen timeout, so the browser can hold the
 * screen awake while it is open. The choice persists
 * (default off — the timeout is the battery-friendly
 * norm), and a mini-app session never holds the screen:
 * a mini app gets the phone's normal timeout whatever
 * the stored choice says.
 */
object BrowserKeepScreenOn {
    /** Whether the screen is actually held awake. */
    fun effective(
        storedEnabled: Boolean,
        allowKeepScreenOn: Boolean,
    ): Boolean = storedEnabled && allowKeepScreenOn

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "💡 Keep screen on: on" else "💡 Keep screen on: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String = if (enabled) "Screen will stay on in the browser" else "Screen timeout back to normal"
}
