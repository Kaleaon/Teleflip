// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Theme palettes (1.1.0 scope, Joe-reported 1.0.7 bug (f), Dec 3
 * 2026): the picker offers TeleFlip Dark (the current look),
 * TeleFlip Light, and the Linkpoint Ktheme transcriptions
 * (LCARS TNG / LCARS Blue / Metro Zune / Metro Magenta). The
 * default must paint exactly what the phone paints today, and
 * every palette must stay readable — opaque colors, text that
 * stands off its background.
 */
class ThemePaletteTest {
    /** Every color token of a palette, for the structural checks. */
    private fun colorsOf(palette: ThemePalettes.Palette): List<Int> =
        listOf(
            palette.background,
            palette.card,
            palette.cardFocused,
            palette.focusHighlight,
            palette.focusHighlightGold,
            palette.accent,
            palette.accentDark,
            palette.outboundBubble,
            palette.inboundBubble,
            palette.textPrimary,
            palette.textSecondary,
            palette.textHint,
            palette.textAccent,
            palette.textError,
            palette.softkeyBackground,
            palette.softkeyText,
            palette.softkeyCenter,
            palette.softkeyDivider,
            palette.badgeUnread,
            palette.badgeUnreadText,
            palette.online,
            palette.offline,
            palette.recordBannerBg,
            palette.slowModeBannerBg,
        )

    @Test
    fun defaultIsTeleflipDarkAndMatchesColorsXml() {
        val dark = ThemePalettes.DEFAULT
        assertEquals(ThemePalettes.TELEFLIP_DARK, dark)
        assertEquals("teleflip-dark", dark.id)
        assertTrue(dark.isDark)
        // Verbatim from res/values/colors.xml — picking the default
        // must change nothing on screen.
        assertEquals(0xFF12161D.toInt(), dark.background)
        assertEquals(0xFF1C222D.toInt(), dark.card)
        assertEquals(0xFF5B78A5.toInt(), dark.cardFocused)
        assertEquals(0xFF00D2FF.toInt(), dark.focusHighlight)
        assertEquals(0xFFFFC837.toInt(), dark.focusHighlightGold)
        assertEquals(0xFF1A6C99.toInt(), dark.accent)
        assertEquals(0xFF061A28.toInt(), dark.accentDark)
        assertEquals(0xFF1E3A5F.toInt(), dark.outboundBubble)
        assertEquals(0xFF242D3D.toInt(), dark.inboundBubble)
        assertEquals(0xFFF5F7FA.toInt(), dark.textPrimary)
        assertEquals(0xFF98A8BA.toInt(), dark.textSecondary)
        assertEquals(0xFF8A9BAE.toInt(), dark.textHint)
        assertEquals(0xFF00D2FF.toInt(), dark.textAccent)
        assertEquals(0xFFFF5252.toInt(), dark.textError)
        assertEquals(0xFF0D1117.toInt(), dark.softkeyBackground)
        assertEquals(0xFFFFFFFF.toInt(), dark.softkeyText)
        assertEquals(0xFFFFC837.toInt(), dark.softkeyCenter)
        assertEquals(0xFF263040.toInt(), dark.softkeyDivider)
        assertEquals(0xFF24A1DE.toInt(), dark.badgeUnread)
        assertEquals(0xFF0D1117.toInt(), dark.badgeUnreadText)
        assertEquals(0xFF4CAF50.toInt(), dark.online)
        assertEquals(0xFF8B95A1.toInt(), dark.offline)
        assertEquals(0xFF2E1111.toInt(), dark.recordBannerBg)
        assertEquals(0xFF1E2A38.toInt(), dark.slowModeBannerBg)
    }

