package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkRouterTest {
    @Test
    fun testHttpLinkWithWebViewGoesInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("http://example.com", true))
    }

    @Test
    fun testHttpsLinkWithWebViewGoesInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://example.com/some/page", true))
    }

    @Test
    fun testHttpsLinkWithoutWebViewGoesExternal() {
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("https://example.com", false))
    }

    @Test
    fun testHttpLinkWithoutWebViewGoesExternal() {
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("http://example.com", false))
    }

    @Test
    fun testUppercaseSchemeAndHostRouteInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("HTTPS://EXAMPLE.COM/Path", true))
    }

    @Test
    fun testTelegramMeHostsAreInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://t.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://telegram.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("http://www.t.me/joinchat/abc", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://www.telegram.me/someuser", false))
    }

    @Test
    fun testTelegramMeHostIsInternalEvenWithoutWebView() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://t.me/someuser", false))
    }

    @Test
    fun testUppercaseTelegramHostIsInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("HTTPS://T.ME/someuser", true))
    }

    @Test
    fun testTgSchemeIsInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("tg://resolve?domain=someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("tg://join?invite=abc", false))
    }

    @Test
    fun testOtherSchemesAreUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("ftp://example.com/file", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("mailto:someone@example.com", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("tel:+1234567890", true))
    }

    @Test
    fun testEmptyAndGarbageAreUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("   ", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("not a url", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("localhost", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("localhost:8080/app", true))
    }

    @Test
    fun testSchemelessTelegramLinksAreInternal() {
        // The form Telegram linkifies in messages and the form a keypad
        // user types into "Open a Telegram link": no https:// prefix.
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("t.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("t.me/linkpoint_releases", false))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("telegram.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("www.t.me/joinchat/abc", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("T.ME/SomeUser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("t.me", true))
    }

    @Test
    fun testSchemelessExternalDomainsRouteToBrowser() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("example.com", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("example.com", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("youtube.com/watch?v=dQw4w9WgXcQ", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("youtube.com/watch?v=dQw4w9WgXcQ", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("youtu.be/dQw4w9WgXcQ", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("youtu.be/dQw4w9WgXcQ", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("reddit.com/r/kotlin", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("reddit.com/r/kotlin", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("example.com:8080/path?q=1#frag", true))
    }

    @Test
    fun testSchemelessLookalikeTelegramHostsRouteToBrowserNotInternal() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("t.me.evil.com/x", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("t.me.evil.com/x", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("nottelegram.me/x", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("nottelegram.me/x", false))
    }

    @Test
    fun testLookalikeTelegramHostIsNotInternal() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://t.me.example.com/x", true))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://nottelegram.me/x", true))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://t.me:pass@evil.com/x", true))
    }

    @Test
    fun testNormalizeUrlValidInputs() {
        assertEquals("https://example.com", LinkRouter.normalizeUrl("example.com"))
        assertEquals("https://example.com", LinkRouter.normalizeUrl("  example.com  "))
        assertEquals("https://youtube.com/watch?v=abc", LinkRouter.normalizeUrl("youtube.com/watch?v=abc"))
        assertEquals("https://youtu.be/abc", LinkRouter.normalizeUrl("youtu.be/abc"))
        assertEquals("https://reddit.com/r/android", LinkRouter.normalizeUrl("reddit.com/r/android"))
        assertEquals("https://t.me/someuser", LinkRouter.normalizeUrl("t.me/someuser"))
        assertEquals("https://example.com:8443/path", LinkRouter.normalizeUrl("example.com:8443/path"))
        assertEquals("https://example.com/?next=https://other.com", LinkRouter.normalizeUrl("example.com/?next=https://other.com"))
        assertEquals("http://example.com/page", LinkRouter.normalizeUrl("http://example.com/page"))
        assertEquals("https://example.com/page", LinkRouter.normalizeUrl("https://example.com/page"))
        assertEquals("tg://resolve?domain=someuser", LinkRouter.normalizeUrl("tg://resolve?domain=someuser"))
    }

    @Test
    fun testNormalizeUrlRejectsBlockedSchemes() {
        val blocked =
            listOf(
                "javascript:alert(1.0)",
                "javascript://alert(1)",
                "file:///etc/passwd",
                "file:/etc/passwd",
                "data:text/html,a.b",
                "mailto:someone@example.com",
                "tel:+1234567890",
                "ftp://example.com/file",
                "content://com.example/item",
                "://example.com",
                "https://",
                "https:///only-path",
            )
        for (url in blocked) {
            assertNull("Expected null for $url", LinkRouter.normalizeUrl(url))
            assertEquals("Expected Unsupported for $url", LinkDestination.Unsupported, LinkRouter.route(url, true))
        }
    }

    @Test
    fun testNormalizeUrlRejectsWhitespaceAndControlCharacters() {
        val invalid =
            listOf(
                "",
                "   ",
                "example.com/with space",
                "https://example.com/with space",
                "example.com/a\tb",
                "example.com/a\nb",
                "example.com\r\n",
                "\u0000example.com",
                "example.com/\u0000",
                "example.com/\u007F",
            )
        for (url in invalid) {
            assertNull("Expected null for $url", LinkRouter.normalizeUrl(url))
            assertEquals("Expected Unsupported for $url", LinkDestination.Unsupported, LinkRouter.route(url, true))
        }
    }

    @Test
    fun testNormalizeUrlRejectsUserinfoIpLiteralsAndMalformedDomains() {
        val invalid =
            listOf(
                "t.me@evil.com/x",
                "user:pass@example.com/x",
                "127.0.0.1/admin",
                "192.168.1.1:8080/login",
                "[::1]/x",
                "[2001:db8::1]:8080/x",
                "localhost",
                "localhost:8080",
                ".example.com",
                "example.com.",
                "example..com",
                "-example.com",
                "example-.com",
                "example.123",
                "example.c",
                "example.com:",
                "example.com:0",
                "example.com:65536",
                "example.com:abc",
                "example.com:80:80",
                "//example.com",
            )
        for (url in invalid) {
            assertNull("Expected null for $url", LinkRouter.normalizeUrl(url))
            assertEquals("Expected Unsupported for $url", LinkDestination.Unsupported, LinkRouter.route(url, true))
        }
    }

    @Test
    fun testDangerousSchemesStayUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("intent://scan/#Intent;scheme=zxing;end", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("file:///sdcard/secret.txt", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("javascript:alert(1)", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("data:text/html,<h1>hi</h1>", true))
    }

    @Test
    fun testNativeAppWebUrlsRouteToBrowserFallbackDestinations() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://www.youtube.com/watch?v=abc", true))
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("https://www.youtube.com/watch?v=abc", false))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://www.reddit.com/r/android", true))
    }

    @Test
    fun testLinkRoutingModeFromIdFallsBackToInAppBrowser() {
        assertEquals(LinkRoutingMode.IN_APP_BROWSER, LinkRoutingMode.DEFAULT)
        assertEquals(LinkRoutingMode.IN_APP_BROWSER, LinkRoutingMode.fromId(null))
        assertEquals(LinkRoutingMode.IN_APP_BROWSER, LinkRoutingMode.fromId("unknown"))
        assertEquals(LinkRoutingMode.NATIVE_APPS_FIRST, LinkRoutingMode.fromId("native_first"))
        assertEquals(LinkRoutingMode.EXTERNAL_BROWSER, LinkRoutingMode.fromId("external_browser"))
    }

    @Test
    fun testNativeAppsFirstRoutesHttpAndHttpsToNativeAppOrInAppWhenWebViewAvailable() {
        assertEquals(
            LinkDestination.NativeAppOrInAppBrowser,
            LinkRouter.route("https://youtube.com/watch?v=123", true, LinkRoutingMode.NATIVE_APPS_FIRST),
        )
        assertEquals(
            LinkDestination.NativeAppOrInAppBrowser,
            LinkRouter.route("http://maps.example.com/place", true, LinkRoutingMode.NATIVE_APPS_FIRST),
        )
        assertEquals(
            LinkDestination.ExternalBrowser,
            LinkRouter.route("https://youtube.com/watch?v=123", false, LinkRoutingMode.NATIVE_APPS_FIRST),
        )
    }

    @Test
    fun testExternalBrowserModeRoutesHttpAndHttpsExternallyEvenWithWebView() {
        assertEquals(
            LinkDestination.ExternalBrowser,
            LinkRouter.route("https://example.com/article", true, LinkRoutingMode.EXTERNAL_BROWSER),
        )
        assertEquals(
            LinkDestination.ExternalBrowser,
            LinkRouter.route("http://example.com", true, LinkRoutingMode.EXTERNAL_BROWSER),
        )
    }

    @Test
    fun testTelegramLinksStayInternalAcrossAllLinkRoutingModes() {
        for (mode in LinkRoutingMode.values()) {
            assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://t.me/someuser", true, mode))
            assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://telegram.me/channel", true, mode))
            assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("t.me/someuser", true, mode))
            assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("tg://resolve?domain=someuser", true, mode))
        }
    }

    @Test
    fun testBlockedSchemesStayUnsupportedAcrossAllModes() {
        val blocked = listOf("file:///etc/passwd", "javascript:alert(1)", "data:text/html,hi", "intent://scan/#Intent;end")
        for (mode in LinkRoutingMode.values()) {
            for (url in blocked) {
                assertEquals(LinkDestination.Unsupported, LinkRouter.route(url, true, mode))
            }
        }
    }
}
