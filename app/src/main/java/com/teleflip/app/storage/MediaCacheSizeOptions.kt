// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/**
 * Global TDLib media cache size limit presets offered in Settings.
 * Seven options fit on a single D-pad options dialog page (keypad 1-7),
 * defaulting to 2 GB for new installs.
 */
object MediaCacheSizeOptions {
    data class Option(
        val bytes: Long,
        val label: String,
        val pickerLabel: String = label,
    )

    const val MB: Long = 1024L * 1024L
    const val GB: Long = 1024L * MB
    const val UNLIMITED_BYTES: Long = -1L
    const val DEFAULT_MAX_BYTES: Long = 2L * GB

    /** Presets offered in Settings, smallest first, ending with Unlimited. */
    val ALL: List<Option> =
        listOf(
            Option(256L * MB, "256 MB"),
            Option(512L * MB, "512 MB"),
            Option(1L * GB, "1 GB"),
            Option(2L * GB, "2 GB", "2 GB (Default)"),
            Option(5L * GB, "5 GB"),
            Option(10L * GB, "10 GB"),
            Option(UNLIMITED_BYTES, "Unlimited", "Unlimited (No Size Cap)"),
        )

    private val BOUNDED: List<Option> = ALL.filter { it.bytes > 0L }

    fun isUnlimited(bytes: Long): Boolean = bytes <= 0L

    /**
     * Maps a stored byte cap to an offered preset. Any non-positive value
     * maps to [UNLIMITED_BYTES] so a zero or negative value never triggers
     * a destructive cache wipe.
     */
    fun optionFor(bytes: Long): Option {
        if (isUnlimited(bytes)) return ALL.last()
        return BOUNDED.lastOrNull { it.bytes <= bytes } ?: BOUNDED.first()
    }

    /** Short Settings button label (e.g. "2 GB", "Unlimited"). */
    fun labelFor(bytes: Long): String = optionFor(bytes).label

    /** Normalized byte cap suitable for persisting in SharedPreferences. */
    fun normalizeBytes(bytes: Long): Long = optionFor(bytes).bytes
}
