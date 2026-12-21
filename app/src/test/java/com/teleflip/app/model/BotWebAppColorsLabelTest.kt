package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotWebAppColorsLabelTest {
    @Test
    fun botWithCustomColorsShowsSuffixAndSpokenForm() {
        assertEquals(" · custom bot web app colors", BotWebAppColorsLabel.metaSuffix(true))
        assertEquals("custom bot web app colors", BotWebAppColorsLabel.contentDescription(true))
        val info = TdApi.BotInfo()
        info.webAppBackgroundLightColor = -1
        info.webAppBackgroundDarkColor = -1
        info.webAppHeaderLightColor = -1
        info.webAppHeaderDarkColor = 0
        assertTrue(BotWebAppColorsLabel.hasCustomColors(info))
    }

    @Test
    fun unknownOrAllDefaultsRendersNothing() {
        assertNull(BotWebAppColorsLabel.metaSuffix(false))
        assertNull(BotWebAppColorsLabel.contentDescription(false))
        assertFalse(BotWebAppColorsLabel.hasCustomColors(null))
        val info = TdApi.BotInfo()
        info.webAppBackgroundLightColor = -1
        info.webAppBackgroundDarkColor = -1
        info.webAppHeaderLightColor = -1
        info.webAppHeaderDarkColor = -1
        assertFalse(BotWebAppColorsLabel.hasCustomColors(info))
    }
}
