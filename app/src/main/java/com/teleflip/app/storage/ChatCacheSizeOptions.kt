// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/*
 * Settings size-limit options for the persistent chat cache
 * (Joe-reported 1.0.7 bug (b), Dec 3 2026: "the app has no working
 * persistent chat cache" — the core + TelegramManager wiring landed
 * first; this is step 3, the Settings control that lets Joe pick the
 * cap, up to ~100 GB for SD-card storage).
 *
 * The cap itself lives in the cache's meta.json and is read/written
 * through TelegramManager (the store is the single source of truth —
 * no second preference to drift); this file is only the choice list
 * and its labels, so it stays dependency-free and plain-JUnit
 * testable. Nine options, one page of the D-pad options dialog:
 * 100 MB … 100 GB, default 2 GB (ChatCacheLimits.DEFAULT_MAX_BYTES).
 * A stored cap that is not exactly an offered size (a legacy value,
 * or one clamped into the band) maps to the largest offered size
 * that fits inside it, so the Settings checkmark always lands on a
 * real choice.
 */
object ChatCacheSizeOptions {
    data class Option(
        val bytes: Long,
        val label: String,
    )

    const val MB: Long = 1024L * 1024L
    const val GB: Long = 1024L * MB

    /** The sizes Settings offers, smallest first. */
    val ALL: List<Option> =
        listOf(
            Option(100L * MB, "100 MB"),
            Option(250L * MB, "250 MB"),
            Option(500L * MB, "500 MB"),
            Option(1L * GB, "1 GB"),
            Option(2L * GB, "2 GB"),
            Option(5L * GB, "5 GB"),
            Option(10L * GB, "10 GB"),
            Option(50L * GB, "50 GB"),
            Option(100L * GB, "100 GB"),
        )

    /**
     * Human label for a byte count ("312 MB", "2 GB"). Whole units
     * only — flip-phone labels stay short, and the dialog title shows
     * the current usage the same way.
     */
    fun formatBytes(bytes: Long): String =
        when {
            bytes >= GB -> "${bytes / GB} GB"
            bytes >= MB -> "${bytes / MB} MB"
            bytes >= 1024L -> "${bytes / 1024L} KB"
            else -> "$bytes B"
        }

    /**
     * The offered option for a stored cap: the largest option that
     * fits inside it, after clamping into the [ChatCacheLimits] band.
     * Below the smallest option it is the smallest; above the largest
     * it is the largest.
     */
    fun optionFor(bytes: Long): Option {
        val clamped = ChatCacheLimits.clamp(bytes)
        return ALL.lastOrNull { it.bytes <= clamped } ?: ALL.first()
    }

    /** The Settings label for a stored cap ("2 GB"). */
    fun labelFor(bytes: Long): String = optionFor(bytes).label
}
