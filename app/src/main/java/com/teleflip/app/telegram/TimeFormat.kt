// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clock-format time rendering (phase109): message and chat times follow
 * the phone's own clock setting instead of always rendering 24-hour.
 *
 * Pure Kotlin — no Android reference, so it unit-tests on the JVM.
 * The Android side ([android.text.format.DateFormat.is24HourFormat])
 * decides which branch applies; this file owns only the two patterns:
 * 24-hour stays today's output (`"21:30"`), 12-hour is `"h:mm a"`
 * (`"9:30 PM"` on a US locale, no leading zero on the hour).
 */
fun formatTimeOfDay(
    millis: Long,
    is24Hour: Boolean,
): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return formatterFor(pattern).format(Date(millis))
}

// Perf round 2 (Dec 12 2026): this runs per message model
// conversion and per chat-list update; constructing a
// SimpleDateFormat (locale data lookup included) every call
// was measurable churn on the Schok. SimpleDateFormat is not
// thread-safe and TDLib callbacks arrive off the main thread,
// so the cache is per-thread, keyed by pattern + locale tag so
// a locale change still takes effect.
private val formatterCache = ThreadLocal<MutableMap<String, SimpleDateFormat>>()

private fun formatterFor(pattern: String): SimpleDateFormat {
    val locale = Locale.getDefault()
    val key = pattern + "|" + locale.toLanguageTag()
    val cache = formatterCache.get() ?: mutableMapOf<String, SimpleDateFormat>().also { formatterCache.set(it) }
    return cache.getOrPut(key) { SimpleDateFormat(pattern, locale) }
}
