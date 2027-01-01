package com.teleflip.app.ui

/**
 * Shared guard for Android's focus search throwing
 * IllegalStateException ("focus search returned a view that
 * wasn't able to take focus!") out of TextView.onKeyUp when a
 * TAB/D-pad key-up runs focus search and the view it finds can
 * no longer take focus (auth-state advance or a dialog rebuild
 * hid/disabled the target between key-down and key-up; 4058G
 * login crash x3, Dec 24 2026, issue #488).
 *
 * MainActivity's key dispatch has swallowed this since slice
 * 686, but dialogs (BaseDialog) and BrowserActivity dispatched
 * unguarded, so the same crash remained reachable from any
 * dialog or browser EditText. Every dispatch entry point now
 * routes its super-dispatch through here: log non-fatally and
 * consume the key. Any other IllegalStateException is a real
 * bug and still propagates.
 */
object FocusSearchGuard {
    fun isFocusSearchFailure(error: IllegalStateException): Boolean = error.message?.contains("focus search") == true

    fun dispatch(
        keyCode: Int,
        dispatch: () -> Boolean,
    ): Boolean =
        try {
            dispatch()
        } catch (e: IllegalStateException) {
            if (!isFocusSearchFailure(e)) throw e
            com.teleflip.app.report.AdbReporter.reportWarning(
                "KeyDispatch",
                "Swallowed focus-search failure on key $keyCode: ${e.message}",
            )
            true
        }
}
