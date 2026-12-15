package com.teleflip.app.browser

import java.net.URI

/**
 * Night mode (Via-browser parity), kept pure so the script
 * and page rules are unit-testable without a WebView.
 *
 * There is no force-dark without AndroidX WebKit, which
 * this app does not carry, so night mode is one injected
 * style element: the whole page is inverted and hue-rotated
 * back, and photos/video/canvas are inverted a second time
 * so they keep their real colors. The script is idempotent
 * — applying it twice replaces the same element instead of
 * stacking filters — and turning night mode off removes
 * that element, leaving the page exactly as it was.
 *
 * Only a real web page qualifies: http/https with a host.
 * View-source, about:/data:/file: pages, and blank or
 * unparseable addresses are left alone.
 */
object BrowserNightMode {
    private const val STYLE_ID = "teleflip-night-mode"

    /** Whether night mode may be applied to a page at [url]. */
    fun appliesTo(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val uri =
            try {
                URI(trimmed)
            } catch (_: Exception) {
                return false
            }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        return !uri.host.isNullOrBlank()
    }

    /**
     * The script that turns night mode on or off in the
     * current page. Safe to run repeatedly in either state.
     */
    fun scriptFor(enabled: Boolean): String =
        if (enabled) {
            "(function(){var old=document.getElementById('$STYLE_ID');" +
                "if(old){old.remove();}" +
                "var s=document.createElement('style');s.id='$STYLE_ID';" +
                "s.textContent='html{filter:invert(1) hue-rotate(180deg);" +
                "background:#111!important}' +" +
                "'img,video,canvas,picture{filter:invert(1) hue-rotate(180deg)}';" +
                "document.documentElement.appendChild(s);})()"
        } else {
            "(function(){var old=document.getElementById('$STYLE_ID');" +
                "if(old){old.remove();}})()"
        }
}
