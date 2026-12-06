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
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}
