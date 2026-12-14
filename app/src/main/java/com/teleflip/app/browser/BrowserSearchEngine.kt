package com.teleflip.app.browser

/**
 * Search engines the address bar can send bare search text to
 * (Via-browser parity: search-engine choice). DuckDuckGo stays
 * the default — it was the hardcoded engine before this choice
 * existed, so existing installs see no change until Joe picks
 * another in the browser menu. The stored [id] is stable;
 * unknown or missing ids fall back to the default.
 */
enum class BrowserSearchEngine(
    val id: String,
    val label: String,
    val searchBase: String,
) {
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    BING("bing", "Bing", "https://www.bing.com/search?q="),
    BRAVE("brave", "Brave", "https://search.brave.com/search?q="),
    ;

    companion object {
        val DEFAULT: BrowserSearchEngine = DUCKDUCKGO

        fun fromId(id: String?): BrowserSearchEngine = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
