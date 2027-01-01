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
    fun cycleWrapsOffOnSystemAuto() {
        assertEquals(NightModePolicy.ON, NightModePolicy.next("off"))
        assertEquals(NightModePolicy.SYSTEM, NightModePolicy.next("on"))
        assertEquals(NightModePolicy.AUTO, NightModePolicy.next("system"))
        assertEquals(NightModePolicy.OFF, NightModePolicy.next("auto"))
        assertEquals(NightModePolicy.ON, NightModePolicy.next("bogus"))
    }

    @Test
    fun autoLabelNamesTheWindow() {
        assertEquals("On", NightModePolicy.labelFor("on"))
        assertEquals("System Default", NightModePolicy.labelFor("system"))
        assertEquals("Auto (dark 8 PM-7 AM)", NightModePolicy.labelFor("auto"))
        assertEquals("Auto (dark 10 PM-6 AM)", NightModePolicy.labelFor("auto", startHour = 22, endHour = 6))
        assertEquals("Auto (dark 12 AM-12 PM)", NightModePolicy.labelFor("auto", startHour = 0, endHour = 12))
    }

    @Test
    fun formatHourFormatsAllBoundariesAndNormalizes() {
        assertEquals("12 AM", NightModePolicy.formatHour(0))
        assertEquals("1 AM", NightModePolicy.formatHour(1))
        assertEquals("11 AM", NightModePolicy.formatHour(11))
        assertEquals("12 PM", NightModePolicy.formatHour(12))
        assertEquals("1 PM", NightModePolicy.formatHour(13))
        assertEquals("11 PM", NightModePolicy.formatHour(23))
        assertEquals("12 AM", NightModePolicy.formatHour(24))
        assertEquals("11 PM", NightModePolicy.formatHour(-1))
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
    fun customOvernightWindowBoundaries() {
        assertFalse(NightModePolicy.isNightHour(21, startHour = 22, endHour = 6))
        assertTrue(NightModePolicy.isNightHour(22, startHour = 22, endHour = 6))
        assertTrue(NightModePolicy.isNightHour(2, startHour = 22, endHour = 6))
        assertTrue(NightModePolicy.isNightHour(5, startHour = 22, endHour = 6))
        assertFalse(NightModePolicy.isNightHour(6, startHour = 22, endHour = 6))
    }

    @Test
    fun customSameDayWindowBoundaries() {
        assertFalse(NightModePolicy.isNightHour(8, startHour = 9, endHour = 17))
        assertTrue(NightModePolicy.isNightHour(9, startHour = 9, endHour = 17))
        assertTrue(NightModePolicy.isNightHour(12, startHour = 9, endHour = 17))
        assertTrue(NightModePolicy.isNightHour(16, startHour = 9, endHour = 17))
        assertFalse(NightModePolicy.isNightHour(17, startHour = 9, endHour = 17))
        assertFalse(NightModePolicy.isNightHour(23, startHour = 9, endHour = 17))
    }

    @Test
    fun equalStartAndEndHoursNeverForceDark() {
        for (hour in 0..23) {
            assertFalse("hour $hour", NightModePolicy.isNightHour(hour, startHour = 20, endHour = 20))
            assertFalse("hour $hour", NightModePolicy.forcesDark("auto", hour, startHour = 8, endHour = 8))
        }
    }

    @Test
    fun systemModeFollowsSystemDarkFlag() {
        val light = ThemePalettes.TELEFLIP_LIGHT.id
        val dark = ThemePalettes.TELEFLIP_DARK.id
        for (hour in 0..23) {
            assertTrue("hour $hour", NightModePolicy.forcesDark("system", hour, systemDark = true))
            assertFalse("hour $hour", NightModePolicy.forcesDark("system", hour, systemDark = false))
        }
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "system", 12, systemDark = true))
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "system", 22, systemDark = false))
        for (palette in ThemePalettes.ALL.filter { it.isDark }) {
            assertEquals(
                palette.id,
                NightModePolicy.effectivePaletteId(palette.id, "system", 12, systemDark = true),
            )
            assertEquals(
                palette.id,
                NightModePolicy.effectivePaletteId(palette.id, "system", 12, systemDark = false),
            )
        }
    }

    @Test
    fun customScheduleDrivesEffectivePaletteId() {
        val light = ThemePalettes.TELEFLIP_LIGHT.id
        val dark = ThemePalettes.TELEFLIP_DARK.id
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "auto", 21, startHour = 22, endHour = 6))
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "auto", 22, startHour = 22, endHour = 6))
        assertEquals(dark, NightModePolicy.effectivePaletteId(light, "auto", 10, startHour = 9, endHour = 17))
        assertEquals(light, NightModePolicy.effectivePaletteId(light, "auto", 10, startHour = 10, endHour = 10))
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
