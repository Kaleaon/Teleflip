// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Saved-state rules, kept pure so they are
 * unit-testable without a WebView.
 *
 * The browser runs in its own `:browser`
 * process, which Android may kill while it is
 * in the background on a low-memory Go
 * handset. Nothing saved the WebView's state,
 * so coming back reloaded the link that first
 * opened the browser: the page Joe was
 * reading, and the whole back stack behind
 * it, were gone. Now the back-forward stack
 * is saved with the Activity state and
 * restored on recreation, so process death
 * looks like the pause it should be.
 *
 * Two sessions never save: a mini app (its
 * pages are kept out of history, and its
 * stack is no different) and any session
 * where private mode was used at any point
 * — turning private mode back off must not
 * resurrect the private pages sitting in the
 * stack. When the error page is showing, the
 * failed address is saved instead of the
 * stack: the error HTML itself does not
 * survive a save/restore round trip, and
 * retrying the address is what Joe would do
 * with the Center key anyway.
 */
object BrowserSavedState {
    /** What recreation should do with a saved state. */
    enum class RestoreAction {
        /** No usable saved state: load the opening link as usual. */
        LOAD_START,

        /** The error page was showing: retry its failed address. */
        RETRY_ERROR,

        /** A saved back-forward stack exists: restore it. */
        RESTORE_STACK,

        /** The WebView stack exceeded the size cap: reload the saved current page URL. */
        LOAD_FALLBACK_URL,
    }

    /**
     * Maximum serialized Parcel size (in bytes)
     * allowed for a saved WebView state bundle.
     * Staying well under Android's 1 MB Binder
     * transaction buffer avoids
     * TransactionTooLargeException and limits
     * system_server memory retention on low-RAM
     * Go devices.
     */
    const val MAX_WEBVIEW_STATE_BYTES = 128 * 1024

    /**
     * Whether a serialized WebView state bundle
     * fits within [MAX_WEBVIEW_STATE_BYTES].
     */
    fun isWebViewStateWithinLimit(sizeBytes: Int): Boolean = sizeBytes in 0..MAX_WEBVIEW_STATE_BYTES

    /**
     * Whether this session may save its stack
     * at all: never a mini app, and never a
     * session where private mode was used,
     * even if it is off again by save time.
     */
    fun shouldSave(
        miniAppSession: Boolean,
        privateModeUsed: Boolean,
    ): Boolean = !miniAppSession && !privateModeUsed

    /**
     * What to do on recreation. A mini-app
     * session loads its opening link even if
     * a state somehow exists (it never saves
     * one); a saved failed address wins over
     * a saved stack, because the two are
     * never saved together and the retry is
     * the more useful of the two. When no
     * stack was saved (for example because it
     * exceeded [MAX_WEBVIEW_STATE_BYTES]), a
     * safe fallback URL reloads the current
     * page instead of resetting to the opening
     * link.
     */
    fun restoreAction(
        miniAppSession: Boolean,
        hasWebViewState: Boolean,
        savedErrorUrl: String?,
        savedFallbackUrl: String? = null,
    ): RestoreAction =
        when {
            miniAppSession -> RestoreAction.LOAD_START
            isRetryableErrorUrl(savedErrorUrl) -> RestoreAction.RETRY_ERROR
            hasWebViewState -> RestoreAction.RESTORE_STACK
            isRetryableErrorUrl(savedFallbackUrl) -> RestoreAction.LOAD_FALLBACK_URL
            else -> RestoreAction.LOAD_START
        }

    /**
     * Whether a saved failed address is safe
     * to retry: only a plain http/https
     * address, the only schemes the browser
     * loads in-page, with nothing that could
     * smuggle a second meaning into the load
     * (whitespace or control characters) and
     * a sane length.
     */
    fun isRetryableErrorUrl(url: String?): Boolean {
        if (url.isNullOrEmpty() || url.length > MAX_ERROR_URL_LENGTH) return false
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        return url.none { it.isWhitespace() || it.isISOControl() }
    }

    private const val MAX_ERROR_URL_LENGTH = 2048
}
