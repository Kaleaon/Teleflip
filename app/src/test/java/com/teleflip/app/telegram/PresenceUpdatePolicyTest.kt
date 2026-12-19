// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceUpdatePolicyTest {
    @Test
    fun `no previous status is never equivalent`() {
        assertFalse(PresenceUpdatePolicy.equivalent(null, TdApi.UserStatusOnline(0)))
        assertFalse(PresenceUpdatePolicy.equivalent(null, TdApi.UserStatusEmpty()))
    }

    @Test
    fun `online stays online when only the expiry moves`() {
        val old = TdApi.UserStatusOnline(1_700_000_000)
        val new = TdApi.UserStatusOnline(1_700_000_300)
        assertTrue(PresenceUpdatePolicy.equivalent(old, new))
    }

    @Test
    fun `offline is equivalent only with the same last-seen moment`() {
        val old = TdApi.UserStatusOffline(1_700_000_000)
        val same = TdApi.UserStatusOffline(1_700_000_000)
        val moved = TdApi.UserStatusOffline(1_700_000_600)
        assertTrue(PresenceUpdatePolicy.equivalent(old, same))
        assertFalse(PresenceUpdatePolicy.equivalent(old, moved))
    }

    @Test
    fun `coarse statuses match their own kind only`() {
        assertTrue(PresenceUpdatePolicy.equivalent(TdApi.UserStatusRecently(), TdApi.UserStatusRecently()))
        assertTrue(PresenceUpdatePolicy.equivalent(TdApi.UserStatusLastWeek(), TdApi.UserStatusLastWeek()))
        assertTrue(PresenceUpdatePolicy.equivalent(TdApi.UserStatusLastMonth(), TdApi.UserStatusLastMonth()))
        assertTrue(PresenceUpdatePolicy.equivalent(TdApi.UserStatusEmpty(), TdApi.UserStatusEmpty()))
        assertFalse(PresenceUpdatePolicy.equivalent(TdApi.UserStatusRecently(), TdApi.UserStatusLastWeek()))
        assertFalse(PresenceUpdatePolicy.equivalent(TdApi.UserStatusEmpty(), TdApi.UserStatusRecently()))
    }

    @Test
    fun `kind changes are never equivalent`() {
        assertFalse(PresenceUpdatePolicy.equivalent(TdApi.UserStatusOnline(0), TdApi.UserStatusOffline(0)))
        assertFalse(PresenceUpdatePolicy.equivalent(TdApi.UserStatusOffline(0), TdApi.UserStatusOnline(0)))
        assertFalse(PresenceUpdatePolicy.equivalent(TdApi.UserStatusRecently(), TdApi.UserStatusOnline(0)))
    }

    @Test
    fun `bounded statuses drop the eldest report past the cap`() {
        var map: Map<Long, TdApi.UserStatus> = emptyMap()
        for (id in 1L..4L) {
            map = PresenceUpdatePolicy.boundedStatuses(map, id, TdApi.UserStatusRecently(), 3)
        }
        assertEquals(setOf(2L, 3L, 4L), map.keys)
    }

    @Test
    fun `re-reporting a held user moves them to the newest end`() {
        var map: Map<Long, TdApi.UserStatus> = emptyMap()
        for (id in 1L..3L) {
            map = PresenceUpdatePolicy.boundedStatuses(map, id, TdApi.UserStatusRecently(), 3)
        }
        map = PresenceUpdatePolicy.boundedStatuses(map, 1L, TdApi.UserStatusOnline(0), 3)
        map = PresenceUpdatePolicy.boundedStatuses(map, 4L, TdApi.UserStatusRecently(), 3)
        assertEquals(setOf(1L, 3L, 4L), map.keys)
        assertTrue(map[1L] is TdApi.UserStatusOnline)
    }

    @Test
    fun `batch bounded statuses returns current map unchanged when all entries are equivalent`() {
        val initial =
            mapOf<Long, TdApi.UserStatus>(
                1L to TdApi.UserStatusOnline(100),
                2L to TdApi.UserStatusOffline(1_700_000_000),
            )
        val updates =
            mapOf<Long, TdApi.UserStatus>(
                1L to TdApi.UserStatusOnline(999),
                2L to TdApi.UserStatusOffline(1_700_000_000),
            )
        val merged = PresenceUpdatePolicy.boundedStatuses(initial, updates, TelegramManager.USER_STATUS_CACHE_LIMIT)
        assertSame(initial, merged)
    }

    @Test
    fun `batch bounded statuses merges changed entries and evicts eldest at cap`() {
        val initial =
            linkedMapOf<Long, TdApi.UserStatus>(
                1L to TdApi.UserStatusRecently(),
                2L to TdApi.UserStatusRecently(),
                3L to TdApi.UserStatusRecently(),
            )
        val updates =
            linkedMapOf<Long, TdApi.UserStatus>(
                1L to TdApi.UserStatusOnline(0),
                4L to TdApi.UserStatusLastWeek(),
                5L to TdApi.UserStatusLastMonth(),
            )
        val merged = PresenceUpdatePolicy.boundedStatuses(initial, updates, 3)
        assertEquals(listOf(1L, 4L, 5L), merged.keys.toList())
        assertTrue(merged[1L] is TdApi.UserStatusOnline)
        assertTrue(merged[4L] is TdApi.UserStatusLastWeek)
        assertTrue(merged[5L] is TdApi.UserStatusLastMonth)
    }

    @Test
    fun `batch bounded statuses enforces USER_STATUS_CACHE_LIMIT eviction`() {
        val total = TelegramManager.USER_STATUS_CACHE_LIMIT + 50
        val updates = LinkedHashMap<Long, TdApi.UserStatus>(total)
        for (id in 1L..total.toLong()) {
            updates[id] = TdApi.UserStatusRecently()
        }
        val merged = PresenceUpdatePolicy.boundedStatuses(emptyMap(), updates, TelegramManager.USER_STATUS_CACHE_LIMIT)
        assertEquals(TelegramManager.USER_STATUS_CACHE_LIMIT, merged.size)
        assertFalse(merged.containsKey(1L))
        assertFalse(merged.containsKey(50L))
        assertTrue(merged.containsKey(51L))
        assertTrue(merged.containsKey(total.toLong()))
    }

    @Test
    fun `equivalentOrNull treats matching nulls and equivalent statuses as equal`() {
        assertTrue(PresenceUpdatePolicy.equivalentOrNull(null, null))
        assertFalse(PresenceUpdatePolicy.equivalentOrNull(null, TdApi.UserStatusOnline(0)))
        assertFalse(PresenceUpdatePolicy.equivalentOrNull(TdApi.UserStatusOnline(0), null))
        assertTrue(PresenceUpdatePolicy.equivalentOrNull(TdApi.UserStatusOnline(10), TdApi.UserStatusOnline(20)))
        assertFalse(PresenceUpdatePolicy.equivalentOrNull(TdApi.UserStatusOnline(10), TdApi.UserStatusRecently()))
    }
}
