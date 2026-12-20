// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FontSizePolicyTest {
    @Test
    fun unknownIdFallsBackToNormal() {
        assertEquals(FontSizePolicy.NORMAL, FontSizePolicy.byId(null))
        assertEquals(FontSizePolicy.NORMAL, FontSizePolicy.byId("huge"))
        assertEquals(FontSizePolicy.LARGE, FontSizePolicy.byId("large"))
    }

    @Test
    fun cycleWrapsThroughAllOptions() {
        assertEquals(FontSizePolicy.NORMAL, FontSizePolicy.next("small"))
        assertEquals(FontSizePolicy.LARGE, FontSizePolicy.next("normal"))
        assertEquals(FontSizePolicy.EXTRA_LARGE, FontSizePolicy.next("large"))
        assertEquals(FontSizePolicy.SMALL, FontSizePolicy.next("extra_large"))
        assertEquals(FontSizePolicy.LARGE, FontSizePolicy.next("bogus"))
    }

    @Test
    fun labelsCarryPercent() {
        assertEquals("Small (85%)", FontSizePolicy.labelFor("small"))
        assertEquals("Normal (100%)", FontSizePolicy.labelFor("normal"))
        assertEquals("Large (115%)", FontSizePolicy.labelFor("large"))
        assertEquals("Extra Large (130%)", FontSizePolicy.labelFor("extra_large"))
        assertEquals("Normal (100%)", FontSizePolicy.labelFor(null))
    }

    @Test
    fun effectiveScaleMultipliesSystemAndClamps() {
        assertEquals(2.0f, FontSizePolicy.MAX_EFFECTIVE_SCALE, 0.001f)
        assertEquals(1.0f, FontSizePolicy.effectiveScale(1.0f, "normal"), 0.001f)
        assertEquals(1.15f, FontSizePolicy.effectiveScale(1.0f, "large"), 0.001f)
        assertEquals(1.38f, FontSizePolicy.effectiveScale(1.2f, "large"), 0.001f)
        assertEquals(1.95f, FontSizePolicy.effectiveScale(1.5f, "extra_large"), 0.001f)
        assertEquals(2.0f, FontSizePolicy.effectiveScale(2.0f, "normal"), 0.001f)
        assertEquals(
            FontSizePolicy.MAX_EFFECTIVE_SCALE,
            FontSizePolicy.effectiveScale(2.0f, "extra_large"),
            0.001f,
        )
        assertEquals(
            FontSizePolicy.MIN_EFFECTIVE_SCALE,
            FontSizePolicy.effectiveScale(0.85f, "small"),
            0.001f,
        )
    }

    @Test
    fun brokenSystemScaleTreatedAsOne() {
        assertEquals(1.3f, FontSizePolicy.effectiveScale(0f, "extra_large"), 0.001f)
        assertEquals(0.85f, FontSizePolicy.effectiveScale(Float.NaN, "small"), 0.001f)
    }
}
