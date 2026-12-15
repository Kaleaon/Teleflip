package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserTranslateTest {
    @Test
    fun testHostFoldsIntoProxySubdomain() {
        assertEquals(
            "https://en-wikipedia-org.translate.goog/wiki/Cat?_x_tr_sl=auto&_x_tr_tl=en&_x_tr_hl=en",
            BrowserTranslate.translatedUrl("https://en.wikipedia.org/wiki/Cat"),
        )
        assertEquals(
            "https://example-com.translate.goog/?_x_tr_sl=auto&_x_tr_tl=en&_x_tr_hl=en",
            BrowserTranslate.translatedUrl("http://example.com"),
        )
    }

    @Test
    fun testExistingDashesDoubleAndQueryAndFragmentSurvive() {
        assertEquals(
            "https://my--site-example-com.translate.goog/a?b=1&_x_tr_sl=auto&_x_tr_tl=en&_x_tr_hl=en#top",
            BrowserTranslate.translatedUrl("https://my-site.example.com/a?b=1#top"),
        )
    }

    @Test
    fun testNonTranslatablePagesReturnNull() {
        assertNull(BrowserTranslate.translatedUrl(null))
        assertNull(BrowserTranslate.translatedUrl(""))
        assertNull(BrowserTranslate.translatedUrl("about:blank"))
        assertNull(BrowserTranslate.translatedUrl("https://"))
        assertNull(BrowserTranslate.translatedUrl("example.com/page"))
        assertNull(BrowserTranslate.translatedUrl("https://example.com:8443/page"))
        assertNull(BrowserTranslate.translatedUrl("https://en-wikipedia-org.translate.goog/wiki/Cat"))
    }
}