    @Test
    fun allPalettesHaveUniqueIdsAndNames() {
        val all = ThemePalettes.ALL
        assertEquals(6, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.displayName }.toSet().size)
        assertEquals("teleflip-dark", all.first().id)
    }

    @Test
    fun byIdResolvesEveryKnownId() {
        for (palette in ThemePalettes.ALL) {
            assertEquals(palette, ThemePalettes.byId(palette.id))
        }
    }

    @Test
    fun byIdUnknownFallsBackToDefault() {
        assertEquals(ThemePalettes.DEFAULT, ThemePalettes.byId("no-such-theme"))
        assertEquals(ThemePalettes.DEFAULT, ThemePalettes.byId(""))
    }

    @Test
    fun everyPaletteIsFullyOpaque() {
        for (palette in ThemePalettes.ALL) {
            for (color in colorsOf(palette)) {
                assertEquals(
                    "opaque color expected in ${palette.id}",
                    0xFF000000.toInt(),
                    color and 0xFF000000.toInt(),
                )
            }
        }
    }

    @Test
    fun textStandsOffBackgroundAndCard() {
        for (palette in ThemePalettes.ALL) {
            assertNotEquals("${palette.id}: text on background", palette.background, palette.textPrimary)
            assertNotEquals("${palette.id}: text on card", palette.card, palette.textPrimary)
            assertNotEquals("${palette.id}: accent on background", palette.background, palette.accent)
        }
    }

    @Test
    fun lightPaletteIsOnlyLightOne() {
        val light = ThemePalettes.ALL.filter { !it.isDark }
        assertEquals(listOf(ThemePalettes.TELEFLIP_LIGHT), light)
        assertFalse(ThemePalettes.TELEFLIP_LIGHT.isDark)
        assertEquals(0xFFF5F7FA.toInt(), ThemePalettes.TELEFLIP_LIGHT.background)
        assertEquals(0xFF12161D.toInt(), ThemePalettes.TELEFLIP_LIGHT.textPrimary)
    }

    @Test
    fun kthemeTranscriptionsCarryTheirAnchorTokens() {
        // LCARS TNG: Okuda orange primary on pure black (lcars-tng.json).
        assertEquals(0xFF000000.toInt(), ThemePalettes.LCARS_TNG.background)
        assertEquals(0xFFFF9900.toInt(), ThemePalettes.LCARS_TNG.accent)
        assertEquals(0xFFFFCC99.toInt(), ThemePalettes.LCARS_TNG.textPrimary)
        // LCARS Blue: deep-violet black field, blue primary (lcars-blue.json).
        assertEquals(0xFF0C0814.toInt(), ThemePalettes.LCARS_BLUE.background)
        assertEquals(0xFF5599FF.toInt(), ThemePalettes.LCARS_BLUE.accent)
        // Metro Zune: WP7 orange #F09609 on black (metro-zune.json).
        assertEquals(0xFF000000.toInt(), ThemePalettes.METRO_ZUNE.background)
        assertEquals(0xFFF09609.toInt(), ThemePalettes.METRO_ZUNE.accent)
        // Metro Magenta: ruby primary on black (metro-magenta.json).
        assertEquals(0xFF000000.toInt(), ThemePalettes.METRO_MAGENTA.background)
        assertEquals(0xFFE0115F.toInt(), ThemePalettes.METRO_MAGENTA.accent)
    }

    @Test
    fun labelForReturnsDisplayNameAndFallsBack() {
        assertEquals("LCARS — TNG", ThemePalettes.labelFor("lcars-tng"))
        assertEquals("Metro — Zune", ThemePalettes.labelFor("metro-zune"))
        assertEquals("TeleFlip Dark", ThemePalettes.labelFor("no-such-theme"))
    }

    @Test
    fun nextStepsForwardAndWraps() {
        val all = ThemePalettes.ALL
        for (i in all.indices) {
            assertEquals(all[(i + 1) % all.size], ThemePalettes.next(all[i].id))
        }
        assertEquals(all.first(), ThemePalettes.next(all.last().id))
    }

    @Test
    fun nextUnknownStepsFromDefault() {
        assertEquals(ThemePalettes.TELEFLIP_LIGHT, ThemePalettes.next("no-such-theme"))
        assertEquals(ThemePalettes.TELEFLIP_LIGHT, ThemePalettes.next(""))
    }

    @Test
    fun fullCycleReturnsToStart() {
        var current = ThemePalettes.DEFAULT
        repeat(ThemePalettes.ALL.size) { current = ThemePalettes.next(current.id) }
        assertEquals(ThemePalettes.DEFAULT, current)
    }

    @Test
    fun prefKeyIsStable() {
        assertEquals("pref_theme_palette", ThemePalettes.PREF_KEY)
    }
}
