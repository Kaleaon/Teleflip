// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * Night mode (parity §3.2, Dec 16 2026): the palettes existed with
 * no night-mode setting or schedule. This pure core adds the mode
 * Settings stores — Off / On / System Default / Auto (scheduled) —
 * and resolves which palette actually paints, without ever rewriting
 * the stored manual palette choice: turning night mode back Off
 * restores exactly the palette Joe picked.
 *
 * Semantics: Off paints the manual palette as before. On forces a
 * dark palette — a light manual choice paints as TeleFlip Dark,
 * while an already-dark choice (LCARS, Metro, TeleFlip Dark) is
 * respected as-is. System Default forces dark whenever Android's
 * system UI night mode is active. Auto does the same forcing only
 * inside the configured night window (default 20:00-06:59 local);
 * in the day the manual palette paints, so a light daytime theme
 * darkens itself at night and comes back in the morning. Pure: no
 * Android classes, plain-JUnit testable; ThemeApplier supplies the
 * stored ids, system dark flag, schedule bounds, and local hour.
 */
object NightModePolicy {
    /** One selectable mode: stable stored id + Settings label. */
    data class Mode(
        val id: String,
        val displayName: String,
    )

    /** SharedPreferences key Settings stores the mode under. */
    const val PREF_KEY: String = "pref_night_mode"

    /** SharedPreferences key for the scheduled night start hour (0-23). */
    const val PREF_KEY_START_HOUR: String = "pref_night_mode_start_hour"

    /** SharedPreferences key for the scheduled night end hour (0-23). */
    const val PREF_KEY_END_HOUR: String = "pref_night_mode_end_hour"

    val OFF: Mode = Mode("off", "Off")
    val ON: Mode = Mode("on", "On")
    val SYSTEM: Mode = Mode("system", "System Default")
    val AUTO: Mode = Mode("auto", "Auto")

    /** Order in Settings: Off, On, System Default, then Auto (Scheduled). */
    val MODES: List<Mode> = listOf(OFF, ON, SYSTEM, AUTO)

    /** Today's behaviour: the manual palette, untouched. */
    val DEFAULT: Mode = OFF

    /** Default Auto window start (inclusive), local hour 0-23. */
    const val NIGHT_START_HOUR: Int = 20

    /** Default Auto window end (exclusive), local hour 0-23. */
    const val NIGHT_END_HOUR: Int = 7

    /** The mode for a stored id; unknown/null falls back to Off. */
    fun byId(id: String?): Mode = MODES.firstOrNull { it.id == id } ?: DEFAULT

    /** The next mode in the Settings cycle, wrapping at the end. */
    fun next(id: String?): Mode {
        val index = MODES.indexOf(byId(id))
        return MODES[(index + 1) % MODES.size]
    }

    /** Normalize any integer hour into 0..23. */
    fun normalizeHour(hour: Int): Int = ((hour % 24) + 24) % 24

    /** Format an hour (0-23) as a compact 12-hour label like "8 PM" or "12 AM". */
    fun formatHour(hour: Int): String {
        val normalized = normalizeHour(hour)
        return when {
            normalized == 0 -> "12 AM"
            normalized < 12 -> "$normalized AM"
            normalized == 12 -> "12 PM"
            else -> "${normalized - 12} PM"
        }
    }

    /** Settings button label; Auto names its window. */
    fun labelFor(
        id: String?,
        startHour: Int = NIGHT_START_HOUR,
        endHour: Int = NIGHT_END_HOUR,
    ): String =
        when (byId(id)) {
            AUTO -> "Auto (dark ${formatHour(startHour)}-${formatHour(endHour)})"
            else -> byId(id).displayName
        }

    /**
     * True when [hour] (local, 0-23) is inside the Auto window
     * `[startHour, endHour)`. Supports overnight (`start > end`) and
     * same-day (`start < end`) windows. Equal bounds return `false`
     * so a misconfigured schedule never locks dark mode on.
     */
    fun isNightHour(
        hour: Int,
        startHour: Int = NIGHT_START_HOUR,
        endHour: Int = NIGHT_END_HOUR,
    ): Boolean {
        val normalizedHour = normalizeHour(hour)
        val normalizedStart = normalizeHour(startHour)
        val normalizedEnd = normalizeHour(endHour)
        return when {
            normalizedStart == normalizedEnd -> false
            normalizedStart > normalizedEnd -> normalizedHour >= normalizedStart || normalizedHour < normalizedEnd
            else -> normalizedHour in normalizedStart until normalizedEnd
        }
    }

    /** True when [modeId] forces a dark palette at [hour]. */
    fun forcesDark(
        modeId: String?,
        hour: Int,
        systemDark: Boolean = false,
        startHour: Int = NIGHT_START_HOUR,
        endHour: Int = NIGHT_END_HOUR,
    ): Boolean =
        when (byId(modeId)) {
            ON -> true
            SYSTEM -> systemDark
            AUTO -> isNightHour(hour, startHour, endHour)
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
        systemDark: Boolean = false,
        startHour: Int = NIGHT_START_HOUR,
        endHour: Int = NIGHT_END_HOUR,
    ): String {
        val manual = ThemePalettes.byId(manualPaletteId)
        return if (forcesDark(modeId, hour, systemDark, startHour, endHour) && !manual.isDark) {
            ThemePalettes.TELEFLIP_DARK.id
        } else {
            manual.id
        }
    }
}
