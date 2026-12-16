// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Night mode (parity §3.2): Off keeps today's manual palette, On
 * forces dark without swapping one dark palette for another, Auto
 * forces dark only inside the 20:00-06:59 window, and unknown
 * stored ids fall back to Off so a stale preference can never
 * repaint the UI on its own.
 */
class NightModePolicyTest {
    @Test
    fun unknownModeFallsBackToOff() {
        assertEquals(NightModePolicy.OFF, NightModePolicy.byId(null))
        assertEquals(NightModePolicy.OFF, NightModePolicy.byId(""))
        assertEquals(NightModePolicy.OFF, NightModePolicy.byId("sunset"))
        assertEquals("Off", NightModePolicy.labelFor(null))
    }

    @Test
    fun cycleWrapsOffOnAuto() {
        assertEquals(NightModePolicy.ON, NightModePolicy.next("off"))
        assertEquals(NightModePolicy.AUTO, NightModePolicy.next("on"))
        assertEquals(NightModePolicy.OFF, NightModePolicy.next("auto"))
        assertEquals(NightModePolicy.ON, NightModePolicy.next("bogus"))
    }

    @Test
    fun autoLabelNamesTheWindow() {
        assertEquals("On", NightModePolicy.labelFor("on"))
        assertEquals("Auto (dark 8 PM-7 AM)", NightModePolicy.labelFor("auto"))
    }

    @Test
    fun nightWindowBoundaries() {
        assertFalse(NightModePolicy.isNightHour(19))
        assertTrue(NightModePolicy.isNightHour(20))
        assertTrue(NightModePolicy.isNightHour(23))
        assertTrue(NightModePolicy.isNightHour(0))
        assertTrue(NightModePolicy.isNightHour(6))
        assertFalse(NightModePolicy.isNightHour(7))
        assertFalse(NightModePolicy.isNightHour(12))
    }

    @Test
    fun offNeverForcesDark() {
        for (hour in 0..23) {
            assertFalse("hour $hour", NightModePolicy.forcesDark("off", hour))
            assertFalse("hour $hour", NightModePolicy.forcesDark(null, hour))
        }
    }

    @Test
    fun onForcesDarkAtEveryHour() {
        for (hour in 0..23) {
            assertTrue("hour $hour", NightModePolicy.forcesDark("on", hour))
        }
    }

    @Test
    fun lightPaletteDarkensOnlyWhenForced() {
        val light = ThemePalettes.TELEFLIP_LIGHT.id
        val dark = ThemePalettes.TELEFLIP_DARK.id
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "off", 22))
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "on", 12))
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "auto", 12))
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "auto", 22))
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "auto", 3))
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "auto", 7))
    }

    @Test
    fun darkPaletteIsNeverSwappedForAnotherDark() {
        for (palette in ThemePalettes.ALL.filter { it.isDark }) {
            assertEquals(
                palette.id,
                NightModePolicy.effectivePaletteId(palette.id, "on", 12),
            )
            assertEquals(
                palette.id,
                NightModePolicy.effectivePaletteId(palette.id, "auto", 22),
            )
        }
    }

    @Test
    fun unknownPaletteResolvesToDefaultDark() {
        assertEquals(
            ThemePalettes.DEFAULT.id,
            NightModePolicy.effectivePaletteId("no-such-theme", "off", 12),
        )
    }
}
