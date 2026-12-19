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

    fun equivalentOrNull(
        old: TdApi.UserStatus?,
        new: TdApi.UserStatus?,
    ): Boolean =
        when {
            old == null && new == null -> true
            new == null -> false
            else -> equivalent(old, new)
        }

    /**
     * [current] with [userId]'s status set, capped at [maxEntries]
     * (heap slice 3): the live-status map grew by one entry per
     * user TDLib ever reported and never shrank, so a long session
     * retained a status object per seen user for the process life.
     * Past the cap the eldest-reported entries drop first — their
     * readers fall back to the cached User object, and a fresh
     * report re-inserts them. Re-reporting an already-held user
     * moves them to the newest end.
     */
    fun boundedStatuses(
        current: Map<Long, TdApi.UserStatus>,
        userId: Long,
        status: TdApi.UserStatus,
        maxEntries: Int,
    ): Map<Long, TdApi.UserStatus> {
        val next = LinkedHashMap(current)
        next.remove(userId)
        next[userId] = status
        while (next.size > maxEntries) {
            next.remove(next.keys.first())
        }
        return next
    }

    /**
     * Merge [updates] into [current] in at most one bounded [LinkedHashMap]
     * copy, skipping entries already [equivalent] to the held status and
     * evicting the eldest entries past [maxEntries]. Returns [current]
     * unchanged when no entry represents a visible change.
     */
    fun boundedStatuses(
        current: Map<Long, TdApi.UserStatus>,
        updates: Map<Long, TdApi.UserStatus>,
        maxEntries: Int,
    ): Map<Long, TdApi.UserStatus> {
        if (updates.isEmpty() || maxEntries <= 0) return current
        var next: LinkedHashMap<Long, TdApi.UserStatus>? = null
        for ((userId, status) in updates) {
            val existing = if (next != null) next[userId] else current[userId]
            if (equivalent(existing, status)) continue
            val target = next ?: LinkedHashMap(current).also { next = it }
            target.remove(userId)
            target[userId] = status
        }
        val result = next ?: return current
        while (result.size > maxEntries) {
            result.remove(result.keys.first())
        }
        return result
    }
}
