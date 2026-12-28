// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import java.util.Locale

/**
 * Thread-safe in-memory cache for the device's 12/24-hour clock format flag.
 *
 * Pure Kotlin (no Android imports) so it unit-tests directly on the JVM.
 * Entries are keyed by the active [Locale] language tag so locale changes
 * automatically trigger a fresh read even without an observer callback.
 * Any exception thrown by [readIs24Hour] falls back to `true` (24-hour
 * format) without crashing mock-context unit tests or restricted OEMs.
 */
internal class ClockFormatCache(
    private val readIs24Hour: () -> Boolean,
    private val localeProvider: () -> Locale = { Locale.getDefault() },
) {
    private data class Entry(
        val localeTag: String,
        val is24Hour: Boolean,
    )

    @Volatile
    private var cached: Entry? = null

    fun is24Hour(): Boolean {
        val currentTag = localeProvider().toLanguageTag()
        val existing = cached
        return if (existing != null && existing.localeTag == currentTag) {
            existing.is24Hour
        } else {
            synchronized(this) {
                val rechecked = cached
                if (rechecked != null && rechecked.localeTag == currentTag) {
                    rechecked.is24Hour
                } else {
                    refreshLocked(currentTag)
                }
            }
        }
    }

    fun invalidate() {
        cached = null
    }

    fun refresh(): Boolean {
        val currentTag = localeProvider().toLanguageTag()
        return synchronized(this) {
            refreshLocked(currentTag)
        }
    }

    private fun refreshLocked(localeTag: String): Boolean {
        val value = runCatching { readIs24Hour() }.getOrDefault(true)
        cached = Entry(localeTag = localeTag, is24Hour = value)
        return value
    }
}
