// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
