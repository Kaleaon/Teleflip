// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.notifications

import android.os.Build

/**
 * Runtime gate for POST_NOTIFICATIONS (standards gap MAN-01).
 *
 * The manifest declares POST_NOTIFICATIONS, but nothing ever asked for
 * it at runtime, so on Android 13+ (API 33+) notifications stay off by
 * default and message alerts silently never appear. On Joe's Android 8
 * Go phone the permission is auto-granted, so this only bites newer
 * handsets — the next phone.
 *
 * POST_NOTIFICATIONS is a runtime permission only from API 33: below
 * that the system grants it implicitly, so [shouldRequest] is false
 * there and callers must not ask for it.
 */
object NotificationPermission {
    /** First API level where POST_NOTIFICATIONS is a runtime permission. */
    const val MIN_SDK: Int = Build.VERSION_CODES.TIRAMISU

    /** True when the app should ask for the permission right now. */
    fun shouldRequest(
        sdkInt: Int,
        alreadyGranted: Boolean,
    ): Boolean = sdkInt >= MIN_SDK && !alreadyGranted
}
