// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * Presence helpers: turn TDLib's [TdApi.UserStatus] into the plain-language
 * online / last-seen text the app shows, and keep the formatting in one
 * place so the contacts list, the chat profile and the conversation header
 * can never disagree about what a status means.
 *
 * Kept free of Android and manager state so it compiles and unit-tests
 * without the app: the live updates themselves arrive in [TelegramManager]
 * via `updateUserStatus` and are applied with [TelegramManager.applyUserStatus].
 */

fun isUserOnline(status: TdApi.UserStatus?): Boolean = status is TdApi.UserStatusOnline

/** Epoch millis of the last-seen moment, or null when the status carries none. */
fun lastSeenMillis(status: TdApi.UserStatus?): Long? = (status as? TdApi.UserStatusOffline)?.wasOnline?.toLong()?.times(1000L)

/**
 * Plain-language status line for a user: "Online", "Last seen today at
 * 21:30", "Last seen recently", "Last seen within a week", "Last seen
 * within a month", or "Offline" when nothing more precise is known.
 * An offline status with no timestamp (wasOnline <= 0) is just "Offline"
 * rather than a made-up date. The time half follows [is24Hour] — the
 * phone's clock setting, passed in by the caller — so the same status
 * reads "9:30 PM" on a 12-hour phone and "21:30" on a 24-hour one.
 */
fun userStatusText(
    status: TdApi.UserStatus?,
    nowMillis: Long = System.currentTimeMillis(),
    is24Hour: Boolean,
): String =
    when (status) {
        is TdApi.UserStatusOnline -> "Online"
        is TdApi.UserStatusOffline ->
            if (status.wasOnline > 0) "Last seen ${formatLastSeen(status.wasOnline, nowMillis, is24Hour)}" else "Offline"
        is TdApi.UserStatusRecently -> "Last seen recently"
        is TdApi.UserStatusLastWeek -> "Last seen within a week"
        is TdApi.UserStatusLastMonth -> "Last seen within a month"
        else -> "Offline"
    }

/** "today at HH:mm" / "yesterday at HH:mm" / "MMM d at HH:mm" for a TDLib wasOnline (seconds). */
fun formatLastSeen(
    wasOnlineSeconds: Int,
    nowMillis: Long = System.currentTimeMillis(),
    is24Hour: Boolean,
): String = formatLastSeenMillis(wasOnlineSeconds.toLong() * 1000L, nowMillis, is24Hour)

/** Same as [formatLastSeen] for an epoch-millis last-seen moment. */
fun formatLastSeenMillis(
    seenMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    is24Hour: Boolean,
): String {
    val zone = ZoneId.systemDefault()
    val seenDate = Instant.ofEpochMilli(seenMillis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val time = formatTimeOfDay(seenMillis, is24Hour)
    return when {
        seenDate == today -> "today at $time"
        seenDate == today.minusDays(1) -> "yesterday at $time"
        seenDate.year == today.year ->
            "${SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(seenMillis))} at $time"
        else ->
            "${SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(seenMillis))} at $time"
    }
}
