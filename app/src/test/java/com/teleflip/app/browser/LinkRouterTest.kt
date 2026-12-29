package com.teleflip.app.browser

import org.junit.Assert.assertEquals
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
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("not a url", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("example.com", true))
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
    fun testSchemelessNonTelegramHostsStayUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("t.me.evil.com/x", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("nottelegram.me/x", true))
    }

    @Test
    fun testLookalikeTelegramHostIsNotInternal() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://t.me.example.com/x", true))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://nottelegram.me/x", true))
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
