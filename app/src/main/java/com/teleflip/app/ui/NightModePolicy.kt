// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * Night mode (parity §3.2, Dec 16 2026): the palettes existed with
 * no night-mode setting or schedule. This pure core adds the mode
 * the Settings cycle stores — Off / On / Auto — and resolves which
 * palette actually paints, without ever rewriting the stored manual
 * palette choice: turning night mode back Off restores exactly the
 * palette Joe picked.
 *
 * Semantics: Off paints the manual palette as before. On forces a
 * dark palette — a light manual choice paints as TeleFlip Dark,
 * while an already-dark choice (LCARS, Metro, TeleFlip Dark) is
 * respected as-is. Auto does the same forcing only inside the night
 * window (20:00-06:59 local); in the day the manual palette paints,
 * so a light daytime theme darkens itself at night and comes back
 * in the morning. Pure: no Android classes, plain-JUnit testable;
 * ThemeApplier supplies the stored ids and the local hour.
 */
object NightModePolicy {
    /** One selectable mode: stable stored id + Settings label. */
    data class Mode(
        val id: String,
        val displayName: String,
    )

    /** SharedPreferences key the Settings cycle stores the mode under. */
    const val PREF_KEY: String = "pref_night_mode"

    val OFF: Mode = Mode("off", "Off")
    val ON: Mode = Mode("on", "On")
    val AUTO: Mode = Mode("auto", "Auto")

    /** Cycle order in Settings: Off, then On, then Auto. */
    val MODES: List<Mode> = listOf(OFF, ON, AUTO)

    /** Today's behaviour: the manual palette, untouched. */
    val DEFAULT: Mode = OFF

    /** Auto window start (inclusive), local hour 0-23. */
    const val NIGHT_START_HOUR: Int = 20

    /** Auto window end (exclusive), local hour 0-23. */
    const val NIGHT_END_HOUR: Int = 7

    /** The mode for a stored id; unknown/null falls back to Off. */
    fun byId(id: String?): Mode = MODES.firstOrNull { it.id == id } ?: DEFAULT

    /** The next mode in the Settings cycle, wrapping at the end. */
    fun next(id: String?): Mode {
        val index = MODES.indexOf(byId(id))
        return MODES[(index + 1) % MODES.size]
    }

    /** Settings button label; Auto names its window. */
    fun labelFor(id: String?): String =
        when (byId(id)) {
            AUTO -> "Auto (dark 8 PM-7 AM)"
            else -> byId(id).displayName
        }

    /** True when [hour] (local, 0-23) is inside the Auto window. */
    fun isNightHour(hour: Int): Boolean {
        val normalized = ((hour % 24) + 24) % 24
        return normalized >= NIGHT_START_HOUR || normalized < NIGHT_END_HOUR
    }

    /** True when [modeId] forces a dark palette at [hour]. */
    fun forcesDark(
        modeId: String?,
        hour: Int,
    ): Boolean =
        when (byId(modeId)) {
            ON -> true
            AUTO -> isNightHour(hour)
            else -> false
        }

    /**
     * The palette id that actually paints: the manual choice,
     * unless night mode forces dark and the manual choice is light,
     * in which case TeleFlip Dark paints instead. An already-dark
     * manual palette is never swapped for another dark one.
     */
    fun effectivePaletteId(
        manualPaletteId: String,
        modeId: String?,
        hour: Int,
    ): String {
        val manual = ThemePalettes.byId(manualPaletteId)
        return if (forcesDark(modeId, hour) && !manual.isDark) {
            ThemePalettes.TELEFLIP_DARK.id
        } else {
            manual.id
        }
    }
}
