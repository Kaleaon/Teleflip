// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * No-op presence guard for the 48 MiB heap (bug-report triage
 * Dec 12 2026, heap family #145/#146, slice 2): every
 * `updateUserStatus` / `updateUser` TDLib fires used to replace the
 * whole `_userStatuses` map (`it + (userId to status)`), so the
 * connect-time flood — hundreds of users, most reporting the same
 * status the app already held — copied a growing map hundreds of
 * times and re-emitted to collectors each time, on a heap that was
 * already dying with ~1-3 KB free.
 *
 * Two statuses are equivalent when everything the app reads from
 * them is the same: the online/offline kind and, for offline, the
 * last-seen moment. `UserStatusOnline.expires` is deliberately not
 * compared — nothing in the app reads it ([isUserOnline] and
 * [userStatusText] key off the type alone), so an expiry refresh
 * alone is not a visible change worth a map copy.
 */
object PresenceUpdatePolicy {
    fun equivalent(
        old: TdApi.UserStatus?,
        new: TdApi.UserStatus,
    ): Boolean {
        if (old == null || old.constructor != new.constructor) return false
        // Same kind: only offline carries a second readable field.
        return old !is TdApi.UserStatusOffline ||
            old.wasOnline == (new as TdApi.UserStatusOffline).wasOnline
    }
}
