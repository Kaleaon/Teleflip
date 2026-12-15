package com.teleflip.app.browser

/**
 * DOM-storage rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * DOM storage (localStorage/sessionStorage) is where
 * modern sites keep sign-in tokens, drafts, and app
 * state on the phone, so the choice defaults on — the
 * behaviour TeleFlip has always shipped. Turning it off
 * is a privacy lever for browsing that should leave no
 * site data behind, at the cost of some sites breaking.
 * A mini-app session always enables it whatever the
 * stored choice says: mini apps expect their storage,
 * and the browser's privacy choice must not break them.
 */
object BrowserDomStorage {
    /** Whether DOM storage is actually enabled. */
    fun effective(
        storedEnabled: Boolean,
        allowDomStorageToggle: Boolean,
    ): Boolean = !allowDomStorageToggle || storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "💾 DOM storage: on" else "💾 DOM storage: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "DOM storage on — sites can store data on the phone"
        } else {
            "DOM storage off — sites cannot store data; some may break"
        }
}
