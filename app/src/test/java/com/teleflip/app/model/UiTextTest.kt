package com.teleflip.app.model

import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Test

class UiTextTest {
    @Test
    fun dynamicResolvesLiteralValue() {
        assertEquals("TeleFlip", UiText.of("TeleFlip").resolveForTest())
    }

    @Test
    fun stringResourceResolvesFromXml() {
        assertEquals("TeleFlip", UiText.resource(R.string.app_name).resolveForTest())
        assertEquals(
            "Link 2 of 5",
            UiText.resource(R.string.browser_link_position, 2, 5).resolveForTest(),
        )
    }

    @Test
    fun joinedAndNestedArgsResolveRecursively() {
        val nested =
            UiText.resource(
                R.string.browser_link_mode_entry,
                UiText.resource(R.string.browser_title_default),
                UiText.of("example.com"),
            )
        assertEquals("Browser, example.com", nested.resolveForTest())

        val joined =
            UiText.joined(
                parts = listOf(UiText.resource(R.string.app_name), UiText.of("v1")),
                separator = UiText.of(" · "),
            )
        assertEquals("TeleFlip · v1", joined.resolveForTest())
    }
}
